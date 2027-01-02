using System.Text.RegularExpressions;

namespace StayAccountable.Engine;

// What the phone's ContextJudge.kt, Severity.kt, Excerpt.kt and Redact.kt do.

/// <summary>Label is "likely", "harmless" or "unclear"; Score is above zero when the model leans explicit.</summary>
public record Judgment(string Label, float Score);

/// <summary>
/// Second opinion on a match. The model answers three numbers for the words around it: ordinary, about sex or the
/// body without being pornographic, and explicit.
/// </summary>
public class ContextJudge(Func<string, float[]> model)
{
    private const float Likely = 0f, Leaning = -1f;

    public Judgment Judge(string text)
    {
        var said = model(text);
        var (ordinary, between, explicitly) = (said[0], said[1], said[2]);
        // The log-odds that it is explicit.
        var most = Math.Max(ordinary, between);
        var score = explicitly - (most + MathF.Log(1 + MathF.Exp(Math.Min(ordinary, between) - most)));
        return new Judgment(score >= Likely ? "likely" : ordinary > between && score < Leaning ? "harmless" : "unclear", score);
    }
}

/// <summary>A very short outline of where on the screen a match sat, from UI Automation type names.</summary>
public static class Trail
{
    public static string Of(IEnumerable<string> types, bool editable)
    {
        var roles = new List<string>();
        foreach (var type in types)
        {
            var role = type switch
            {
                "Document" => "page",
                "Edit" or "ComboBox" => "text box",
                "Button" or "SplitButton" or "Hyperlink" => type == "Hyperlink" ? "link" : "button",
                "List" or "ListItem" or "Tree" or "DataGrid" => "list",
                "Image" => "image",
                "ToolBar" or "TitleBar" or "TabItem" => "toolbar",
                _ => null,
            };
            if (role != null && roles.LastOrDefault() != role) roles.Add(role);
        }
        var path = string.Join(" › ", roles.TakeLast(4));
        if (!editable) return path.Length == 0 ? "text" : path;
        return path is "" or "text" or "text box" ? "typed in a text box" : $"typed: {path}";
    }
}

/// <summary>The few words around a match, with private-looking text removed. This is all of the screen a partner sees.</summary>
public static class Excerpt
{
    private const int Side = 8, Limit = 160, LongestPhrase = 4;
    private static readonly Regex Space = new(@"\s+", RegexOptions.Compiled);

    /// <summary>
    /// The words that can be read somewhere on the screen, out of those found in all of it. One that is only
    /// in a web address path or a random code was not on the page. A phrase may be split over pieces.
    /// </summary>
    public static HashSet<Word> Readable(Matcher matcher, IEnumerable<Word> found, IReadOnlyList<string> texts) =>
        found.Where(word => word.Text.Contains(' ') || texts.Any(text =>
            matcher.Count(text).ContainsKey(word) && Around(matcher, word.Text, text) != null)).ToHashSet();

    public static string? Around(Matcher matcher, string word, string text)
    {
        var words = Space.Split(Redact.Clean(text)).Where(w => w.Length > 0).ToArray();
        for (var size = 1; size <= LongestPhrase; size++)
            for (var start = 0; start + size <= words.Length; start++)
            {
                if (!matcher.Match(string.Join(' ', words, start, size)).Any(w => w.Text == word)) continue;
                // Not the "cum" of "cum laude": the words around must agree that this one counts.
                var before = words[Math.Max(0, start - LongestPhrase)..start];
                var after = words[(start + size)..Math.Min(words.Length, start + size + LongestPhrase)];
                int Times(IEnumerable<string> part) => matcher.Count(string.Join(' ', part)).FirstOrDefault(f => f.Key.Text == word).Value;
                if (Times(before.Concat(words[start..(start + size)]).Concat(after)) > Times(before) + Times(after))
                    return Cut(words, start, start + size);
            }
        return null;
    }

    private static string Cut(string[] words, int from, int to)
    {
        for (var side = Side; ; side--)
        {
            var start = Math.Max(0, from - side);
            var end = Math.Min(words.Length, to + side);
            var excerpt = (start > 0 ? "… " : "") + string.Join(' ', words[start..end]) + (end < words.Length ? " …" : "");
            if (excerpt.Length <= Limit || side == 0) return excerpt.Length <= Limit ? excerpt : excerpt[..Limit];
        }
    }
}

/// <summary>Removes what looks like an address, a number or a secret. A secret written as an ordinary word will get through.</summary>
public static class Redact
{
    private const RegexOptions Options = RegexOptions.Compiled | RegexOptions.CultureInvariant;
    private static readonly Regex Email = new(@"[^\s@]+@[^\s@]+\.[^\s@]+", Options);
    private static readonly Regex Web = new(@"https?://(?:www\.)?([^/\s?#]+)\S*", Options | RegexOptions.IgnoreCase);
    private static readonly Regex BarePath = new(@"\b(?:www\.)?((?:[a-z0-9-]+\.)+[a-z]{2,})/\S*", Options | RegexOptions.IgnoreCase);
    private static readonly Regex NamedPassword = new(@"\b((?:password|passcode|passwd)\s*(?:is|:|=))\s*\S+", Options | RegexOptions.IgnoreCase);
    private static readonly Regex NamedCode = new(@"\b((?:pin|code|otp)(?:\s*(?:is|:|=))?)\s*(?=\S*\d)\S+", Options | RegexOptions.IgnoreCase);
    private static readonly Regex Token = new(@"\S+", Options);
    private static readonly Regex Number = new(@"\d(?:[ -]?\d){3,}", Options);

    public static string Clean(string text)
    {
        var result = Email.Replace(text, "[email]");
        result = Web.Replace(result, "$1");
        result = BarePath.Replace(result, "$1");
        result = NamedPassword.Replace(result, "$1 [hidden]");
        result = NamedCode.Replace(result, "$1 [hidden]");
        result = Token.Replace(result, m => LooksSecret(m.Value) ? "[hidden]" : m.Value);
        return Number.Replace(result, "[number]");
    }

    private static bool LooksSecret(string token)
    {
        if (token.Length < 8) return false;
        var letters = token.Any(char.IsLetter);
        var digits = token.Any(char.IsDigit);
        var symbols = token.Any(c => !char.IsLetterOrDigit(c) && !".,'’-()[]:;!?\"".Contains(c));
        return (letters && digits && (symbols || token.Length >= 12)) || (token.Length >= 24 && letters && !token.Contains('.'));
    }
}
