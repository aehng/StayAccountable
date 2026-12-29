using System.Globalization;
using System.Text;

namespace StayAccountable.Engine;

/// <summary>
/// BERT's uncased tokenizer, as the context model was trained with: lower case, accents off, punctuation
/// apart, then each word cut into the longest pieces in the model's vocabulary. A token's id is its position.
/// The twin of WordPiece.kt.
/// </summary>
public class WordPiece
{
    private readonly Dictionary<string, long> ids = new(StringComparer.Ordinal);
    private readonly long unknown, start, end;
    private readonly int maxTokens;

    public WordPiece(IReadOnlyList<string> vocab, int maxTokens = 128)
    {
        this.maxTokens = maxTokens;
        for (var i = 0; i < vocab.Count; i++) ids[vocab[i]] = i;
        (unknown, start, end) = (ids["[UNK]"], ids["[CLS]"], ids["[SEP]"]);
    }

    public long[] Encode(string text)
    {
        var result = new List<long>(maxTokens) { start };
        foreach (var word in Words(text))
        {
            if (result.Count >= maxTokens - 1) break;
            result.AddRange(Pieces(word));
        }
        if (result.Count > maxTokens - 1) result.RemoveRange(maxTokens - 1, result.Count - (maxTokens - 1));
        result.Add(end);
        return result.ToArray();
    }

    private static string[] Words(string text)
    {
        // Screen text can hold broken surrogate pairs, which cannot be normalised.
        var whole = new StringBuilder(text.Length);
        foreach (var rune in text.EnumerateRunes()) whole.Append(rune.ToString());
        var plain = whole.ToString().ToLowerInvariant().Normalize(NormalizationForm.FormD);
        var spaced = new StringBuilder(plain.Length);
        foreach (var rune in plain.EnumerateRunes())
        {
            var c = rune.Value;
            var type = Rune.GetUnicodeCategory(rune);
            if (c is ' ' or '\t' or '\n' or '\r' || type == UnicodeCategory.SpaceSeparator) spaced.Append(' ');
            else if (c is 0 or 0xFFFD || type is UnicodeCategory.Control or UnicodeCategory.Format
                     or UnicodeCategory.PrivateUse or UnicodeCategory.Surrogate or UnicodeCategory.NonSpacingMark) continue;
            else if (IsPunctuation(c, type) || IsHan(c)) spaced.Append(' ').Append(rune.ToString()).Append(' ');
            else spaced.Append(rune.ToString());
        }
        return spaced.ToString().Split(' ', StringSplitOptions.RemoveEmptyEntries);
    }

    private IEnumerable<long> Pieces(string word)
    {
        if (word.Length > 100) return [unknown];
        var found = new List<long>();
        var from = 0;
        while (from < word.Length)
        {
            var to = word.Length;
            long? id = null;
            for (; to > from; to--)
                if (ids.TryGetValue(from == 0 ? word[from..to] : "##" + word[from..to], out var piece)) { id = piece; break; }
            if (id is not { } match) return [unknown];
            found.Add(match);
            from = to;
        }
        return found;
    }

    // BERT counts every ASCII symbol as punctuation, including $ + < = > ^ ` | ~.
    private static bool IsPunctuation(int c, UnicodeCategory type) =>
        c is >= 33 and <= 47 or >= 58 and <= 64 or >= 91 and <= 96 or >= 123 and <= 126 ||
        type is UnicodeCategory.ConnectorPunctuation or UnicodeCategory.DashPunctuation or UnicodeCategory.OpenPunctuation
            or UnicodeCategory.ClosePunctuation or UnicodeCategory.InitialQuotePunctuation
            or UnicodeCategory.FinalQuotePunctuation or UnicodeCategory.OtherPunctuation;

    private static bool IsHan(int c) =>
        c is >= 0x4E00 and <= 0x9FFF or >= 0x3400 and <= 0x4DBF or >= 0x20000 and <= 0x2A6DF or >= 0x2A700 and <= 0x2CEAF
            or >= 0xF900 and <= 0xFAFF or >= 0x2F800 and <= 0x2FA1F;
}
