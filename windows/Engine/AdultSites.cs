using System.Text.RegularExpressions;
using System.Security.Cryptography;
using System.Text;

namespace StayAccountable.Engine;

// The twin of AdultSites.kt.

/// <summary>
/// Websites known to be pornographic, from spec/wordlists/adult-sites.bin: the first five bytes of each site's
/// SHA-256, sorted. Many open on an age notice or a tame front page, so nothing on the screen gives them away.
/// </summary>
public class AdultSites(byte[] hashes)
{
    /** What such a site is recorded as, in place of a word, and the context that says so. */
    public const string Word = "adult website";
    public const string Context = "site";
    public const int Severity = 9;
    private const int Width = 5;
    private static readonly HashSet<string> Endings = new() { "xxx", "porn", "sex", "adult" };

    /** Whether the host, or a site it is part of, is one of them. */
    public bool Contains(string host)
    {
        host = host.ToLowerInvariant();
        if (host.StartsWith("www.")) host = host[4..];
        var parts = host.Split('.');
        if (parts.Length < 2) return false;
        return Endings.Contains(parts[^1]) || Enumerable.Range(0, parts.Length - 1).Any(i => Listed(string.Join('.', parts[i..])));
    }

    private bool Listed(string site)
    {
        var wanted = SHA256.HashData(Encoding.UTF8.GetBytes(site)).AsSpan(0, Width);
        var (low, high) = (0, hashes.Length / Width - 1);
        while (low <= high)
        {
            var middle = (low + high) / 2;
            var order = hashes.AsSpan(middle * Width, Width).SequenceCompareTo(wanted);
            if (order == 0) return true;
            if (order < 0) low = middle + 1; else high = middle - 1;
        }
        return false;
    }

    private const RegexOptions Loose = RegexOptions.IgnoreCase | RegexOptions.CultureInvariant;
    private static readonly Regex Age = new(@"\b(over 18|18 or older|at least 18|18 years (of age|old)|of legal age|are you 18|i am 18|i'm 18|18 ?\+)", Loose);
    private static readonly Regex Adult = new(@"\b(adults? only|adult (content|material|website|site|oriented|entertainment|videos?)|sexually explicit|explicit (content|material)|pornograph\w*)", Loose);
    private static readonly Regex Choice = new(@"\b(enter|leave|exit|i agree|i am|yes|no)\b", Loose);

    /// <summary>
    /// Whether a screen is the age notice of an adult website: an age, words for adult content and a button
    /// to go in or leave, all three. A site that is not on the list is caught by this. As the phone's.
    /// </summary>
    public static bool Notice(IReadOnlyList<string> texts)
    {
        var all = string.Join(" ", texts);
        return Age.IsMatch(all) && Adult.IsMatch(all)
            && texts.Any(text => text.Trim().Split(' ', '\n').Length <= 6 && Choice.IsMatch(text));
    }
}
