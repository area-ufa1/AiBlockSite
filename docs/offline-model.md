# Offline Russian text model

The Android assets in `app/src/main/assets/rubert` come from [0x7o/rubert-tiny-sensitive-topics](https://huggingface.co/0x7o/rubert-tiny-sensitive-topics/tree/e339173a925715922b35abc4cced7bcb89a8f834), based on cointegrated/rubert-tiny2. The model card lists the MIT license. See the notice below.

The vocabulary is case sensitive. The model card supplies the label map. The configuration uses placeholder class names. We sum softmax weights for the 107 of 393 labels containing the exact component `pornography` and apply a threshold of 0.70. These scores have not been calibrated as probabilities of intent. The first 62 word pieces of each candidate plus CLS and SEP are scored. Rules also run on longer text. If initialization fails the rules remain active and the app reports the model as unavailable.

## Export record

- Source safetensors SHA-256 `9d0435ecc0af7ca9c1963586b621d463305e667fa0d67b4ed1407ef6e045d699`.
- PyTorch 2.6.0 CPU, Transformers 4.49.0, ONNX 1.17.0, opset 17. BertForSequenceClassification in evaluation mode with eager attention. Single int64 input `ids` of shape [1, sequence]. Attention mask all ones, token types all zero, no padding.
- Only the [83828,312] embedding table uses float16 storage. Cast the gathered vectors back to float32 before continuing the graph. Output is a single vector of logits per input.
- Mobile ONNX SHA-256 `0d0a7a583cc7b5e7ffef1a0a5c13c9b9fcb9856bc3d848f245976c5c32dd1609`. Use ONNX Runtime Android 1.22.0, CPU with one intra-op thread. The APK stores the model uncompressed for memory mapping.

## Model notice

MIT License

Copyright (c) 0x7o and the rubert-tiny2 contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions.

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
