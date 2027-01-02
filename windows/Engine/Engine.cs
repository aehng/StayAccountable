using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace StayAccountable.Engine;

// The C# twin of the Kotlin engine in /engine. Both must pass /spec/matching-cases.tsv.

/// <summary>One entry of the word list. <see cref="Text"/> may be a phrase. Chosen when a partner set its weight.</summary>
public record Word(string Text, int Severity, bool Chosen = false);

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
        return list.Select(w => changes.TryGetValue(w.Text, out var set) ? new Word(w.Text, set, true) : w).Where(w => w.Severity > 0)
            .Concat(changes.Where(c => !known.Contains(c.Key) && c.Value > 0).Select(c => new Word(c.Key, c.Value, true)))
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
    private static readonly Regex Runs = new(@"\p{L}+|\p{N}+", RegexOptions.Compiled);
    private static readonly Regex Digits = new(@"\p{N}+", RegexOptions.Compiled);
    private static readonly Regex Marks = new(@"\p{M}+", RegexOptions.Compiled);
    private static readonly Dictionary<char, char> LookAlikes = new()
    {
        ['4'] = 'a', ['@'] = 'a', ['3'] = 'e', ['1'] = 'i', ['!'] = 'i',
        ['0'] = 'o', ['5'] = 's', ['$'] = 's', ['7'] = 't',
    };

    // Everyday names and sayings. The Kotlin engine holds the same list.
    private static readonly string[][] Innocent = new[]
    {
        "bj s wholesale", "bj s club", "bj s restaurant", "bj s brewhouse", "cum laude", "ford escort",
        "police escort", "military escort", "armed escort", "escort mission", "oral b", "oral history",
        "oral surgery", "oral health", "oral hygiene", "naked eye", "cumming ga", "cumming georgia",
        "cock a doodle", "blue tit", "blue tits", "pussy willow", "pussy willows", "sex male female",
        "moby dick", "dick cheney", "dick clark", "dick tracy", "dick van dyke", "dick s sporting goods",
        "philip k dick", "spotted dick", "super bowl xxx", "chicken breast", "chicken breasts", "turkey breast",
        "duck breast", "breast cancer", "breast milk", "breast pump", "same sex marriage", "sex offender", "sex ed",
        "sex education", "sex discrimination", "sex trafficking",
    }.Select(phrase => phrase.Split(' ')).ToArray();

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

    public List<Word> Match(string text) => Count(text).Keys.OrderByDescending(w => w.Severity).ToList();

    /** How many times each entry appears. */
    public Dictionary<Word, int> Count(string text)
    {
        var tokens = Tokens(text);
        var found = Scan(tokens.SelectMany(Plain).ToList());
        // The two readings see most words twice, so the larger count stands rather than the sum.
        foreach (var (word, times) in Scan(tokens.Select(LookAlike).OfType<string>().ToList()))
            found[word] = Math.Max(times, found.GetValueOrDefault(word));
        return found;
    }

    private Dictionary<Word, int> Scan(List<string> stream)
    {
        var found = new Dictionary<Word, int>();
        // A match wholly inside an everyday name or saying, such as "cum laude", is not counted.
        var innocent = new List<(int From, int To)>();
        foreach (var phrase in Innocent)
            for (var at = 0; at + phrase.Length <= stream.Count; at++)
                if (stream.Skip(at).Take(phrase.Length).SequenceEqual(phrase)) innocent.Add((at, at + phrase.Length - 1));
        for (var start = 0; start < stream.Count; start++)
        {
            var key = new StringBuilder();
            for (var end = start; end < stream.Count && end - start < longest; end++)
            {
                if (end > start) key.Append(' ');
                key.Append(stream[end]);
                if (entries.TryGetValue(key.ToString(), out var word) && !innocent.Any(i => start >= i.From && end <= i.To))
                    found[word] = found.GetValueOrDefault(word) + 1;
            }
        }
        return found;
    }

    private static List<string> Tokens(string text)
    {
        string folded;
        try { folded = text.Normalize(NormalizationForm.FormKD); }
        catch (ArgumentException) { folded = text; } // screen text can contain broken surrogate pairs
        folded = Marks.Replace(folded, "").ToLowerInvariant();
        return Token.Matches(folded).Select(m => m.Value).ToList();
    }

    // A code or random ID, such as part of a web address, is not cut into words.
    private static IEnumerable<string> Plain(string token) =>
        Digits.Matches(token).Count >= 3 ? new[] { token } : Runs.Matches(token).Select(m => m.Value);

    private static string? LookAlike(string token)
    {
        var trimmed = token.Trim('!');
        if (!trimmed.Any(char.IsLetter)) return null;
        // Model numbers such as "A55" are not disguised words: digits do not outnumber the rest.
        if (trimmed.Count(char.IsDigit) * 2 > trimmed.Length) return null;
        return string.Concat(trimmed.Select(c => LookAlikes.GetValueOrDefault(c, c)));
    }
}

/// <summary>Reports the same word in the same app and website at most once per window.</summary>
public class RepeatFilter(long windowMs = 60_000, Func<long>? clock = null)
{
    private readonly Func<long> now = clock ?? (() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
    private readonly Dictionary<(string, string, string?), long> last = new();

    public bool Allow(string word, string app, string? site = null)
    {
        var time = now();
        if (last.TryGetValue((word, app, site), out var previous) && time - previous >= 0 && time - previous < windowMs) return false;
        last[(word, app, site)] = time;
        return true;
    }
}

/// <summary>How context changes a match, as the phone's Severity does.</summary>
public static class Severity
{
    /** The most a word that health writing uses plainly counts for on a health or anatomy page: Medium. */
    public const int HealthCap = 7;

    /** The most a screen can score when this is the strongest thing on it: the top of its level. */
    public static int Ceiling(int strongest) => strongest >= 8 ? 10 : strongest >= 5 ? 7 : 4;

    private static readonly HashSet<string> Clinical = new()
    {
        "breast", "breasts", "nipple", "nipples", "vagina", "vulva", "clitoris", "clit", "penis", "testicles", "scrotum",
        "anus", "buttocks", "sex", "intercourse", "orgasm", "orgasms", "climax", "erection", "aroused", "masturbation",
        "masturbate", "masturbating", "vibrator", "sex toys",
    };

    private static readonly System.Text.RegularExpressions.Regex HealthWords = new(
        @"\b(anatomy|anatomical|physiology|symptoms?|diagnosis|medical|health|disease|infection|cancer|glands?|tissue|nerves?|treatment|wikipedia)\b",
        System.Text.RegularExpressions.RegexOptions.IgnoreCase | System.Text.RegularExpressions.RegexOptions.CultureInvariant);

    public static bool IsClinical(string word) => Clinical.Contains(word);

    /** Whether a medium word beside a suspicious picture is enough for High. Not health words, clothes or affection. */
    public static bool BacksPicture(string word) => word.Length > 0 && word != ScreenEntry.PictureWord
        && !Clinical.Contains(word) && !Affection.Contains(word) && !ImageCheck.Worn.Contains(word);

    /** Two different health words on a screen. One alone turns up in too much other writing. */
    public static bool IsHealthPage(string screen) =>
        HealthWords.Matches(screen).Select(m => m.Value.ToLowerInvariant().TrimEnd('s')).Distinct().Take(2).Count() == 2;

    private static readonly HashSet<string> Affection = new() { "kiss", "flirt", "romance" };

    private static readonly System.Text.RegularExpressions.Regex Story = new(
        @"\b(cartoons?|animated|animation|children['’]s|fairy ?tales?|puppets?|disney|pixar)\b",
        System.Text.RegularExpressions.RegexOptions.IgnoreCase | System.Text.RegularExpressions.RegexOptions.CultureInvariant);

    /** An encyclopedia article is about its subject, not the thing itself: its words count HealthCap at most. */
    public static int OnSite(int severity, string? site, bool chosen = false) =>
        !chosen && site != null && (site == "wikipedia.org" || site.EndsWith(".wikipedia.org", StringComparison.Ordinal))
            ? Math.Min(severity, HealthCap) : severity;

    /** Only explicit context makes a word High; unclear holds it at Medium and harmless at Low, unless a partner chose its weight.
        The model calls a kiss in a cartoon or a children's story explicit, so there "likely" does not raise the everyday words. */
    // A sex toy is High wherever it is named, so unclear context does not hold these down.
    private static readonly HashSet<string> Toys = ["dildo", "dildos", "vibrator", "vibrators", "sex toy", "sex toys", "butt plug", "butt plugs", "fleshlight"];

    public static int InContext(int severity, string? label, string word = "", string around = "", bool chosen = false) => label switch
    {
        "likely" when Affection.Contains(word) && Story.IsMatch(around) => severity,
        "likely" => Math.Max(severity, 8),
        "unclear" => chosen || Toys.Contains(word) ? severity : Math.Min(severity, 7),
        "harmless" => severity >= 8 ? (chosen ? 5 : 4) : severity >= 5 ? 3 : severity,
        _ => severity,
    };
}

/// <summary>One thing found on a screen. <see cref="Listed"/> is the word list's level before context.</summary>
public record Item(
    string Word, int Severity, int Count, string? Spot = null, string? Snippet = null, string? Where = null,
    string? Context = null, double? Score = null, int? Listed = null, bool Health = false, bool Quiet = false,
    bool? Supported = null, string? Nearby = null);

/// <summary>A later screen of an entry: its sketch, and the words first seen on it.</summary>
public record Shot(long At, string Sketch, List<string> Words);

/// <summary>
/// Everything found on one screen, recorded as one entry. It scores the strongest item, plus half the
/// second and a quarter of the third, up to the top of the strongest item's level. A repeat adds nothing, and neither does an item judged
/// harmless unless it is the strongest thing there. A screen of health or anatomy writing is held at Medium:
/// the words it uses plainly count 7 at most, and so does the screen, unless something else there counts 5 or more.
/// Words and picture are scored together: a medium word beside a suspicious picture is High, which neither is alone.
/// </summary>
public class ScreenEntry
{
    public const string PictureWord = "picture";
    /// <summary>
    /// The most screens one entry keeps a sketch of, the first included. All are kept for now. Lower it if storage
    /// gets tight: the worst are kept, and the words of the rest are still recorded. As the phone's.
    /// </summary>
    public const int MaxScreens = int.MaxValue;
    private readonly List<Shot> later = new();
    private readonly Dictionary<string, Item> found = new();

    public bool Has(string word) => found.ContainsKey(word);

    public bool HasPicture => Has(PictureWord);

    /** The window as it was at the first find, as Sketch writes it. */
    public string? Sketch { get; set; }

    /// <summary>Keeps the sketch of the window in which <paramref name="words"/> were first seen, when that was not the first.</summary>
    public void Screen(long at, string sketch, IEnumerable<string> words)
    {
        var seen = words.ToList();
        if (seen.Count > 0) later.Add(new Shot(at, sketch, seen));
    }

    // The worst of the later screens, as many as there is room for, in the order they were seen.
    private List<Shot> Kept => later
        .OrderByDescending(s => s.Words.Max(w => found.GetValueOrDefault(w)?.Severity ?? 0))
        .Take(MaxScreens - 1).OrderBy(s => s.At).ToList();

    public List<Shot>? Screens => later.Count > 0 ? Kept : null;

    public void Add(
        string word, int severity, int count, string? spot = null, string? snippet = null, string? where = null,
        string? context = null, double? score = null, int? listed = null, bool health = false) =>
        found[word] = new Item(word, severity, count, spot, snippet, where, context, score, listed, health);

    /** Read again: the count is the most seen at once. */
    public void Seen(string word, int count)
    {
        if (found.TryGetValue(word, out var item)) found[word] = item with { Count = Math.Max(item.Count, count) };
    }

    /// <summary>
    /// Several checks of the same screen are one item, at the surest of them. A <paramref name="quiet"/> one scored
    /// under the partner's level: kept with its score so a more sensitive level can bring it back, but it adds
    /// nothing to the score meanwhile.
    /// </summary>
    public void Picture(int severity, double score, bool quiet = false, bool supported = true, string? nearby = null)
    {
        var before = found.GetValueOrDefault(PictureWord);
        var checks = (before?.Count ?? 0) + 1;
        // A picture that counts is never replaced by a quiet one, however much higher that one scored.
        var better = before == null || (before.Quiet == quiet ? score > before.Score : before.Quiet);
        found[PictureWord] = better
            ? new Item(PictureWord, severity, checks, Context: PictureWord, Score: score, Quiet: quiet, Supported: supported, Nearby: nearby)
            : before with { Count = checks };
    }

    private static bool Plain(Item item) => item.Health && Engine.Severity.IsClinical(item.Word);

    private bool Held => found.Values.Any(Plain) && !found.Values.Any(i => !Plain(i) && i.Severity >= 5);

    private const int MinRecorded = 4;

    /** Mild words alone, and medium ones the model judged harmless, are not worth a record. */
    public bool WorthRecording => found.Count > 0 && Severity >= MinRecorded;

    /** Strongest first, as they count. Health is kept only when it held the score down. */
    public List<Item> Items
    {
        get
        {
            var held = Held;
            // A word whose screen there was no room for has no sketch to be placed on.
            var unplaced = later.Except(Kept).SelectMany(s => s.Words).ToHashSet();
            return found.Values
                .Select(i => unplaced.Contains(i.Word) ? i with { Spot = null } : i)
                .Select(i => !held ? i with { Health = false }
                    : i.Severity <= Engine.Severity.HealthCap ? i
                    : i with { Severity = Engine.Severity.HealthCap, Listed = i.Listed ?? i.Severity })
                .OrderByDescending(i => i.Severity).ToList();
        }
    }

    /** The strongest word, or the picture when that is all there is. */
    public string Lead => (Items.FirstOrDefault(i => i.Word != PictureWord) ?? Items[0]).Word;

    public int Severity
    {
        get
        {
            // An entry that is nothing but a quiet picture keeps its own score, for when it is brought back.
            var ranked = Items.Where(i => !i.Quiet).ToList();
            if (ranked.Count == 0) ranked = Items;
            if (ranked.Count == 0) return 0;
            var more = ranked.Skip(1).Where(i => i.Context != "harmless").ToList();
            var quarters = ranked[0].Severity * 4 + (more.Count > 0 ? more[0].Severity * 2 : 0) + (more.Count > 1 ? more[1].Severity : 0);
            var score = Math.Min(quarters / 4, Engine.Severity.Ceiling(ranked[0].Severity));
            var together = score is >= 5 and <= 7
                && ranked.Any(i => i.Word == PictureWord && !i.Quiet && i.Severity >= 5)
                && ranked.Any(i => i.Severity is >= 5 and <= 7 && i.Context != "harmless" && Engine.Severity.BacksPicture(i.Word));
            return together ? 8 : score;
        }
    }
}

/** Flagged screens in the same app, less than five minutes apart, are one visit. As the phone's Visit. */
public record Visit(string Id, long Last)
{
    public const long GapMs = 5 * 60 * 1000;

    public static Visit Next(Visit? previous, long at, Func<string> id) =>
        previous != null && at - previous.Last >= 0 && at - previous.Last < GapMs ? previous with { Last = at } : new Visit(id(), at);
}
