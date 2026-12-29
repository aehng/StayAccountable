using System.Text;
using System.Windows.Automation;

namespace StayAccountable.Client;

/// <summary>The visible text of a window, read through UI Automation. Call off the window's own UI thread.</summary>
public static class ScreenReader
{
    private const int MaxElements = 4000;
    private const int MaxDocumentChars = 20_000;

    private static readonly string[] OwnHosts = ["stayaccountable-4830c.web.app", "stayaccountable-4830c.firebaseapp.com"];

    /// <summary>Our own website shows a partner's flagged words, which must not be logged against whoever is reading them.</summary>
    public static bool OurSite(string address) =>
        Uri.TryCreate(address, UriKind.Absolute, out var url) && url.Scheme == Uri.UriSchemeHttps && OwnHosts.Contains(url.Host);

    public static string Read(IntPtr window)
    {
        var cache = new CacheRequest { TreeScope = TreeScope.Element };
        cache.Add(AutomationElement.NameProperty);
        cache.Add(AutomationElement.IsOffscreenProperty);
        cache.Add(AutomationElement.IsPasswordProperty);
        cache.Add(AutomationElement.ControlTypeProperty);
        cache.Add(ValuePattern.Pattern);
        cache.Add(ValuePattern.ValueProperty);
        cache.Add(TextPattern.Pattern);

        var text = new StringBuilder();
        using (cache.Activate())
        {
            var walker = TreeWalker.ControlViewWalker;
            var queue = new Queue<AutomationElement>();
            queue.Enqueue(AutomationElement.FromHandle(window).GetUpdatedCache(cache));
            for (var seen = 0; queue.Count > 0 && seen < MaxElements; seen++)
            {
                var element = queue.Dequeue();
                try
                {
                    if (element.Cached.IsOffscreen) continue;
                    if (element.Cached.IsPassword) continue;
                    // A browser's page says where it came from. Ours is passed over, wherever it is shown.
                    if (element.Cached.ControlType == ControlType.Document && element.TryGetCachedPattern(ValuePattern.Pattern, out var page)
                        && OurSite(((ValuePattern)page).Cached.Value)) continue;
                    text.AppendLine(element.Cached.Name);
                    if (element.TryGetCachedPattern(TextPattern.Pattern, out var t))
                    {
                        // Only the part on screen, not a whole long document.
                        foreach (var range in ((TextPattern)t).GetVisibleRanges()) text.AppendLine(range.GetText(MaxDocumentChars));
                        continue;
                    }
                    if (element.TryGetCachedPattern(ValuePattern.Pattern, out var v)) text.AppendLine(((ValuePattern)v).Cached.Value);
                    for (var child = walker.GetFirstChild(element, cache); child != null; child = walker.GetNextSibling(child, cache))
                        queue.Enqueue(child);
                }
                catch (Exception e) when (e is ElementNotAvailableException or InvalidOperationException or System.Runtime.InteropServices.COMException)
                {
                    // The window changed while we were reading it.
                }
            }
        }
        return text.ToString();
    }
}
