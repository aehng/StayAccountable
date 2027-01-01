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
    public string VisitsFile => Path.Combine(folder, "visits.json");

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

/// <summary>Reads and pictures the window in front, records what it finds and checks in with the backend.</summary>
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
    private (string App, string? Site, ScreenEntry Entry, DateTime Since, long At, string Visit)? open;
    private readonly Visits visits = new(store.VisitsFile);
    // A health or anatomy page has been seen in the open entry.
    private bool sawHealth;
    private DateTime lastCheckIn;
    private Matcher matcher = new(words);
    private static readonly TimeSpan LookEvery = TimeSpan.FromSeconds(10);
    private readonly Judge judge = new(AppContext.BaseDirectory);
    private readonly AdultSites adultSites = new(File.ReadAllBytes(Path.Combine(AppContext.BaseDirectory, "adult-sites.bin")));
    private readonly ImageJudge imageJudge = new(AppContext.BaseDirectory);
    private readonly RepeatFilter pictureRepeats = new(windowMs: 5 * 60_000);
    private Sensitivity sensitivity = Sensitivity.High;
    private DateTime lastLook;
    private int lastPicture;


    /// <summary>Also check each picture on the screen by itself. Off unless asked for, while its cost is weighed.</summary>
    public bool EachPicture { get; set; } = Environment.GetEnvironmentVariable("STAYACCOUNTABLE_EACH_PICTURE") == "1";

    public string State => "ok";

    /// <summary>Why the checks that need a model cannot run on this computer, or null if they can.</summary>
    public static string? ModelProblem()
    {
        using var words = new Judge(AppContext.BaseDirectory);
        using var pictures = new ImageJudge(AppContext.BaseDirectory);
        return words.Problem() ?? pictures.Problem();
    }

    public async Task Run(CancellationToken stop)
    {
        await Report(State == "ok" ? "monitoring" : State);
        await FollowWeights();
        while (!stop.IsCancellationRequested)
        {
            try
            {
                Scan(GetForegroundWindow());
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

    /// <summary>One look at a window, normally the one in front.</summary>
    public void Scan(IntPtr window)
    {
        if (window == IntPtr.Zero) { StopUsing(); return; }
        GetWindowThreadProcessId(window, out var process);
        if (process == Environment.ProcessId) return;
        var app = AppName(process);
        // The lock screen and a computer nobody is at are not time spent in a program.
        if (app == "LockApp" || Idle() > Away) StopUsing();
        else Use(sessions.Seen(app, Now()));
        // The lock screen, password managers and the like are neither read nor pictured.
        if (app == "LockApp" || Skips.Program(app)) return;
        var shown = ScreenReader.Look(window);
        if (shown.Private) return;
        var first = Note(app, shown);
        if (first || DateTime.UtcNow - lastLook >= LookEvery) Look(window, app, shown);
    }

    /// <summary>Adds the words on one screen of <paramref name="app"/> to the open entry. True when it started one.</summary>
    public bool Note(string app, Shown shown)
    {
        var counted = matcher.Count(shown.Text);
        // A word only in a web address path or a random code is not on the page.
        var readable = Excerpt.Readable(matcher, counted.Keys, shown.Pieces.Select(piece => piece.Text).ToList());
        var found = counted.Where(f => readable.Contains(f.Key)).ToDictionary(f => f.Key, f => f.Value);
        // Every word is noted, so that the same ones do not start another entry for a minute.
        var adult = (shown.Site != null && adultSites.Contains(shown.Site))
            || AdultSites.Notice(shown.Pieces.Select(piece => piece.Text).ToList());
        var fresh = found.Keys.Select(w => w.Text).Concat(adult ? [AdultSites.Word] : []).Count(w => repeats.Allow(w, app, shown.Site)) > 0;
        if (open is { } previous && (previous.App != app || previous.Site != shown.Site)) Record();
        // Words are placed on the sketch only when it is first drawn; later the window may have scrolled.
        var first = open == null && fresh;
        if (first) Start(app, shown);
        if (open is { } current && current.App == app && current.Site == shown.Site)
        {
            // Scrolled down, an article loses its health words; on one website the entry remembers them.
            var healthScreen = Severity.IsHealthPage(shown.Text);
            sawHealth |= healthScreen;
            var health = healthScreen || (shown.Site != null && sawHealth);
            // A later screen with something new on it keeps its own sketch, with the words placed on it.
            var other = !first && shown.Sketch != null && shown.Sketch != current.Entry.Sketch
                && found.Keys.Any(w => !current.Entry.Has(w.Text));
            var added = new List<string>();
            if (adult && !current.Entry.Has(AdultSites.Word))
                current.Entry.Add(AdultSites.Word, AdultSites.Severity, 1, context: AdultSites.Context, listed: AdultSites.Severity);
            foreach (var (word, times) in found)
            {
                if (current.Entry.Has(word.Text)) current.Entry.Seen(word.Text, times);
                else
                {
                    Add(current.Entry, word, times, shown, first || other, health);
                    added.Add(word.Text);
                }
            }
            if (other) current.Entry.Screen(Now(), shown.Sketch!, added);
        }
        return first;
    }

    private ScreenEntry Start(string app, Shown shown)
    {
        Record();
        var (entry, at) = (new ScreenEntry { Sketch = shown.Sketch }, Now());
        sawHealth = false;
        open = (app, shown.Site, entry, DateTime.UtcNow, at, visits.Id(app, shown.Site, at));
        return entry;
    }

    /// <summary>A new word, with the words around it and what the model makes of them.</summary>
    private void Add(ScreenEntry entry, Word word, int times, Shown shown, bool place, bool health)
    {
        var spot = place ? shown.Spot(word.Text) : null;
        foreach (var piece in shown.Pieces)
        {
            if (Excerpt.Around(matcher, word.Text, piece.Text) is not { } excerpt) continue;
            var judged = judge.Of(excerpt);
            var level = Severity.OnSite(Severity.InContext(word.Severity, judged?.Label, word.Text, excerpt, word.Chosen), shown.Site, word.Chosen);
            entry.Add(word.Text, level, times, spot, excerpt,
                Trail.Of(piece.Path, piece.Editable), judged?.Label, judged?.Score, word.Severity, health);
            return;
        }
        entry.Add(word.Text, Severity.OnSite(word.Severity, shown.Site, word.Chosen), times, spot, listed: word.Severity, health: health);
    }

    /// <summary>Checks a picture of the window for explicit images. The picture is dropped as soon as it is scored.</summary>
    private void Look(IntPtr window, string app, Shown shown)
    {
        lastLook = DateTime.UtcNow;
        using var picture = Capture.Window(window);
        // Another window may have come in front while this one was being read.
        if (picture == null || GetForegroundWindow() != window) return;
        // With nobody at the computer, a screen that has not changed is not flagged again. A playing video has.
        var print = Capture.Print(picture);
        if (print == lastPicture && Idle() > Away) return;
        lastPicture = print;
        // Anything the most sensitive level would flag is saved, so that changing level can re-judge it.
        var pictures = EachPicture ? ScreenReader.Pictures(window) : null;
        if (imageJudge.Score(picture, pictures) is not { } seen || ImageCheck.Severity(seen, Sensitivity.High) == null) return;
        // A faint match counts only when the screen's own words back it up.
        var texts = shown.Pieces.Select(piece => piece.Text).ToList();
        var words = Excerpt.Readable(matcher, matcher.Count(shown.Text).Keys, texts).ToList();
        var score = ImageCheck.Clothes(words) ? ImageCheck.Faint(seen) : seen;
        if (ImageCheck.Severity(score, Sensitivity.High) is not { } severity) return;
        var supported = ImageCheck.Supports(words.Select(word => word.Text));
        var quiet = ImageCheck.Severity(score, sensitivity, supported) == null;
        var current = open is { } o && o.App == app && o.Site == shown.Site ? o.Entry : null;
        // Alone, a picture starts an entry only now and then. Kept apart by severity, so a faint match
        // does not hide a sure one that follows it.
        if (current == null)
        {
            if (!pictureRepeats.Allow($"picture{severity}{quiet}", app, shown.Site)) return;
            current = Start(app, shown);
        }
        // The first picture on a window other than the first keeps that window's sketch too.
        if (!current.HasPicture && current.Sketch != null && shown.Sketch != null && shown.Sketch != current.Sketch)
            current.Screen(Now(), shown.Sketch, [ScreenEntry.PictureWord]);
        current.Picture(severity, score, quiet, supported, PictureContext.Line(texts, line => judge.Of(line)?.Score));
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
    public void Record()
    {
        if (open is not { } done) return;
        open = null;
        if (!done.Entry.WorthRecording) return;
        outbox.Add(Event.Detection(store.DeviceId, done.App, done.Entry, done.At, done.Visit, done.Site));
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
        try
        {
            matcher = new Matcher(WordList.Apply(words, await cloud.Words()));
            sensitivity = ImageCheck.Level(await cloud.PictureLevel());
        }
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
