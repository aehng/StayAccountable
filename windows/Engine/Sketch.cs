namespace StayAccountable.Engine;

/// <summary>A rectangle: screen pixels going in, grid cells coming out.</summary>
public readonly record struct Box(int Left, int Top, int Right, int Bottom);

/// <summary>
/// A rough drawing of where things sat, with nothing of what they were. The same format as the phone's
/// Sketch.kt: a 64 by 64 grid, four characters to a block, led by one for height over width in sixteenths.
/// </summary>
public static class Sketch
{
    public const int Max = 60;
    private const int Grid = 64;
    private const string Code = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    public static string? Encode(IReadOnlyList<Box> boxes, int width, int height)
    {
        if (width <= 0 || height <= 0) return null;
        var cells = boxes.Select(b => Cell(b, width, height)).OfType<Box>().Distinct()
            // A background the size of the screen says nothing and would cover the rest.
            .Where(c => Area(c) <= Grid * Grid * 9 / 10).ToList();
        for (var gap = 0; cells.Count > Max && gap <= 2; gap++) cells = Merge(cells, gap);
        if (cells.Count > Max) cells = cells.OrderByDescending(Area).Take(Max).ToList();
        if (cells.Count == 0) return null;
        return Code[Math.Clamp(height * 16 / width, 1, Grid - 1)] + string.Concat(cells.OrderBy(c => c.Top).ThenBy(c => c.Left).Select(Four));
    }

    /// <summary>Where one thing sat, to draw over the sketch.</summary>
    public static string? Spot(Box box, int width, int height) =>
        width <= 0 || height <= 0 || Cell(box, width, height) is not { } cell ? null : Four(cell);

    private static Box? Cell(Box box, int width, int height)
    {
        int left = Math.Clamp(box.Left, 0, width), top = Math.Clamp(box.Top, 0, height);
        int right = Math.Clamp(box.Right, 0, width), bottom = Math.Clamp(box.Bottom, 0, height);
        if (right <= left || bottom <= top) return null;
        return new Box(left * Grid / width, top * Grid / height, (right * Grid + width - 1) / width, (bottom * Grid + height - 1) / height);
    }

    private static string Four(Box c) => new([Code[c.Left], Code[c.Top], Code[c.Right - c.Left - 1], Code[c.Bottom - c.Top - 1]]);

    private static int Area(Box c) => (c.Right - c.Left) * (c.Bottom - c.Top);

    private static List<Box> Merge(List<Box> cells, int gap)
    {
        var merged = new List<Box>();
        foreach (var next in cells.OrderBy(c => c.Top).ThenBy(c => c.Left))
        {
            var joined = next;
            for (var i = merged.FindIndex(o => Near(o, joined, gap)); i >= 0; i = merged.FindIndex(o => Near(o, joined, gap)))
            {
                var o = merged[i];
                merged.RemoveAt(i);
                joined = new Box(Math.Min(o.Left, joined.Left), Math.Min(o.Top, joined.Top), Math.Max(o.Right, joined.Right), Math.Max(o.Bottom, joined.Bottom));
            }
            merged.Add(joined);
        }
        return merged;
    }

    private static bool Near(Box a, Box b, int gap)
    {
        var across = Math.Min(a.Right, b.Right) - Math.Max(a.Left, b.Left);
        var down = Math.Min(a.Bottom, b.Bottom) - Math.Max(a.Top, b.Top);
        var stacked = across * 2 >= Math.Min(a.Right - a.Left, b.Right - b.Left) && -down <= gap;
        var beside = down * 2 >= Math.Min(a.Bottom - a.Top, b.Bottom - b.Top) && -across <= gap;
        return stacked || beside;
    }
}
