using System.Text;
using System.Windows.Automation;
using System.Windows.Automation.Text;
using StayAccountable.Engine;

namespace StayAccountable.Client;

/// <summary>One stretch of a window's text and the kinds of thing it sat in.</summary>
public record Piece(string Text, string[] Path, bool Editable);

/// <summary>What a window showed: its text, and where things sat in it, measured from its own corner.</summary>
public class Shown(string text, int width, int height, List<Box> blocks, Func<string, Box?> find, List<Piece> pieces, bool isPrivate = false, string? site = null)
{
    public string Text => text;
    public IReadOnlyList<Piece> Pieces => pieces;

    /// <summary>A bank, a password site or our own website: nothing is read and no picture is taken.</summary>
    public bool Private => isPrivate;

    /// <summary>The website a browser's page came from, for telling visits apart. It is never sent.</summary>
    public string? Site => site;
    public string? Sketch => Engine.Sketch.Encode(blocks, width, height);

    /// <summary>Where a word sat, if it can be told.</summary>
    public string? Spot(string word) => find(word) is { } box ? Engine.Sketch.Spot(box, width, height) : null;
}

/// <summary>The visible text of a window, read through UI Automation. Call off the window's own UI thread.</summary>
public static class ScreenReader
{
    private const int MaxElements = 4000;
    private const int MaxDocumentChars = 20_000;

    private static readonly string[] OwnHosts = ["stayaccountable-4830c.web.app", "stayaccountable-4830c.firebaseapp.com"];

    /// <summary>Our own website shows a partner's flagged words, which must not be logged against whoever is reading them.</summary>
    public static bool OurSite(string address) =>
        Uri.TryCreate(address, UriKind.Absolute, out var url) && url.Scheme == Uri.UriSchemeHttps && OwnHosts.Contains(url.Host);

    /// <summary>The line on screen that holds the word, for text that cannot be searched.</summary>
    private static TextPatternRange? LineWith(TextPatternRange visible, Matcher matcher)
    {
        var line = visible.Clone();
        line.MoveEndpointByRange(TextPatternRangeEndpoint.End, visible, TextPatternRangeEndpoint.Start);
        line.ExpandToEnclosingUnit(TextUnit.Line);
        for (var i = 0; i < 200; i++)
        {
            if (matcher.Count(line.GetText(1000)).Count > 0) return line;
            if (line.Move(TextUnit.Line, 1) == 0) break;
        }
        return null;
    }

    [System.Runtime.InteropServices.DllImport("user32.dll")] private static extern uint GetDpiForWindow(IntPtr window);

    public static string Read(IntPtr window) => Look(window).Text;

    /// <summary>Where the pictures on a window are, measured from its top left. A browser's page is read as text,
    /// so they are asked for separately.</summary>
    public static List<Box> Pictures(IntPtr window)
    {
        try
        {
            var root = AutomationElement.FromHandle(window);
            var frame = root.Current.BoundingRectangle;
            var images = new AndCondition(new PropertyCondition(AutomationElement.ControlTypeProperty, ControlType.Image),
                new PropertyCondition(AutomationElement.IsOffscreenProperty, false));
            var request = new CacheRequest();
            request.Add(AutomationElement.BoundingRectangleProperty);
            using (request.Activate())
                return root.FindAll(TreeScope.Descendants, images).Cast<AutomationElement>()
                    .Select(image => image.Cached.BoundingRectangle).Where(r => !r.IsEmpty && !frame.IsEmpty)
                    .Select(r => new Box((int)(r.Left - frame.Left), (int)(r.Top - frame.Top), (int)(r.Right - frame.Left), (int)(r.Bottom - frame.Top)))
                    .ToList();
        }
        catch (Exception e) when (e is ElementNotAvailableException or InvalidOperationException or System.Runtime.InteropServices.COMException)
        {
            return [];
        }
    }

    public static Shown Look(IntPtr window)
    {
        var cache = new CacheRequest { TreeScope = TreeScope.Element };
        cache.Add(AutomationElement.NameProperty);
        cache.Add(AutomationElement.IsOffscreenProperty);
        cache.Add(AutomationElement.IsPasswordProperty);
        cache.Add(AutomationElement.ControlTypeProperty);
        cache.Add(ValuePattern.Pattern);
        cache.Add(ValuePattern.ValueProperty);
        cache.Add(TextPattern.Pattern);
        cache.Add(AutomationElement.BoundingRectangleProperty);

        var text = new StringBuilder();
        var blocks = new List<Box>();
        var named = new List<(string Text, Box Box)>();
        var documents = new List<TextPatternRange>();
        var pieces = new List<Piece>();
        string? site = null;
        var frame = System.Windows.Rect.Empty;
        Box Place(System.Windows.Rect r) =>
            new((int)(r.Left - frame.Left), (int)(r.Top - frame.Top), (int)(r.Right - frame.Left), (int)(r.Bottom - frame.Top));
        // A line of ordinary text, at this window's scaling.
        var line = (int)(20 * Math.Max(96, GetDpiForWindow(window)) / 96);
        void Draw(AutomationElement element, System.Windows.Rect bounds, bool leaf, int chars)
        {
            if (frame.IsEmpty || bounds.IsEmpty) return;
            var box = Place(bounds);
            var type = element.Cached.ControlType.ProgrammaticName.Split('.')[^1];
            if (Engine.Sketch.What(type, leaf, chars, box, (int)frame.Width, (int)frame.Height, line) is { } kind)
                blocks.Add(box with { Kind = kind });
        }
        using (cache.Activate())
        {
            var walker = TreeWalker.ControlViewWalker;
            var queue = new Queue<(AutomationElement Element, string[] Path, bool Editable)>();
            queue.Enqueue((AutomationElement.FromHandle(window).GetUpdatedCache(cache), [], false));
            for (var seen = 0; queue.Count > 0 && seen < MaxElements; seen++)
            {
                var (element, above, typedAbove) = queue.Dequeue();
                try
                {
                    if (element.Cached.IsOffscreen) continue;
                    if (element.Cached.IsPassword) continue;
                    var bounds = element.Cached.BoundingRectangle;
                    if (seen == 0) frame = bounds;
                    // A browser's page says where it came from. Ours and a bank's are left alone altogether.
                    if (element.Cached.ControlType == ControlType.Document && element.TryGetCachedPattern(ValuePattern.Pattern, out var page)
                        && ((ValuePattern)page).Cached.Value is var address && (OurSite(address) || Skips.Site(address)))
                        return new Shown("", 0, 0, [], _ => null, [], isPrivate: true);
                    // The first page found is the outermost one: frames inside it are other people's.
                    if (site == null && element.Cached.ControlType == ControlType.Document && element.TryGetCachedPattern(ValuePattern.Pattern, out var shownPage)
                        && Uri.TryCreate(((ValuePattern)shownPage).Cached.Value, UriKind.Absolute, out var url) && url.Scheme is "http" or "https")
                        site = url.Host;
                    var type = element.Cached.ControlType.ProgrammaticName.Split('.')[^1];
                    string[] path = [.. above, type];
                    var editable = typedAbove || type == "Edit";
                    void Keep(string said)
                    {
                        if (string.IsNullOrWhiteSpace(said)) return;
                        text.AppendLine(said);
                        pieces.Add(new Piece(said, path, editable));
                    }
                    Keep(element.Cached.Name);
                    if (element.TryGetCachedPattern(TextPattern.Pattern, out var t))
                    {
                        // Only the part on screen, not a whole long document.
                        foreach (var range in ((TextPattern)t).GetVisibleRanges())
                        {
                            Keep(range.GetText(MaxDocumentChars));
                            documents.Add(range);
                            // One rectangle for each line on screen.
                            if (!frame.IsEmpty) blocks.AddRange(range.GetBoundingRectangles().Select(r => Place(r) with { Kind = 2 }));
                        }
                        // A box to type in is drawn around its words.
                        if (element.Cached.ControlType == ControlType.Edit) Draw(element, bounds, true, 0);
                        continue;
                    }
                    var value = element.TryGetCachedPattern(ValuePattern.Pattern, out var v) ? ((ValuePattern)v).Cached.Value : null;
                    if (value != null && value != element.Cached.Name) Keep(value);
                    var children = 0;
                    for (var child = walker.GetFirstChild(element, cache); child != null; child = walker.GetNextSibling(child, cache), children++)
                        queue.Enqueue((child, path, editable));
                    if (seen > 0) Draw(element, bounds, children == 0, element.Cached.Name.Length);
                    if (seen > 0 && children == 0 && !frame.IsEmpty && !bounds.IsEmpty)
                    {
                        // A box's own words are its value, not its name.
                        named.Add(($"{element.Cached.Name}\n{value}", Place(bounds)));
                    }
                }
                catch (Exception e) when (e is ElementNotAvailableException or InvalidOperationException or System.Runtime.InteropServices.COMException)
                {
                    // The window changed while we were reading it.
                }
            }
        }
        Box? Find(string word)
        {
            var matcher = new Matcher([new Word(word, 1)]);
            foreach (var (name, box) in named)
                if (matcher.Count(name).Count > 0) return box;
            foreach (var document in documents)
            {
                try
                {
                    var hit = (document.FindText(word, false, true) ?? LineWith(document, matcher))?.GetBoundingRectangles();
                    if (hit is { Length: > 0 } && !frame.IsEmpty) return Place(hit[0]);
                }
                catch (Exception e) when (e is ElementNotAvailableException or InvalidOperationException or System.Runtime.InteropServices.COMException) { }
            }
            return null;
        }
        return new Shown(text.ToString(), frame.IsEmpty ? 0 : (int)frame.Width, frame.IsEmpty ? 0 : (int)frame.Height, blocks, Find, pieces, site: site);
    }
}
