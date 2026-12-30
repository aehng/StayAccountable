using System.Text.RegularExpressions;

namespace StayAccountable.Engine;

// The twin of PictureContext.kt.

/// <summary>A picture says nothing by itself, so one line of the screen's text is kept with its flag.</summary>
public static class PictureContext
{
    private const int Asked = 8, Words = 16, Limit = 160;
    private static readonly Regex Space = new(@"\s+", RegexOptions.Compiled);

    /// <summary>
    /// Of the longest few lines, the one the context model ranks highest, however low that is, cleaned.
    /// Without the model, the longest. Null when the screen has only short labels.
    /// </summary>
    public static string? Line(IEnumerable<string> texts, Func<string, float?> score) =>
        texts.SelectMany(text => text.Split('\n'))
            .Select(line => Space.Split(Redact.Clean(line)).Where(word => word.Length > 0).ToArray())
            .Where(words => words.Length >= 3)
            .DistinctBy(words => string.Join(' ', words))
            .OrderByDescending(words => words.Length)
            .Take(Asked)
            .Select(words =>
            {
                var line = string.Join(' ', words.Take(Words));
                return (line.Length > Limit ? line[..Limit] : line) + (words.Length > Words ? " …" : "");
            })
            .Select(line => (Line: line, Score: score(line) ?? float.MinValue))
            .OrderByDescending(ranked => ranked.Score)
            .Select(ranked => ranked.Line)
            .FirstOrDefault();
}
