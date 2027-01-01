# Separa

App Android que remove a voz, separa instrumentos e divide a bateria em bumbo, caixa, tons e pratos. Tudo roda no celular.

## Gerar o APK

**GitHub:** envie este projeto para um repositório. O fluxo `.github/workflows/apk.yml` compila e publica o `Separa.apk` em Releases.

**Android Studio:** abra a pasta e clique em Run. Pelo terminal: `./gradlew assembleDebug`.

## Requisitos

Android 10 ou mais novo, processador de 64 bits. Recomendado: 6 GB de RAM ou mais.

## Modelos de IA (baixados na primeira vez)

| Uso | Modelo | Licença informada |
| --- | --- | --- |
| Voz, bateria, baixo, outros | HT-Demucs, `StemSplitio/htdemucs-onnx` | MIT |
| Com guitarra e piano | HT-Demucs 6s, `StemSplitio/htdemucs-6s-onnx` | MIT |
| Peças da bateria | DrumSep v2, `b33zy/drumsep-v2-onnx` | MIT; origem dos dados de treino não verificada |

Antes de vender o app, confira essas licenças e troque `app/teste.keystore` por uma chave sua.

## Código

- `core/`: STFT, janelas com sobreposição, conversão para 44,1 kHz, WAV e mixer (Java puro)
- `SepService`: separação em segundo plano
- `OrtModel`: execução dos modelos com ONNX Runtime
- `Player`: reprodução sincronizada, velocidade, tom e repetição
- `assets/index.html`: telas
