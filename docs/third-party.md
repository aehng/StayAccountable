# Third-party models and libraries

- Context classifier: [distilbert-nsfw-text-classifier](https://huggingface.co/eliasalbouzidi/distilbert-nsfw-text-classifier) by Elias Al Bouzidi and co-authors, Apache 2.0. Changed here: trained further to answer three ways (ordinary, about sex or the body, explicit) and shrunk to 8-bit (`app/src/main/assets/context.onnx`). The license text ships in the app as `assets/apache-2.0.txt`.
- ONNX Runtime (MIT) runs it.
- OwenElliott/image-safety-classifier-xs (MIT), a SwiftFormer-XS (Apache 2.0) finetune, shrunk to 8-bit, checks pictures of the screen; see `app/src/main/assets/image-model.txt`.
- Google ML Kit text recognition reads Samsung Internet pages, under the ML Kit terms.
- [Marqo/nsfw-image-detection-384](https://huggingface.co/Marqo/nsfw-image-detection-384) (Apache 2.0), a ViT-tiny, shrunk to 8-bit, is the second opinion on pictures (`app/src/main/assets/image-second.onnx`).
- `spec/wordlists/adult-sites.bin` is hashed from three MIT-licensed lists: [Clefspeare13/pornhosts](https://github.com/Clefspeare13/pornhosts), [Sinfonietta/hostfiles](https://github.com/Sinfonietta/hostfiles) and [The Block List Project](https://github.com/blocklistproject/Lists).
