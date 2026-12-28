# Third-party models and libraries

- Context classifier: [distilbert-nsfw-text-classifier](https://huggingface.co/eliasalbouzidi/distilbert-nsfw-text-classifier) by Elias Al Bouzidi and co-authors, compressed ONNX copy by [jdp8](https://huggingface.co/jdp8/distilbert-nsfw-text-classifier). Apache 2.0; the license text ships in the app as `assets/apache-2.0.txt`.
- ONNX Runtime (MIT) runs it.
- OwenElliott/image-safety-classifier-xs (MIT), a SwiftFormer-XS (Apache 2.0) finetune, shrunk to 8-bit, checks pictures of the screen; see `app/src/main/assets/image-model.txt`.
- Google ML Kit text recognition reads Samsung Internet pages, under the ML Kit terms.
