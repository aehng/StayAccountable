using StayAccountable.Engine;
using System.IO;
using System.Net.Http;
using System.Text.Json.Nodes;
using StayAccountable.Client;
using Xunit;

/// <summary>These need the local Firebase emulators (see docs/development.md) and are skipped without them.</summary>
public sealed class EmulatorFact : FactAttribute
{
    public EmulatorFact()
    {
        try { using var c = new System.Net.Sockets.TcpClient("127.0.0.1", 8080); }
        catch { Skip = "Firebase emulators are not running."; }
    }
}

public class ClientTests
{
    private static readonly FirebaseConfig Config = FirebaseConfig.Emulator("stayaccountable-4830c");
    private static string TempFile() => Path.Combine(Path.GetTempPath(), Guid.NewGuid() + ".json");

    private static async Task<Cloud> SignedIn()
    {
        var cloud = new Cloud(Config);
        await cloud.SignUp($"win-{Guid.NewGuid():N}@example.test", "emulator-only-pass");
        return cloud;
    }

    private static ScreenEntry Found(params (string Word, int Severity)[] words)
    {
        var entry = new ScreenEntry();
        foreach (var (word, severity) in words) entry.Add(word, severity, 1);
        return entry;
    }

    [Fact]
    public void ScreensOfOneSiteCloseTogetherShareAVisit()
    {
        var file = TempFile();
        var visits = new Visits(file);
        var first = visits.Id("chrome", "example.com", 0);
        Assert.Equal(first, new Visits(file).Id("chrome", "example.com", 4 * 60_000));
        Assert.NotEqual(first, visits.Id("chrome", "other.example", 4 * 60_000));
        Assert.NotEqual(first, visits.Id("chrome", "example.com", 10 * 60_000));
        Assert.DoesNotContain("other.example", File.ReadAllText(file));
    }

    [EmulatorFact]
    public async Task AHealthPageIsRecordedAsHeldAtMedium()
    {
        var cloud = await SignedIn();
        var entry = new ScreenEntry();
        entry.Add("penis", 8, 1, context: "likely", listed: 8, health: true);
        var record = Event.Detection("d1", "chrome", entry);
        await cloud.Write(record);
        var fields = (await cloud.Get($"users/{cloud.Uid}/events/{record.Id}"))!["fields"]!;
        Assert.Equal("7", (string?)fields["severity"]!["integerValue"]);
        Assert.Equal("8", (string?)fields["listed"]!["integerValue"]);
        Assert.True((bool?)fields["health"]!["booleanValue"]);
    }

    [EmulatorFact]
    public async Task ContextAndPicturesAreRecordedAsThePhoneRecordsThem()
    {
        var cloud = await SignedIn();
        var entry = new ScreenEntry { Sketch = "~KAAAAA" };
        entry.Add("cat", 8, 2, "KKTC", "a cat sat here", "typed in a text box", "likely", 9.5, listed: 3);
        entry.Add("dog", 4, 1, listed: 4);
        entry.Picture(5, 0.5);
        entry.Screen(2_000, "~KBBBBB", ["dog"]);
        var words = Event.Detection("d1", "chrome", entry, 1_000, "visit-1");
        await cloud.Write(words);
        var alone = new ScreenEntry();
        alone.Picture(9, 0.95);
        var picture = Event.Detection("d1", "chrome", alone);
        await cloud.Write(picture);

        var fields = (await cloud.Get($"users/{cloud.Uid}/events/{words.Id}"))!["fields"]!;
        Assert.Equal("cat", (string?)fields["word"]!["stringValue"]);
        Assert.Equal("visit-1", (string?)fields["visit"]!["stringValue"]);
        Assert.Equal("1000", (string?)fields["at"]!["integerValue"]);
        Assert.Equal("10", (string?)fields["severity"]!["integerValue"]);
        Assert.Equal("a cat sat here", (string?)fields["snippet"]!["stringValue"]);
        Assert.Equal("likely", (string?)fields["context"]!["stringValue"]);
        Assert.Equal("KKTC", (string?)fields["spot"]!["stringValue"]);
        Assert.True((bool?)fields["picture"]!["booleanValue"]);
        Assert.Equal(3, fields["items"]!["arrayValue"]!["values"]!.AsArray().Count);
        var screen = fields["screens"]!["arrayValue"]!["values"]![0]!["mapValue"]!["fields"]!;
        Assert.Equal("~KBBBBB", (string?)screen["sketch"]!["stringValue"]);
        Assert.Equal("dog", (string?)screen["words"]!["arrayValue"]!["values"]![0]!["stringValue"]);

        fields = (await cloud.Get($"users/{cloud.Uid}/events/{picture.Id}"))!["fields"]!;
        Assert.Equal("picture", (string?)fields["word"]!["stringValue"]);
        Assert.Equal("picture", (string?)fields["context"]!["stringValue"]);
        Assert.Equal(0.95, (double?)fields["score"]!["doubleValue"]);
        Assert.Null(fields["items"]);
        Assert.Null(fields["picture"]);
        Assert.Null(await cloud.PictureLevel());
    }

    [EmulatorFact]
    public async Task HeartbeatsEventsAndInvitesAreAcceptedByTheSecurityRules()
    {
        var cloud = await SignedIn();
        await cloud.Heartbeat("d1", "Test PC", "ok");
        await cloud.Heartbeat("d1", "Test PC", "paused");
        await cloud.Write(Event.Detection("d1", "notepad", Found(("cat", 8))));
        var code = await cloud.CreateInvite();

        Assert.Equal(8, code.Length);
        var device = await cloud.Get($"users/{cloud.Uid}/devices/d1");
        Assert.Equal("paused", (string?)device!["fields"]!["state"]!["stringValue"]);
    }

    [EmulatorFact]
    public async Task QueuedEventsSurviveBeingOfflineAndAreSentOnce()
    {
        var cloud = await SignedIn();
        var file = TempFile();
        var offline = new Outbox(file);
        offline.Add(Event.StatusChange("d1", "monitoring"));
        offline.Add(Event.Detection("d1", "notepad", Found(("cat", 8))));
        var unreachable = new Cloud(Config with { FirestoreUrl = "http://127.0.0.1:1/v1" }, cloud.Session);
        await offline.Flush(unreachable);
        Assert.Equal(2, offline.Count);

        var restarted = new Outbox(file);
        var copy = File.ReadAllText(file);
        await restarted.Flush(cloud);
        Assert.Equal(0, restarted.Count);

        // As if the app died after sending but before saving: nothing is duplicated or stuck.
        File.WriteAllText(file, copy);
        var again = new Outbox(file);
        await again.Flush(cloud);
        Assert.Equal(0, again.Count);
        var events = await cloud.Get($"users/{cloud.Uid}/events");
        Assert.Equal(2, events!["documents"]!.AsArray().Count);
    }

    // The Auth emulator takes an unsigned JSON identity in place of a real Google token.
    private static string GoogleToken(string email, bool verified = true) =>
        $$"""{"sub":"g-{{email}}","email":"{{email}}","email_verified":{{(verified ? "true" : "false")}},"name":"Sam Google"}""";

    [EmulatorFact]
    public async Task GoogleSignInMakesAnAccountThatCanWrite()
    {
        var cloud = new Cloud(Config);
        var email = $"g-{Guid.NewGuid():N}@example.test";
        await cloud.SignInWithGoogle(GoogleToken(email));

        Assert.Equal(email, cloud.Session!.Email);
        await cloud.Heartbeat("d1", "Test PC", "ok");
        var profile = await cloud.Get($"users/{cloud.Uid}");
        Assert.Equal("Sam Google", (string?)profile!["fields"]!["name"]!["stringValue"]);
        Assert.False(await cloud.PasswordWasDropped());
    }

    [EmulatorFact]
    public async Task GoogleTakesOverAnEmailAccountAndThePasswordCanBeKept()
    {
        var email = $"m-{Guid.NewGuid():N}@example.test";
        var before = new Cloud(Config);
        await before.SignUp(email, "emulator-only-pass");

        var google = new Cloud(Config);
        try { await google.SignInWithGoogle(GoogleToken(email)); }
        catch (PasswordNeeded) { await google.LinkGoogle(email, "emulator-only-pass", GoogleToken(email)); }
        Assert.Equal(before.Uid, google.Uid);

        if (await google.PasswordWasDropped()) await google.KeepPassword("emulator-only-pass");
        Assert.False(await google.PasswordWasDropped());
        var again = new Cloud(Config);
        await again.SignIn(email, "emulator-only-pass");
        Assert.Equal(before.Uid, again.Uid);
    }

    [EmulatorFact]
    public async Task PartnerWordWeightsAreRead()
    {
        var cloud = await SignedIn();
        using var http = new System.Net.Http.HttpClient();
        http.DefaultRequestHeaders.Authorization = new("Bearer", "owner");
        var url = $"{Config.FirestoreUrl}/projects/{Config.ProjectId}/databases/(default)/documents/users/{cloud.Uid}/words/casino";
        (await http.PatchAsync(url, new System.Net.Http.StringContent("""{"fields":{"severity":{"integerValue":"5"}}}"""))).EnsureSuccessStatusCode();

        Assert.Equal(new Dictionary<string, int> { ["casino"] = 5 }, await cloud.Words());
    }

    [Fact]
    public async Task TheBrowserHandsTheGoogleTokenBackOnce()
    {
        using var loopback = new Loopback("https://example.test");
        var query = System.Web.HttpUtility.ParseQueryString(loopback.Page.Query);
        var waiting = loopback.Token(CancellationToken.None);
        using var http = new System.Net.Http.HttpClient();
        var back = $"http://localhost:{query["port"]}/";
        System.Net.Http.FormUrlEncodedContent Form(string state) => new(new Dictionary<string, string> { ["state"] = state, ["token"] = "abc" });

        var refused = await http.PostAsync(back, Form("guess"));
        Assert.False(refused.IsSuccessStatusCode);
        Assert.False(waiting.IsCompleted);
        (await http.PostAsync(back, Form(query["state"]!))).EnsureSuccessStatusCode();
        Assert.Equal("abc", await waiting.WaitAsync(TimeSpan.FromSeconds(10)));
    }

    [Fact]
    public void ScreenReaderSeesTheTextOfAWindow()
    {
        string? text = null;
        bool typed = false, labelTyped = true;
        var thread = new Thread(() =>
        {
            using var form = new Form { Text = "Reader test", Width = 400, Height = 300 };
            form.Controls.Add(new TextBox { Multiline = true, Dock = DockStyle.Fill, Text = "typed words about a zebra" });
            form.Controls.Add(new Label { Dock = DockStyle.Top, Text = "a label about a giraffe" });
            form.Shown += async (_, _) =>
            {
                var handle = form.Handle;
                // UI Automation must be called from another thread than the window's.
                var look = await Task.Run(() => ScreenReader.Look(handle));
                text = look.Text;
                typed = look.Pieces.Any(p => p.Editable && p.Text.Contains("zebra"));
                labelTyped = look.Pieces.Any(p => p.Editable && p.Text.Contains("giraffe"));
                form.Close();
            };
            Application.Run(form);
        });
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
        Assert.True(thread.Join(TimeSpan.FromSeconds(30)));
        Assert.Contains("zebra", text);
        Assert.Contains("giraffe", text);
        Assert.True(typed);
        Assert.False(labelTyped);
    }

    [Theory]
    [InlineData(600, 400)]
    [InlineData(360, 640)]
    public void AWindowIsSketchedWithItsWordsPlaced(int width, int height)
    {
        Shown? shown = null;
        string? giraffe = null, zebra = null, elephant = null;
        var thread = new Thread(() =>
        {
            using var form = new Form { Width = width, Height = height };
            form.Controls.Add(new Label { Left = 20, Top = 30, Width = 250, Text = "a label about a giraffe" });
            form.Controls.Add(new TextBox { Left = 20, Top = height / 2, Width = 250, Text = "typed words about a zebra" });
            form.Controls.Add(new Button { Left = 20, Top = height - 100, Text = "Go" });
            form.Shown += async (_, _) =>
            {
                var handle = form.Handle;
                // Places are asked for while the window is still there, as the monitor does.
                await Task.Run(() =>
                {
                    shown = ScreenReader.Look(handle);
                    (giraffe, zebra, elephant) = (shown.Spot("giraffe"), shown.Spot("zebra"), shown.Spot("elephant"));
                });
                form.Close();
            };
            Application.Run(form);
        });
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
        Assert.True(thread.Join(TimeSpan.FromSeconds(30)));
        var sketch = shown!.Sketch!;
        Assert.StartsWith("~", sketch);
        Assert.InRange(sketch.Length, 2 + 5 * 3, 2 + 5 * StayAccountable.Engine.Sketch.Max);
        // The first character is height over width: taller than wide reads higher than 16.
        Assert.Equal(height > width, "ABCDEFGHIJKLMNOPQRSTUVWXYZ".IndexOf(sketch[1]) is >= 16 or -1);
        Assert.NotNull(giraffe);
        Assert.NotNull(zebra);
        Assert.Null(elephant);
    }

    [Fact]
    public async Task TimeInAProgramIsRecordedOnceWherePartnersLookForIt()
    {
        var cloud = await SignedIn();
        var file = TempFile();
        var outbox = new Outbox(file);
        outbox.Add(Event.Usage("d1", new StayAccountable.Engine.AppSession("notepad", 1_000, 61_000)));
        var copy = File.ReadAllText(file);
        await outbox.Flush(cloud);
        File.WriteAllText(file, copy);
        var again = new Outbox(file);
        await again.Flush(cloud);
        Assert.Equal(0, again.Count);
        var usage = (await cloud.Get($"users/{cloud.Uid}/usage"))!["documents"]!.AsArray();
        Assert.Equal("1000", (string?)Assert.Single(usage)!["fields"]!["from"]!["integerValue"]);
    }

    [Fact]
    public void ConfigReadsTheAndroidFirebaseFile()
    {
        var json = """{"project_info":{"project_id":"p1"},"client":[{"api_key":[{"current_key":"k1"}]}]}""";
        var config = FirebaseConfig.FromGoogleServices(json);
        Assert.Equal("k1", config.ApiKey);
        Assert.Contains("/projects/p1/", config.FirestoreUrl + "/projects/" + config.ProjectId + "/");
    }

    [Fact]
    public void WhatIsTypedInAPasswordBoxIsNotRead()
    {
        var text = "";
        var thread = new Thread(() =>
        {
            using var form = new System.Windows.Forms.Form();
            form.Controls.Add(new System.Windows.Forms.TextBox { Text = "plain words" });
            form.Controls.Add(new System.Windows.Forms.TextBox { Top = 40, UseSystemPasswordChar = true, Text = "hiddenword" });
            form.Shown += async (_, _) =>
            {
                var handle = form.Handle;
                text = await Task.Run(() => ScreenReader.Read(handle));
                form.Close();
            };
            System.Windows.Forms.Application.Run(form);
        });
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
        Assert.True(thread.Join(TimeSpan.FromSeconds(30)));
        Assert.Contains("plain words", text);
        Assert.DoesNotContain("hiddenword", text);
    }

    [Theory]
    [InlineData("https://stayaccountable-4830c.web.app/", true)]
    [InlineData("https://stayaccountable-4830c.firebaseapp.com/__/auth/handler", true)]
    [InlineData("https://stayaccountable-4830c.web.app.example.com/", false)]
    [InlineData("https://example.com/?from=https://stayaccountable-4830c.web.app/", false)]
    [InlineData("plain words", false)]
    public void OurOwnWebsiteIsRecognised(string address, bool ours) => Assert.Equal(ours, ScreenReader.OurSite(address));
}
