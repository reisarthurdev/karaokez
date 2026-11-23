package com.reisarthurdev.karaokez.dsp;

/**
 * FFT complexa de tamanho arbitrário (mixed-radix, estilo KissFFT).
 *
 * <p>Os modelos MDX-Net usam n_fft que não são potência de 2 (ex.: 6144 = 2^11 * 3,
 * 7680 = 2^9 * 15), então uma radix-2 simples não serve. Fatores 4, 2 e 3 têm butterflies
 * especializadas; qualquer outro fator cai na butterfly genérica O(p^2).
 *
 * <p>Não é thread-safe: cada thread deve ter sua própria instância (os buffers de trabalho
 * são reaproveitados entre chamadas para não alocar por frame).
 */
public final class Fft {
    private final int n;
    private final int[] factors;
    private final double[] twRe;
    private final double[] twIm;
    private final double[] scratchRe;
    private final double[] scratchIm;
    private final double[] outRe;
    private final double[] outIm;

    public Fft(int n) {
        if (n < 1) throw new IllegalArgumentException("n deve ser >= 1");
        this.n = n;
        this.factors = factorize(n);
        this.twRe = new double[n];
        this.twIm = new double[n];
        for (int i = 0; i < n; i++) {
            double phase = -2.0 * Math.PI * i / n;
            twRe[i] = Math.cos(phase);
            twIm[i] = Math.sin(phase);
        }
        int maxFactor = 0;
        for (int i = 0; i < factors.length; i += 2) maxFactor = Math.max(maxFactor, factors[i]);
        this.scratchRe = new double[maxFactor];
        this.scratchIm = new double[maxFactor];
        this.outRe = new double[n];
        this.outIm = new double[n];
    }

    public int size() {
        return n;
    }

    /** FFT direta in-place: X[k] = sum x[j] * e^(-2*pi*i*j*k/n). */
    public void forward(double[] re, double[] im) {
        work(re, im, 0, 1, 0, 0);
        System.arraycopy(outRe, 0, re, 0, n);
        System.arraycopy(outIm, 0, im, 0, n);
    }

    /** FFT inversa in-place, SEM normalizar (o chamador divide por n). */
    public void inverse(double[] re, double[] im) {
        // ifft(x) = conj(fft(conj(x)))
        for (int i = 0; i < n; i++) im[i] = -im[i];
        forward(re, im);
        for (int i = 0; i < n; i++) im[i] = -im[i];
    }

    /** Fatoração na ordem do KissFFT: 4 primeiro, depois 2, 3, 5, 7... Pares (p, m). */
    private static int[] factorize(int n) {
        int[] buf = new int[64];
        int count = 0;
        int p = 4;
        int floorSqrt = (int) Math.floor(Math.sqrt(n));
        do {
            while (n % p != 0) {
                switch (p) {
                    case 4: p = 2; break;
                    case 2: p = 3; break;
                    default: p += 2; break;
                }
                if (p > floorSqrt) p = n;
            }
            n /= p;
            buf[count++] = p;
            buf[count++] = n;
        } while (n > 1);
        int[] out = new int[count];
        System.arraycopy(buf, 0, out, 0, count);
        return out;
    }

    /**
     * Decimação no tempo recursiva. Escreve em outRe/outIm a partir de {@code outOffset},
     * lendo a entrada (inRe/inIm) com passo {@code fstride}.
     */
    private void work(double[] inRe, double[] inIm, int outOffset, int fstride, int inOffset, int factorIdx) {
        int p = factors[factorIdx];
        int m = factors[factorIdx + 1];
        int end = outOffset + p * m;
        int in = inOffset;
        if (m == 1) {
            for (int o = outOffset; o < end; o++) {
                outRe[o] = inRe[in];
                outIm[o] = inIm[in];
                in += fstride;
            }
        } else {
            for (int o = outOffset; o < end; o += m) {
                work(inRe, inIm, o, fstride * p, in, factorIdx + 2);
                in += fstride;
            }
        }
        switch (p) {
            case 2: butterfly2(outOffset, fstride, m); break;
            case 3: butterfly3(outOffset, fstride, m); break;
            case 4: butterfly4(outOffset, fstride, m); break;
            default: butterflyGeneric(outOffset, fstride, m, p); break;
        }
    }

    private void butterfly2(int base, int fstride, int m) {
        final double[] re = outRe, im = outIm;
        for (int u = 0; u < m; u++) {
            int a = base + u, b = a + m, tw = u * fstride;
            double tr = re[b] * twRe[tw] - im[b] * twIm[tw];
            double ti = re[b] * twIm[tw] + im[b] * twRe[tw];
            re[b] = re[a] - tr;
            im[b] = im[a] - ti;
            re[a] += tr;
            im[a] += ti;
        }
    }

    private void butterfly3(int base, int fstride, int m) {
        final double[] re = outRe, im = outIm;
        final double epi3Im = twIm[fstride * m]; // Im(e^(-2*pi*i/3))
        for (int u = 0; u < m; u++) {
            int a = base + u, b = a + m, c = b + m;
            int t1 = u * fstride, t2 = 2 * u * fstride;
            double s1r = re[b] * twRe[t1] - im[b] * twIm[t1];
            double s1i = re[b] * twIm[t1] + im[b] * twRe[t1];
            double s2r = re[c] * twRe[t2] - im[c] * twIm[t2];
            double s2i = re[c] * twIm[t2] + im[c] * twRe[t2];
            double s3r = s1r + s2r, s3i = s1i + s2i;
            double s0r = (s1r - s2r) * epi3Im, s0i = (s1i - s2i) * epi3Im;
            double br = re[a] - s3r * 0.5, bi = im[a] - s3i * 0.5;
            re[a] += s3r;
            im[a] += s3i;
            re[c] = br + s0i;
            im[c] = bi - s0r;
            re[b] = br - s0i;
            im[b] = bi + s0r;
        }
    }

    private void butterfly4(int base, int fstride, int m) {
        final double[] re = outRe, im = outIm;
        for (int u = 0; u < m; u++) {
            int a = base + u, b = a + m, c = b + m, d = c + m;
            int t1 = u * fstride, t2 = 2 * t1, t3 = 3 * t1;
            double s0r = re[b] * twRe[t1] - im[b] * twIm[t1];
            double s0i = re[b] * twIm[t1] + im[b] * twRe[t1];
            double s1r = re[c] * twRe[t2] - im[c] * twIm[t2];
            double s1i = re[c] * twIm[t2] + im[c] * twRe[t2];
            double s2r = re[d] * twRe[t3] - im[d] * twIm[t3];
            double s2i = re[d] * twIm[t3] + im[d] * twRe[t3];
            double s5r = re[a] - s1r, s5i = im[a] - s1i;
            double f0r = re[a] + s1r, f0i = im[a] + s1i;
            double s3r = s0r + s2r, s3i = s0i + s2i;
            double s4r = s0r - s2r, s4i = s0i - s2i;
            re[c] = f0r - s3r;
            im[c] = f0i - s3i;
            re[a] = f0r + s3r;
            im[a] = f0i + s3i;
            re[b] = s5r + s4i;
            im[b] = s5i - s4r;
            re[d] = s5r - s4i;
            im[d] = s5i + s4r;
        }
    }

    private void butterflyGeneric(int base, int fstride, int m, int p) {
        final double[] re = outRe, im = outIm;
        for (int u = 0; u < m; u++) {
            for (int q = 0, k = base + u; q < p; q++, k += m) {
                scratchRe[q] = re[k];
                scratchIm[q] = im[k];
            }
            for (int q1 = 0, k = u; q1 < p; q1++, k += m) {
                int twIdx = 0;
                double accR = scratchRe[0], accI = scratchIm[0];
                for (int q = 1; q < p; q++) {
                    twIdx += fstride * k;
                    if (twIdx >= n) twIdx -= n;
                    accR += scratchRe[q] * twRe[twIdx] - scratchIm[q] * twIm[twIdx];
                    accI += scratchRe[q] * twIm[twIdx] + scratchIm[q] * twRe[twIdx];
                }
                re[base + k] = accR;
                im[base + k] = accI;
            }
        }
    }
}
