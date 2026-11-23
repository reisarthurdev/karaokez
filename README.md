# karaokez

App Android (Material You) que transforma qualquer música do YouTube em karaokê:

1. **Busca** no YouTube Music / YouTube (via InnerTube, com o [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor), sem chave de API).
2. **Baixa o áudio** e **remove a voz no próprio celular** com um modelo MDX-Net do [Ultimate Vocal Remover](https://github.com/Anjok07/ultimatevocalremovergui) rodando no ONNX Runtime.
3. **Busca a letra sincronizada** no [LRCLIB](https://lrclib.net).
4. Salva tudo (instrumental em AAC + letra) e toca num player com letra no estilo do [Metrolist](https://github.com/mostafaalagamy/Metrolist).

## Baixar o APK

Cada push na `main` compila o app no GitHub Actions e publica o APK na release [`latest`](../../releases/tag/latest).
Link direto: `https://github.com/reisarthurdev/karaokez/releases/latest/download/karaokez.apk`

### Atualizar ferramentas (NewPipe)

A parte que conversa com o YouTube (NewPipeExtractor) fica num plugin separado (`youtube-plugin/`), carregado pelo app em tempo de execução. Quando o YouTube muda algo e a busca/download quebra:

- o workflow **Ferramentas (NewPipe)** confere todo dia se saiu versão nova do NewPipeExtractor e publica o plugin na release `tools`;
- no app, **⋮ → Atualizar ferramentas** baixa e troca o plugin, sem reinstalar.

Como o repo é privado, o app pede uma vez um token fine-grained do GitHub só com **Contents: Read-only** no repo `karaokez`.

### Assinatura fixa (recomendado)

Sem isso, cada build sai assinado com uma chave de debug diferente e o Android não deixa atualizar por cima (teria que desinstalar e perder as músicas). Em **Settings → Secrets and variables → Actions**, crie:

| Secret | Valor |
| --- | --- |
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `KEYSTORE_PASSWORD` | senha do keystore |
| `KEY_ALIAS` | alias da chave |
| `KEY_PASSWORD` | senha da chave |

## Como funciona a separação

| Etapa | Onde |
| --- | --- |
| Download do áudio (M4A 44.1 kHz) | `data/youtube/YouTubeRepository.kt` |
| Decodificação para PCM float | `separation/AudioDecoder.kt` |
| STFT/ISTFT e blocos do MDX-Net (Java puro, validado contra numpy) | `dsp/MdxNetProcessor.java`, `dsp/Fft.java` |
| Inferência ONNX | `separation/VocalSeparator.kt` |
| Encoder AAC | `separation/AacEncoder.kt` |
| Orquestração em foreground (WorkManager) | `work/KaraokeWorker.kt` |

Modelos disponíveis (baixados na primeira vez, escolha no ícone de ajustes da biblioteca):

- **Instrumental HQ** (`UVR-MDX-NET-Inst_HQ_3`, 67 MB): remove todas as vozes.
- **Karaokê** (`UVR_MDXNET_KARA_2`, 53 MB): remove só a voz principal, mantém backing vocals.

Uma música de 4 minutos leva alguns minutos para processar num celular intermediário (o modelo roda na CPU).

## Compilar localmente

JDK 17 + Android SDK 35:

```bash
./gradlew assembleDebug
```
