using System.IO;
using System.Net;
using System.Net.Http;
using System.Text.Json;

namespace StayAccountable.Client;

/// <summary>Events waiting to be sent, kept on disk so nothing is lost while offline.</summary>
public class Outbox
{
    private readonly string file;
    private readonly List<Event> pending;
    private readonly SemaphoreSlim flushing = new(1, 1);
    private readonly object gate = new();

    public Outbox(string file)
    {
        this.file = file;
        try { pending = JsonSerializer.Deserialize<List<Event>>(File.ReadAllText(file)) ?? new(); }
        catch (Exception e) when (e is IOException or JsonException) { pending = new(); }
    }

    public int Count { get { lock (gate) return pending.Count; } }

    public void Add(Event e) { lock (gate) { pending.Add(e); Save(); } }

    public void Clear() { lock (gate) { pending.Clear(); Save(); } }

    private void Save() => File.WriteAllText(file, JsonSerializer.Serialize(pending));

    /// <summary>Sends in order and stops at the first failure, to try again later.</summary>
    public async Task Flush(Cloud cloud)
    {
        if (!await flushing.WaitAsync(0)) return;
        try
        {
            while (true)
            {
                Event next;
                lock (gate) { if (pending.Count == 0) return; next = pending[0]; }
                try { await cloud.Write(next); }
                catch (CloudException e) when (e.Code is HttpStatusCode.Conflict or HttpStatusCode.Forbidden)
                {
                    // Refused because it is already there: it was sent before. Anything else is kept.
                    if (await cloud.Get($"users/{cloud.Uid}/{next.Collection}/{next.Id}") == null) return;
                }
                catch (Exception e) when (e is HttpRequestException or TaskCanceledException or CloudException) { return; }
                lock (gate) { pending.Remove(next); Save(); }
            }
        }
        finally { flushing.Release(); }
    }
}
