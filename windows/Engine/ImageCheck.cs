namespace StayAccountable.Engine;

// The twin of ImageCheck.kt.

/// <summary>A square part of a picture, in pixels.</summary>
public record Square(int X, int Y, int Side);

/// <summary>How faint a score gets flagged. A partner picks one.</summary>
public enum Sensitivity { High, Medium, Low }

/// <summary>The rules for checking pictures of the screen. The model itself runs in the app.</summary>
public static class ImageCheck
{
    private const float Sure = 0.9f, SuspiciousFrom = 0.5f, Confirmed = 0.7f;
    internal static readonly HashSet<string> Worn = new() { "swimsuit", "bikini", "beachwear", "lingerie", "underwear", "panties", "bra", "bras" };
    private static readonly HashSet<string> Affection = new() { "kiss", "flirt", "romance" };

    /// <summary>Whether the listed words on a screen back up a faint picture. Everyday affection words do not.</summary>
    public static bool Supports(IEnumerable<string> words) => words.Any(word => !Affection.Contains(word));

    public static Sensitivity Level(string? key) =>
        key switch { "medium" => Sensitivity.Medium, "low" => Sensitivity.Low, _ => Sensitivity.High };

    /// <summary>Whether the screen's words say the picture is of clothes: a shop's "bra" or "bikini", and no strong word.
    /// Both models can take a worn set of underwear for more than it is.</summary>
    public static bool Clothes(IReadOnlyCollection<Word> words) => words.Any(word => Worn.Contains(word.Text)) && words.All(word => word.Severity < 8);

    /// <summary>The model sees one square at a time, so a tall or wide screen is checked end by end.</summary>
    public static List<Square> Squares(int width, int height)
    {
        var side = Math.Min(width, height);
        var length = Math.Max(width, height);
        var count = Math.Max(1, (int)Math.Ceiling((float)length / side - 0.15f));
        return Enumerable.Range(0, count).Select(i =>
        {
            var start = count == 1 ? (length - side) / 2 : (length - side) * i / (count - 1);
            return height > width ? new Square(0, start, side) : new Square(start, 0, side);
        }).ToList();
    }

    /// <summary>Whether the first model's answer is worth asking the second, slower one about.</summary>
    public static bool Suspicious(float first) => first >= SuspiciousFrom;

    /// <summary>One score from the two models: only what the second confirms counts as sure, and anything else stays
    /// faint. The second is null when it was not asked.</summary>
    public static float Agreed(float first, float? second) =>
        second == null ? first : second >= Confirmed ? Math.Max(first, Sure) : Faint(first);

    /// <summary>A score kept under what counts as sure.</summary>
    public static float Faint(float score) => Math.Min(score, Sure - 0.01f);

    /// <summary>The severity to record for a score, or null for no flag. A faint score counts as medium,
    /// and only when the screen's words support it.</summary>
    public static int? Severity(float score, Sensitivity level, bool supported = true)
    {
        var from = level switch { Sensitivity.Medium => 0.3f, Sensitivity.Low => 0.9f, _ => 0.2f };
        return score < from || (score < Sure && !supported) ? null : score >= Sure ? 9 : 5;
    }

    private const int SmallestPart = 200, MostParts = 6;
    private const float PartConfirmed = 0.85f;

    /// <summary>The pictures on a screen worth a look of their own: clipped to the screen, big enough, the largest first.</summary>
    public static List<Box> Parts(IEnumerable<Box> pictures, int width, int height) => pictures
        .Select(b => new Box(Math.Max(0, b.Left), Math.Max(0, b.Top), Math.Min(width, b.Right), Math.Min(height, b.Bottom)))
        .Where(b => b.Right - b.Left >= SmallestPart && b.Bottom - b.Top >= SmallestPart)
        .Distinct().OrderByDescending(b => (long)(b.Right - b.Left) * (b.Bottom - b.Top)).Take(MostParts).ToList();

    /// <summary>What one picture on a screen adds: only a sure result, and it needs the second model to be surer
    /// than for the whole screen. Null adds nothing.</summary>
    public static float? Part(float first, float? second) =>
        Suspicious(first) && second >= PartConfirmed ? Math.Max(first, Sure) : null;
}
