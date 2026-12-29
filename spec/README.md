# Matching spec

Both the Android engine (`engine/`, Kotlin) and the Windows client must pass every case in `matching-cases.tsv`.

## Word list
CSV with a header row, `word,severity` (severity 1 to 10). An entry may be a phrase of several words.

## Normalization
1. Lowercase (locale independent), apply Unicode NFKD and drop combining marks.
2. A token is a run of letters, digits and `@ $ !`. Anything else separates tokens.
3. Each token is read two ways, and a hit on either counts:
   - **plain**: its runs of letters and of digits (`cat's` gives `cat`, `s`; `rule34` gives `rule`, `34`);
   - **look-alike**: trailing and leading `!` removed, then `4 @`→a, `3`→e, `1 !`→i, `0`→o, `5 $`→s, `7`→t. Only for tokens that contain a letter, so plain numbers never match.
4. Phrases match consecutive tokens.
5. Matching is whole-word only. `category` does not match `cat`.

A hit wholly inside an everyday name or saying ("cum laude", "Ford Escort", "Oral-B") is not counted.
The list is in both matchers. A look-alike reading is skipped when digits outnumber the other
characters, so model numbers such as "A55" are left alone. A token with three or more runs of digits
is a code or ID and is not cut into words.

## Repeats
The same word in the same app, and the same website where it is known, is reported once per 60 seconds.

## Case file
Tab separated: `text`, then the expected words joined by `|` (`-` for none). The word list for the cases is `cases-words.csv`.
