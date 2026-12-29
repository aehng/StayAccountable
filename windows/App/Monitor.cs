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
    private readonly AppSessions sessions = new();
    // With no key or mouse for this long, time in the program in front stops counting.
    private static readonly TimeSpan Away = TimeSpan.FromMinutes(10);
    private static readonly TimeSpan EntryOpen = TimeSpan.FromSeconds(30);
    // What has been found in the program in front, waiting a short while for the rest of it.
    private (string App, ScreenEntry Entry, DateTime Since)? open;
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
                if (open is { } due && DateTime.UtcNow - due.Since >= EntryOpen) Record();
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
        if (window == IntPtr.Zero) { StopUsing(); return; }
        GetWindowThreadProcessId(window, out var process);
        if (process == Environment.ProcessId) return;
        var app = AppName(process);
        // The lock screen and a computer nobody is at are not time spent in a program.
        if (app == "LockApp" || Idle() > Away) StopUsing();
        else Use(sessions.Seen(app, Now()));
        var shown = ScreenReader.Look(window);
        var found = matcher.Count(shown.Text);
        // Every word is noted, so that the same ones do not start another entry for a minute.
        var fresh = found.Keys.Count(w => repeats.Allow(w.Text, app)) > 0;
        if (open is { } previous && previous.App != app) Record();
        // Words are placed on the sketch only when it is first drawn; later the window may have scrolled.
        var first = open == null && fresh;
        if (first) open = (app, new ScreenEntry { Sketch = shown.Sketch }, DateTime.UtcNow);
        if (open is not { } current || current.App != app) return;
        foreach (var (word, times) in found)
        {
            if (current.Entry.Has(word.Text)) current.Entry.Seen(word.Text, times);
            else current.Entry.Add(word.Text, word.Severity, times, first ? shown.Spot(word.Text) : null);
        }
    }

    private static long Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

    private void Use(AppSession? ended)
    {
        if (ended != null) outbox.Add(Event.Usage(store.DeviceId, ended));
    }

    private void StopUsing() => Use(sessions.Stop(Now()));

    private static TimeSpan Idle()
    {
        var last = new LastInput { Size = (uint)Marshal.SizeOf<LastInput>() };
        return GetLastInputInfo(ref last) ? TimeSpan.FromMilliseconds(unchecked((uint)Environment.TickCount - last.Time)) : TimeSpan.Zero;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct LastInput
    {
        public uint Size;
        public uint Time;
    }

    [DllImport("user32.dll")] private static extern bool GetLastInputInfo(ref LastInput input);

    /// <summary>Writes the open entry, if there is one.</summary>
    private void Record()
    {
        if (open is not { } done) return;
        open = null;
        var items = done.Entry.Items;
        outbox.Add(Event.Detection(store.DeviceId, done.Entry.Lead, done.Entry.Severity, done.App,
            items.Count > 1 || items[0].Count > 1 ? items : null, done.Entry.Sketch, items[0].Spot));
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
        // Anything still open is written first: stopping or signing out must not lose it.
        Record();
        if (status != "monitoring") StopUsing();
        outbox.Add(Event.StatusChange(store.DeviceId, status));
        // The device document first: alerts use its name.
        await CheckIn(status == "monitoring" ? "ok" : status);
        await outbox.Flush(cloud);
    }

    /// <summary>Sleep and shutdown are expected quiet, so the server is told not to raise an alarm.</summary>
    public Task GoingToSleep()
    {
        StopUsing();
        return CheckIn("shut_down");
    }

    public Task WokeUp() => CheckIn(State);

    public bool EverythingSent => outbox.Count == 0;

    [DllImport("user32.dll")] private static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr window, out uint process);
}
