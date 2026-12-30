namespace StayAccountable.Engine;

// The twin of ImageCheck.kt.

/// <summary>A square part of a picture, in pixels.</summary>
public record Square(int X, int Y, int Side);

/// <summary>How faint a score gets flagged. A partner picks one.</summary>
public enum Sensitivity { High, Medium, Low }

/// <summary>The rules for checking pictures of the screen. The model itself runs in the app.</summary>
public static class ImageCheck
{
    private const float Sure = 0.9f;
    private static readonly HashSet<string> Affection = new() { "kiss", "flirt", "romance" };

    /// <summary>Whether the listed words on a screen back up a faint picture. Everyday affection words do not.</summary>
    public static bool Supports(IEnumerable<string> words) => words.Any(word => !Affection.Contains(word));

    public static Sensitivity Level(string? key) =>
        key switch { "medium" => Sensitivity.Medium, "low" => Sensitivity.Low, _ => Sensitivity.High };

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

    /// <summary>The severity to record for a score, or null for no flag. A faint score counts as medium,
    /// and only when the screen's words support it.</summary>
    public static int? Severity(float score, Sensitivity level, bool supported = true)
    {
        var from = level switch { Sensitivity.Medium => 0.3f, Sensitivity.Low => 0.9f, _ => 0.2f };
        return score < from || (score < Sure && !supported) ? null : score >= Sure ? 9 : 5;
    }
}
