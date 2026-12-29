namespace StayAccountable.Engine;

/// <summary>A rectangle: screen pixels going in, grid cells coming out. Kind says what sat there.</summary>
public readonly record struct Box(int Left, int Top, int Right, int Bottom, int Kind = 0);

/// <summary>
/// A drawing of where things sat and what sort of thing each was, with none of what they held. The same format
/// as the phone's Sketch.kt: `~`, height over width in sixteenths, then five characters (30 bits) to a block:
/// left (64 across), top (128 down), width, height and kind. Kinds 0 to 11 are text.
/// </summary>
public static class Sketch
{
    public const int Max = 100;
    public const int Picture = 12, Button = 13, Field = 14, Card = 15;
    private const int Across = 64, Down = 128;
    private const string Code = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    /// <summary>The kind of a run of characters in a box, where a line of ordinary text is so many pixels high.</summary>
    public static int Text(int chars, int width, int height, int line)
    {
        var rows = (double)height / Math.Max(line, 1);
        // Ordinary letters are a little under half as wide as the line is high.
        var needed = chars * line * 0.42 / Math.Max(width, 1);
        // Short words in a tall box are one line of big letters.
        var lines = needed * rows <= 1.2 ? 1 : Math.Clamp(Round(rows), 1, 4);
        var last = lines == 1 ? needed * Math.Max(rows, 1) : needed % 1;
        var full = last <= 0 || last > 0.75 ? 2 : last > 0.4 ? 1 : 0;
        return (lines - 1) * 3 + (needed >= lines ? 2 : full);
    }

    /// <summary>What to draw for one thing in a window, by its UI Automation type, or null for a mere holder.</summary>
    public static int? What(string type, bool leaf, int chars, Box box, int width, int height, int line)
    {
        var area = (long)(box.Right - box.Left) * (box.Bottom - box.Top);
        var screen = (long)width * height;
        return type switch
        {
            "Edit" or "ComboBox" => Field,
            "Button" or "SplitButton" or "CheckBox" or "RadioButton" => Button,
            "Image" => Picture,
            "ListItem" or "DataItem" or "TreeItem" when !leaf && area >= screen / 100 && area < screen / 2 => Card,
            _ when leaf && chars > 0 => Text(chars, box.Right - box.Left, box.Bottom - box.Top, line),
            _ => null,
        };
    }

    public static string? Encode(IReadOnlyList<Box> boxes, int width, int height)
    {
        if (width <= 0 || height <= 0) return null;
        var cells = boxes.Select(b => Cell(b, width, height, Down)).OfType<Box>().DistinctBy(c => c with { Kind = 0 })
            // A background the size of the screen says nothing and would cover the rest.
            .Where(c => Area(c) <= Across * Down * 9 / 10).ToList();
        for (var gap = 0; cells.Count > Max && gap <= 4; gap++) cells = Merge(cells, gap);
        if (cells.Count > Max) cells = cells.OrderByDescending(Area).Take(Max).ToList();
        if (cells.Count == 0) return null;
        // Holders first, so that what they hold is drawn over them.
        var ordered = cells.OrderBy(c => c.Kind != Card).ThenBy(c => c.Top).ThenBy(c => c.Left);
        return "~" + Code[Math.Clamp(height * 16 / width, 1, 63)] + string.Concat(ordered.Select(Five));
    }

    /// <summary>Where one word sat: four characters on a grid of 64 by 64.</summary>
    public static string? Spot(Box box, int width, int height) =>
        width <= 0 || height <= 0 || Cell(box, width, height, Across) is not { } c
            ? null
            : new string([Code[c.Left], Code[c.Top], Code[c.Right - c.Left - 1], Code[c.Bottom - c.Top - 1]]);

    private static string Five(Box c)
    {
        var value = ((((c.Left * Down + c.Top) * Across + (c.Right - c.Left - 1)) * Down) + (c.Bottom - c.Top - 1)) * 16 + c.Kind;
        return string.Create(5, value, (span, v) => { for (var i = 0; i < 5; i++) span[i] = Code[(v >> (24 - i * 6)) & 63]; });
    }

    private static int Round(double value) => (int)Math.Floor(value + 0.5);

    private static Box? Cell(Box box, int width, int height, int down)
    {
        var left = Math.Clamp(box.Left, 0, width);
        var top = Math.Clamp(box.Top, 0, height);
        var right = Math.Clamp(box.Right, 0, width);
        var bottom = Math.Clamp(box.Bottom, 0, height);
        if (right <= left || bottom <= top) return null;
        // To the nearest line of the grid, and never nothing.
        var x = Math.Min(Round((double)left * Across / width), Across - 1);
        var y = Math.Min(Round((double)top * down / height), down - 1);
        return new Box(x, y,
            Math.Clamp(Round((double)right * Across / width), x + 1, Across),
            Math.Clamp(Round((double)bottom * down / height), y + 1, down), box.Kind);
    }

    private static int Area(Box c) => (c.Right - c.Left) * (c.Bottom - c.Top);

    /// <summary>Joins text in one column or one row, no more than so many cells apart.</summary>
    private static List<Box> Merge(List<Box> cells, int gap)
    {
        var output = new List<Box>();
        foreach (var next in cells.OrderBy(c => c.Top).ThenBy(c => c.Left))
        {
            var joined = next;
            while (joined.Kind < Picture)
            {
                var other = output.FindIndex(o => o.Kind < Picture && Near(o, joined, gap));
                if (other < 0) break;
                var o = output[other];
                output.RemoveAt(other);
                joined = new Box(Math.Min(o.Left, joined.Left), Math.Min(o.Top, joined.Top), Math.Max(o.Right, joined.Right), Math.Max(o.Bottom, joined.Bottom), 11);
            }
            output.Add(joined);
        }
        return output;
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
