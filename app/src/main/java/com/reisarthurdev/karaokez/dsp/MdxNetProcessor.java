package com.reisarthurdev.karaokez.dsp;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Pré e pós-processamento de modelos MDX-Net (UVR) para separação de fontes.
 *
 * <p>Reproduz exatamente o pipeline do UVR / python-audio-separator:
 * <ol>
 *   <li>O áudio estéreo (44.1 kHz) é dividido em blocos de {@code chunkSize = hop * (dimT - 1)}
 *       amostras, com {@code trim = nFft / 2} de sobreposição em cada lado;</li>
 *   <li>Cada bloco vira um espectrograma igual ao {@code torch.stft(center=True, reflect)},
 *       janela Hann periódica, organizado como {@code [L_re, L_im, R_re, R_im] x dimF x dimT};</li>
 *   <li>O modelo devolve o espectrograma do stem principal (aqui: instrumental);</li>
 *   <li>A volta é igual ao {@code torch.istft(center=True)} e o trecho central
 *       ({@code chunkSize - 2*trim} amostras) de cada bloco é emitido em sequência.</li>
 * </ol>
 *
 * <p>Os dois canais são transformados numa única FFT complexa (L + iR), o que corta pela metade
 * o custo da STFT.
 *
 * <p>Classe sem dependência de Android para poder ser testada na JVM.
 */
public final class MdxNetProcessor {

    /** Executa o modelo. Entrada e saída têm {@code 4 * dimF * dimT} floats. */
    public interface Model {
        void run(float[] input, float[] output) throws Exception;
    }

    /**
     * Fonte de áudio estéreo. Deve preencher {@code count} quadros a partir de {@code start}
     * (que pode ser negativo ou passar do fim: nesses casos, zeros).
     */
    public interface Source {
        void read(long start, float[] left, float[] right, int count) throws IOException;
    }

    public interface Sink {
        void write(float[] left, float[] right, int count) throws IOException;
    }

    public interface Progress {
        /** @return false para cancelar. */
        boolean onChunk(int done, int total);
    }

    public static final class CancelledException extends Exception {
        public CancelledException() {
            super("Processamento cancelado");
        }
    }

    public static final int HOP = 1024;

    private final int nFft;
    private final int dimF;
    private final int dimT;
    private final int chunkSize;
    private final int trim;
    private final int genSize;
    private final int nBins;

    private final Fft fft;
    private final double[] window;
    /** Soma de window^2 do overlap-add, já com o padding do center=True. */
    private final double[] envelope;

    private final double[] frameRe;
    private final double[] frameIm;
    private final double[] olaLeft;
    private final double[] olaRight;
    private final float[] chunkLeft;
    private final float[] chunkRight;
    private final float[] outLeft;
    private final float[] outRight;
    private final float[] spec;
    private final float[] specOut;

    public MdxNetProcessor(int nFft, int dimF, int dimT) {
        if (dimF > nFft / 2 + 1) throw new IllegalArgumentException("dimF maior que n_bins");
        this.nFft = nFft;
        this.dimF = dimF;
        this.dimT = dimT;
        this.chunkSize = HOP * (dimT - 1);
        this.trim = nFft / 2;
        this.genSize = chunkSize - 2 * trim;
        this.nBins = nFft / 2 + 1;
        if (genSize <= 0) throw new IllegalArgumentException("chunk menor que n_fft");

        this.fft = new Fft(nFft);
        this.window = new double[nFft];
        for (int i = 0; i < nFft; i++) {
            window[i] = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / nFft); // Hann periódica
        }

        int paddedLen = nFft + HOP * (dimT - 1);
        this.envelope = new double[paddedLen];
        for (int t = 0; t < dimT; t++) {
            int off = t * HOP;
            for (int j = 0; j < nFft; j++) envelope[off + j] += window[j] * window[j];
        }

        this.frameRe = new double[nFft];
        this.frameIm = new double[nFft];
        this.olaLeft = new double[paddedLen];
        this.olaRight = new double[paddedLen];
        this.chunkLeft = new float[chunkSize];
        this.chunkRight = new float[chunkSize];
        this.outLeft = new float[genSize];
        this.outRight = new float[genSize];
        this.spec = new float[4 * dimF * dimT];
        this.specOut = new float[4 * dimF * dimT];
    }

    public int chunkCount(long totalFrames) {
        return (int) ((totalFrames + genSize - 1) / genSize);
    }

    /**
     * Processa {@code totalFrames} quadros da fonte e escreve exatamente {@code totalFrames}
     * quadros do stem principal no sink.
     *
     * <p>Em pipeline: enquanto o modelo roda o bloco N (na thread que chamou), uma thread de
     * apoio termina o bloco N-1 (ISTFT + sink) e prepara o N+1 (leitura + STFT). Assim o custo
     * da DSP fica escondido atrás da inferência. Source e Sink são chamados só pela thread de
     * apoio (ou pela chamadora no começo/fim), nunca ao mesmo tempo.
     */
    public void process(long totalFrames, Source source, Model model, Sink sink, Progress progress)
            throws Exception {
        final int chunks = chunkCount(totalFrames);
        if (chunks == 0) return;
        final float[][] in = {spec, new float[spec.length]};
        final float[][] out = {specOut, new float[specOut.length]};
        ExecutorService dsp = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "mdx-dsp");
            t.setDaemon(true);
            return t;
        });
        try {
            prepare(0, source, in[0]);
            for (int c = 0; c < chunks; c++) {
                if (progress != null && !progress.onChunk(c, chunks)) throw new CancelledException();
                final int cur = c;
                Future<Void> background = dsp.submit(() -> {
                    if (cur > 0) finish(cur - 1, out[(cur - 1) % 2], totalFrames, sink);
                    if (cur + 1 < chunks) prepare(cur + 1, source, in[(cur + 1) % 2]);
                    return null;
                });
                Exception modelError = null;
                try {
                    model.run(in[cur % 2], out[cur % 2]);
                } catch (Exception e) {
                    modelError = e;
                }
                awaitQuietly(background);
                if (modelError != null) throw modelError;
            }
            finish(chunks - 1, out[(chunks - 1) % 2], totalFrames, sink);
        } finally {
            dsp.shutdownNow();
        }
        if (progress != null) progress.onChunk(chunks, chunks);
    }

    /** Lê o bloco {@code c} (com {@code trim} de margem antes) e calcula o espectrograma. */
    private void prepare(int c, Source source, float[] target) throws IOException {
        long outStart = (long) c * genSize;
        source.read(outStart - trim, chunkLeft, chunkRight, chunkSize);
        stft(chunkLeft, chunkRight, target);
    }

    /** ISTFT do bloco {@code c} e entrega do miolo ao sink. */
    private void finish(int c, float[] modelOutput, long totalFrames, Sink sink) throws IOException {
        istftCenter(modelOutput, outLeft, outRight);
        long outStart = (long) c * genSize;
        int count = (int) Math.min(genSize, totalFrames - outStart);
        sink.write(outLeft, outRight, count);
    }

    /** Espera a tarefa de apoio e repassa a exceção original dela (sem o ExecutionException). */
    private static void awaitQuietly(Future<Void> future) throws Exception {
        try {
            future.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw e;
        }
    }

    /** Espectrograma de um bloco de {@code chunkSize} amostras (equivale ao torch.stft). */
    void stft(float[] left, float[] right, float[] out) {
        final int half = nFft / 2;
        final int plane = dimF * dimT;
        for (int t = 0; t < dimT; t++) {
            int center = t * HOP;
            for (int j = 0; j < nFft; j++) {
                int idx = reflect(center - half + j, chunkSize);
                frameRe[j] = left[idx] * window[j];
                frameIm[j] = right[idx] * window[j];
            }
            fft.forward(frameRe, frameIm);
            for (int k = 0; k < dimF; k++) {
                int nk = k == 0 ? 0 : nFft - k;
                double zr = frameRe[k], zi = frameIm[k];
                double wr = frameRe[nk], wi = frameIm[nk];
                int i = k * dimT + t;
                out[i] = (float) (0.5 * (zr + wr));              // L real
                out[plane + i] = (float) (0.5 * (zi - wi));      // L imag
                out[2 * plane + i] = (float) (0.5 * (zi + wi));  // R real
                out[3 * plane + i] = (float) (-0.5 * (zr - wr)); // R imag
            }
        }
    }

    /**
     * torch.istft(center=True) do espectrograma e devolve só o miolo
     * [trim, chunkSize - trim) do bloco.
     */
    void istftCenter(float[] in, float[] outL, float[] outR) {
        istft(in);
        // Amostra s do bloco corresponde ao índice s + nFft/2 no buffer com padding.
        for (int s = 0; s < genSize; s++) {
            int p = s + trim + nFft / 2;
            double env = envelope[p];
            double inv = env > 1e-11 ? 1.0 / env : 0.0;
            outL[s] = (float) (olaLeft[p] * inv);
            outR[s] = (float) (olaRight[p] * inv);
        }
    }

    /** Bloco inteiro (chunkSize amostras), usado nos testes. */
    void istftFull(float[] in, float[] outL, float[] outR) {
        istft(in);
        for (int s = 0; s < chunkSize; s++) {
            int p = s + nFft / 2;
            double env = envelope[p];
            double inv = env > 1e-11 ? 1.0 / env : 0.0;
            outL[s] = (float) (olaLeft[p] * inv);
            outR[s] = (float) (olaRight[p] * inv);
        }
    }

    private void istft(float[] in) {
        final int plane = dimF * dimT;
        final int half = nFft / 2;
        final double scale = 1.0 / nFft;
        java.util.Arrays.fill(olaLeft, 0.0);
        java.util.Arrays.fill(olaRight, 0.0);
        for (int t = 0; t < dimT; t++) {
            java.util.Arrays.fill(frameRe, 0.0);
            java.util.Arrays.fill(frameIm, 0.0);
            for (int k = 0; k < dimF; k++) {
                int i = k * dimT + t;
                double lr = in[i], li = in[plane + i];
                double rr = in[2 * plane + i], ri = in[3 * plane + i];
                if (k == 0 || k == half) { // irfft ignora a parte imaginária de DC e Nyquist
                    li = 0.0;
                    ri = 0.0;
                }
                // Z = L + iR (espectro completo de l + i*r)
                frameRe[k] = lr - ri;
                frameIm[k] = li + rr;
                if (k != 0 && k != half) {
                    frameRe[nFft - k] = lr + ri;
                    frameIm[nFft - k] = rr - li;
                }
            }
            // Bins entre dimF e nBins ficam em zero (mesmo que o freq_pad do UVR).
            fft.inverse(frameRe, frameIm);
            int off = t * HOP;
            for (int j = 0; j < nFft; j++) {
                double w = window[j] * scale;
                olaLeft[off + j] += frameRe[j] * w;
                olaRight[off + j] += frameIm[j] * w;
            }
        }
    }

    private static int reflect(int i, int len) {
        if (i < 0) return -i;
        if (i >= len) return 2 * (len - 1) - i;
        return i;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public int getGenSize() {
        return genSize;
    }

    int getNBins() {
        return nBins;
    }
}
