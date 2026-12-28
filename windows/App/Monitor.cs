using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using StayAccountable.Engine;

namespace StayAccountable.Client;

/// <summary>What is kept between runs. The sign-in token is encrypted for this Windows user.</summary>
public class Store(string folder)
{
    private record Saved(string DeviceId, string? Session);
    private readonly string file = Path.Combine(folder, "state.json");
    private Saved? saved;

    private Saved Data
    {
        get
        {
            if (saved != null) return saved;
            Directory.CreateDirectory(folder);
            try { saved = JsonSerializer.Deserialize<Saved>(File.ReadAllText(file)); }
            catch (Exception e) when (e is IOException or JsonException) { }
            return saved ?? Change(new Saved(Guid.NewGuid().ToString(), null));
        }
    }

    private Saved Change(Saved next)
    {
        saved = next;
        File.WriteAllText(file, JsonSerializer.Serialize(next));
        return next;
    }

    public string DeviceId => Data.DeviceId;
    public string OutboxFile => Path.Combine(folder, "outbox.json");

    public Session? Session
    {
        get
        {
            if (Data.Session == null) return null;
            try
            {
                var bytes = ProtectedData.Unprotect(Convert.FromBase64String(Data.Session), null, DataProtectionScope.CurrentUser);
                return JsonSerializer.Deserialize<Session>(bytes);
            }
            catch (Exception e) when (e is CryptographicException or JsonException or FormatException) { return null; }
        }
        set => Change(Data with
        {
            Session = value == null ? null : Convert.ToBase64String(ProtectedData.Protect(
                JsonSerializer.SerializeToUtf8Bytes(value), null, DataProtectionScope.CurrentUser)),
        });
    }
}

/// <summary>Reads the window in front, records listed words and checks in with the backend.</summary>
public class MonitorLoop(Cloud cloud, Store store, IReadOnlyList<Word> words)
{
    private static readonly TimeSpan ScanEvery = TimeSpan.FromSeconds(2);
    private static readonly TimeSpan CheckInEvery = TimeSpan.FromMinutes(5);
    private readonly Outbox outbox = new(store.OutboxFile);
    private readonly RepeatFilter repeats = new();
    private DateTime lastCheckIn;
    private Matcher matcher = new(words);


    public string State => "ok";

    public async Task Run(CancellationToken stop)
    {
        await Report(State == "ok" ? "monitoring" : State);
        await FollowWeights();
        while (!stop.IsCancellationRequested)
        {
            try
            {
                Scan();
                if (DateTime.UtcNow - lastCheckIn > CheckInEvery)
                {
                    await CheckIn(State);
                    await FollowWeights();
                }
                await outbox.Flush(cloud);
            }
            catch (Exception e) { Debug.WriteLine(e); } // one bad window must not end monitoring
            try { await Task.Delay(ScanEvery, stop); }
            catch (TaskCanceledException) { }
        }
    }

    private void Scan()
    {
        var window = GetForegroundWindow();
        if (window == IntPtr.Zero) return;
        GetWindowThreadProcessId(window, out var process);
        if (process == Environment.ProcessId) return;
        var app = AppName(process);
        foreach (var word in matcher.Match(ScreenReader.Read(window)))
        {
            if (!repeats.Allow(word.Text, app)) continue;
            outbox.Add(Event.Detection(store.DeviceId, word.Text, word.Severity, app));
        }
    }

    private static string AppName(uint process)
    {
        try { return Process.GetProcessById((int)process).ProcessName; }
        catch (ArgumentException) { return "unknown"; }
    }

    private async Task CheckIn(string state)
    {
        try
        {
            await cloud.Heartbeat(store.DeviceId, Environment.MachineName, state);
            lastCheckIn = DateTime.UtcNow;
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or CloudException) { Debug.WriteLine(e); }
    }

    private async Task FollowWeights()
    {
        try { matcher = new Matcher(WordList.Apply(words, await cloud.Words())); }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or CloudException) { Debug.WriteLine(e); }
    }

    /// <summary>Records a change of state and sends it straight away if possible.</summary>
    public async Task Report(string status)
    {
        outbox.Add(Event.StatusChange(store.DeviceId, status));
        // The device document first: alerts use its name.
        await CheckIn(status == "monitoring" ? "ok" : status);
        await outbox.Flush(cloud);
    }

    /// <summary>Sleep and shutdown are expected quiet, so the server is told not to raise an alarm.</summary>
    public Task GoingToSleep() => CheckIn("shut_down");

    public Task WokeUp() => CheckIn(State);

    public bool EverythingSent => outbox.Count == 0;

    [DllImport("user32.dll")] private static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr window, out uint process);
}
