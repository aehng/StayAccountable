using System.IO;
using System.Text.Json;
using StayAccountable.Engine;

namespace StayAccountable.Client;

/// <summary>
/// A random ID shared by screens of one visit, sent in place of the website's name. Which site it stands
/// for is kept only on this computer, and only while the visit lasts.
/// </summary>
public class Visits(string file)
{
    public string Id(string app, string? site, long at)
    {
        var saved = new Dictionary<string, Visit>();
        try { saved = JsonSerializer.Deserialize<Dictionary<string, Visit>>(File.ReadAllText(file)) ?? saved; }
        catch (Exception e) when (e is IOException or JsonException) { }
        var key = $"{app} {site}";
        var visit = Visit.Next(saved.GetValueOrDefault(key), at, () => Guid.NewGuid().ToString());
        // Ended visits are dropped, so no list of sites builds up.
        foreach (var (other, old) in saved.ToList())
            if (at - old.Last >= Visit.GapMs) saved.Remove(other);
        saved[key] = visit;
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(file))!);
        File.WriteAllText(file, JsonSerializer.Serialize(saved));
        return visit.Id;
    }
}
