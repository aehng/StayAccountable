using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace StayAccountable.Engine;

// The C# twin of the Kotlin engine in /engine. Both must pass /spec/matching-cases.tsv.

/// <summary>One entry of the word list. <see cref="Text"/> may be a phrase.</summary>
public record Word(string Text, int Severity);

public static class WordList
{
    /** The built-in list with a partner's weights over it: 0 turns a word off, and new words are added. */
    public static List<Word> Apply(IEnumerable<Word> words, IReadOnlyDictionary<string, int> weights)
    {
        var changes = new Dictionary<string, int>();
        foreach (var (text, severity) in weights)
            if (text.Trim().Length > 0) changes[text.Trim().ToLowerInvariant()] = severity;
        var list = words.ToList();
        var known = list.Select(w => w.Text).ToHashSet();
        return list.Select(w => w with { Severity = changes.GetValueOrDefault(w.Text, w.Severity) }).Where(w => w.Severity > 0)
            .Concat(changes.Where(c => !known.Contains(c.Key) && c.Value > 0).Select(c => new Word(c.Key, c.Value)))
            .ToList();
    }

    public static List<Word> Parse(string csv) => csv.Split('\n').Skip(1)
        .Select(line => line.Split(','))
        .Where(p => p.Length == 2 && p[0].Trim().Length > 0 && int.TryParse(p[1].Trim(), out _))
        .Select(p => new Word(p[0].Trim().ToLowerInvariant(), int.Parse(p[1].Trim(), CultureInfo.InvariantCulture)))
        .ToList();
}

public class Matcher
{
    private static readonly Regex Token = new(@"[\p{L}\p{N}@$!]+", RegexOptions.Compiled);
    private static readonly Regex Letters = new(@"\p{L}+", RegexOptions.Compiled);
    private static readonly Regex Marks = new(@"\p{M}+", RegexOptions.Compiled);
    private static readonly Dictionary<char, char> LookAlikes = new()
    {
        ['4'] = 'a', ['@'] = 'a', ['3'] = 'e', ['1'] = 'i', ['!'] = 'i',
        ['0'] = 'o', ['5'] = 's', ['$'] = 's', ['7'] = 't',
    };

    // Keyed by the entry's plain tokens joined with spaces.
    private readonly Dictionary<string, Word> entries = new();
    private readonly int longest;

    public Matcher(IEnumerable<Word> words)
    {
        foreach (var word in words)
        {
            var key = Tokens(word.Text).SelectMany(Plain).ToList();
            if (key.Count == 0) continue;
            entries[string.Join(' ', key)] = word;
            longest = Math.Max(longest, key.Count);
        }
    }

    public List<Word> Match(string text)
    {
        var tokens = Tokens(text);
        var found = new HashSet<Word>();
        Scan(tokens.SelectMany(Plain).ToList(), found);
        Scan(tokens.Select(LookAlike).OfType<string>().ToList(), found);
        return found.OrderByDescending(w => w.Severity).ToList();
    }

    private void Scan(List<string> stream, HashSet<Word> found)
    {
        for (var start = 0; start < stream.Count; start++)
        {
            var key = new StringBuilder();
            for (var end = start; end < stream.Count && end - start < longest; end++)
            {
                if (end > start) key.Append(' ');
                key.Append(stream[end]);
                if (entries.TryGetValue(key.ToString(), out var word)) found.Add(word);
            }
        }
    }

    private static List<string> Tokens(string text)
    {
        string folded;
        try { folded = text.Normalize(NormalizationForm.FormKD); }
        catch (ArgumentException) { folded = text; } // screen text can contain broken surrogate pairs
        folded = Marks.Replace(folded, "").ToLowerInvariant();
        return Token.Matches(folded).Select(m => m.Value).ToList();
    }

    private static IEnumerable<string> Plain(string token) => Letters.Matches(token).Select(m => m.Value);

    private static string? LookAlike(string token)
    {
        var trimmed = token.Trim('!');
        if (!trimmed.Any(char.IsLetter)) return null;
        return string.Concat(trimmed.Select(c => LookAlikes.GetValueOrDefault(c, c)));
    }
}

/// <summary>Reports the same word in the same app at most once per window.</summary>
public class RepeatFilter(long windowMs = 60_000, Func<long>? clock = null)
{
    private readonly Func<long> now = clock ?? (() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
    private readonly Dictionary<(string, string), long> last = new();

    public bool Allow(string word, string app)
    {
        var time = now();
        if (last.TryGetValue((word, app), out var previous) && time - previous >= 0 && time - previous < windowMs) return false;
        last[(word, app)] = time;
        return true;
    }
}
