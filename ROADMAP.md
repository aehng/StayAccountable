# Roadmap

Later, not being built now:

- **Label what a flagged picture looks like.** Either [GantMan nsfw_model](https://github.com/GantMan/nsfw_model), with fixed labels (neutral, drawing, sexy, porn, hentai; no swimwear label), or [MobileCLIP-S0](https://github.com/apple/ml-mobileclip), with our own labels such as "swimsuit" (bigger, speed on the phone unknown, licence to check). Run only on pictures already flagged.

Next:

- **Stretch the free tier.** Send app use as one record an hour instead of one per visit, so the free plan holds more people. Database reads run out first, at about 20 heavy users (estimate).
- **Partner alert settings.** Each partner chooses where alerts start and stop: by number of flagged words, by severity, or with a slider. Today they can only pick right away, daily summary or never per level. Which control to build is still open.
- **Rate High, Medium and Low more accurately**, for single words and for the 30-second screen entry, and fix the false alarms and dropped pushes first. Review and options: https://claude.ai/artifact/14d6K7hFzYZob3q4PnBBkr
