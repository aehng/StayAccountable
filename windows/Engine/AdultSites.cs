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
}
