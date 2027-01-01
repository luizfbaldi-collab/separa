#!/bin/bash
set -e
H=https://huggingface.co; mkdir -p p v lib
for f in bundle.json tokenizer.model bos_before_voice.npy flow_lm_main_int8.onnx flow_lm_flow_int8.onnx mimi_decoder_int8.onnx mimi_encoder.onnx text_conditioner.onnx; do curl -sfL -o p/$f $H/KevinAHM/pocket-tts-onnx/resolve/58a6d00cf13d239b6748cb0769f35c580a8f606c/onnx/portuguese/$f; done
for f in converter.onnx ref_encoder.onnx; do curl -sfL -o v/$f $H/moonbox-dev/OpenVoiceV2-ONNX/resolve/1be2e319a10a88ff2d268eb1ec2977740df729f2/int8/$f; done
curl -sfL -o lib/ort.jar https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.23.2/onnxruntime-1.23.2.jar
curl -sfL -o lib/json.jar https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
(sudo apt-get -qq update; sudo apt-get -qq install -y ffmpeg) >/dev/null
curl -sfL -o a.wav $H/kyutai/tts-voices/resolve/main/alba-mackenna/casual.wav
curl -sfL -o b.wav $H/kyutai/tts-voices/resolve/main/expresso/ex03-ex01_happy_001_channel1_334s.wav
for x in a b; do ffmpeg -v error -y -i $x.wav -ac 1 -c:a pcm_s16le ref_$x.wav; done
