using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Security.Cryptography;
using StayAccountable.Engine;
using System.Text.Json.Nodes;

namespace StayAccountable.Client;

public record FirebaseConfig(string ProjectId, string ApiKey, string AuthUrl, string TokenUrl, string FirestoreUrl, string WebUrl)
{
    public static FirebaseConfig Production(string projectId, string apiKey) => new(projectId, apiKey,
        "https://identitytoolkit.googleapis.com/v1", "https://securetoken.googleapis.com/v1", "https://firestore.googleapis.com/v1",
        $"https://{projectId}.web.app");

    public static FirebaseConfig Emulator(string projectId) => new(projectId, "emulator",
        "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1", "http://127.0.0.1:9099/securetoken.googleapis.com/v1", "http://127.0.0.1:8080/v1",
        "http://localhost:5000");

    public static FirebaseConfig FromGoogleServices(string json)
    {
        var root = JsonNode.Parse(json)!;
        return Production((string)root["project_info"]!["project_id"]!, (string)root["client"]![0]!["api_key"]![0]!["current_key"]!);
    }
}

public record Session(string Uid, string Email, string RefreshToken);

/// <summary>One record under users/{uid}/events. The id is chosen here so a resend cannot duplicate it.</summary>
public record Event(string Id, string Kind, string DeviceId, long At, string? Status, string? Word, int Severity, string? App, List<Item>? Items = null, string? Sketch = null, string? Spot = null, long? From = null, string? Visit = null, List<Shot>? Screens = null, string? Site = null)
{
    private static string NewId() => Guid.NewGuid().ToString("N");
    private static long Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    /// <summary>A stretch of time in one program; At is when it ended.</summary>
    public static Event Usage(string device, AppSession use) =>
        new(NewId(), "usage", device, use.To, null, null, 0, use.App, From: use.From);
    public string Collection => Kind == "usage" ? "usage" : "events";
    public static Event StatusChange(string device, string status) => new(NewId(), "status", device, Now(), status, null, 0, null);
    public static Event Detection(string device, string app, ScreenEntry entry, long? at = null, string? visit = null, string? site = null) =>
        new(NewId(), "detection", device, at ?? Now(), null, entry.Lead, entry.Severity, app, entry.Items, entry.Sketch, Visit: visit, Screens: entry.Screens, Site: site);
}

/// <summary>Google matched an email account that Firebase will not join by itself: its password proves whose it is.</summary>
public class PasswordNeeded(string email) : Exception("That email already has a password.")
{
    public string Email { get; } = email;
}

public class CloudException(HttpStatusCode code, string message) : Exception(message)
{
    public HttpStatusCode Code { get; } = code;
}

/// <summary>Firebase Auth and Firestore over REST (Google ships no client SDK for desktop .NET).</summary>
public class Cloud(FirebaseConfig config, Session? session = null)
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(20) };
    private const string CodeAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private string? idToken;
    private DateTime expires;

    public Session? Session { get; private set; } = session;
    public string Uid => Session!.Uid;

    public Task SignIn(string email, string password) => Authenticate("signInWithPassword", email, password);
    public Task SignUp(string email, string password) => Authenticate("signUp", email, password);
    public void SignOut() { Session = null; idToken = null; }

    private async Task Authenticate(string method, string email, string password)
    {
        var reply = await Send(HttpMethod.Post, $"{config.AuthUrl}/accounts:{method}?key={config.ApiKey}",
            new JsonObject { ["email"] = email, ["password"] = password, ["returnSecureToken"] = true }, authorize: false);
        await Enter(reply, hasPassword: true);
    }

    private async Task Enter(JsonNode reply, bool hasPassword)
    {
        Session = new Session((string)reply["localId"]!, (string)reply["email"]!, (string)reply["refreshToken"]!);
        Remember((string)reply["idToken"]!, (string)reply["expiresIn"]!);
        var name = (string?)reply["displayName"];
        var fields = new Dictionary<string, JsonObject> { ["email"] = Text(Session.Email), ["name"] = Text(string.IsNullOrEmpty(name) ? Session.Email : name) };
        // Remembered so that signing in with Google, which can drop the password, can offer to keep it.
        if (hasPassword) fields["hasPassword"] = Bool(true);
        await Commit(Update($"users/{Uid}", fields, mask: true));
    }

    private async Task<JsonNode> Google(string googleToken, string? linkTo = null)
    {
        var body = new JsonObject
        {
            ["postBody"] = $"id_token={Uri.EscapeDataString(googleToken)}&providerId=google.com",
            ["requestUri"] = "http://localhost",
            ["returnSecureToken"] = true,
        };
        if (linkTo != null) body["idToken"] = linkTo;
        return await Send(HttpMethod.Post, $"{config.AuthUrl}/accounts:signInWithIdp?key={config.ApiKey}", body, authorize: false);
    }

    public async Task SignInWithGoogle(string googleToken)
    {
        var reply = await Google(googleToken);
        if ((bool?)reply["needConfirmation"] == true) throw new PasswordNeeded((string)reply["email"]!);
        await Enter(reply, hasPassword: false);
    }

    /** Joins Google to an email account, after its password. */
    public async Task LinkGoogle(string email, string password, string googleToken)
    {
        await SignIn(email, password);
        await Enter(await Google(googleToken, await Token()), hasPassword: false);
    }

    /** True if this account signed in with a password before and no longer can. */
    public async Task<bool> PasswordWasDropped()
    {
        var account = await Send(HttpMethod.Post, $"{config.AuthUrl}/accounts:lookup?key={config.ApiKey}",
            new JsonObject { ["idToken"] = await Token() }, authorize: false);
        var providers = account["users"]![0]!["providerUserInfo"]?.AsArray();
        if (providers?.Any(p => (string?)p!["providerId"] == "password") == true) return false;
        var profile = await Get($"users/{Uid}");
        return (bool?)profile?["fields"]?["hasPassword"]?["booleanValue"] == true;
    }

    public async Task KeepPassword(string password)
    {
        var reply = await Send(HttpMethod.Post, $"{config.AuthUrl}/accounts:update?key={config.ApiKey}",
            new JsonObject { ["idToken"] = await Token(), ["password"] = password, ["returnSecureToken"] = true }, authorize: false);
        // Changing how the account signs in replaces its tokens.
        if (reply["refreshToken"] != null)
        {
            Session = Session! with { RefreshToken = (string)reply["refreshToken"]! };
            Remember((string)reply["idToken"]!, (string)reply["expiresIn"]!);
        }
    }

    public Task ForgetPassword() => Commit(Update($"users/{Uid}", new() { ["hasPassword"] = Bool(false) }, mask: true));

    /** A partner's word weights. 0 turns a word off. */
    public async Task<Dictionary<string, int>> Words()
    {
        var weights = new Dictionary<string, int>();
        var page = "";
        do
        {
            var reply = await Get($"users/{Uid}/words?pageSize=300{page}");
            foreach (var document in reply?["documents"]?.AsArray() ?? [])
                weights[Uri.UnescapeDataString(((string)document!["name"]!).Split('/')[^1])] =
                    int.Parse((string?)document["fields"]?["severity"]?["integerValue"] ?? "0");
            var next = (string?)reply?["nextPageToken"];
            page = next == null ? "" : $"&pageToken={Uri.EscapeDataString(next)}";
        } while (page.Length > 0);
        return weights;
    }

    /** How sensitively a partner wants pictures checked, or null if unset. */
    public async Task<string?> PictureLevel() =>
        (string?)(await Get($"users/{Uid}/settings/pictures"))?["fields"]?["level"]?["stringValue"];

    private void Remember(string token, string lifetime)
    {
        idToken = token;
        expires = DateTime.UtcNow.AddSeconds(int.Parse(lifetime) - 60);
    }

    private async Task<string> Token()
    {
        if (idToken != null && DateTime.UtcNow < expires) return idToken;
        var response = await Http.PostAsync($"{config.TokenUrl}/token?key={config.ApiKey}", new FormUrlEncodedContent(
            new Dictionary<string, string> { ["grant_type"] = "refresh_token", ["refresh_token"] = Session!.RefreshToken }));
        var reply = await Read(response);
        Remember((string)reply["id_token"]!, (string)reply["expires_in"]!);
        return idToken!;
    }

    private async Task<JsonNode> Send(HttpMethod method, string url, JsonNode? body, bool authorize = true)
    {
        using var request = new HttpRequestMessage(method, url);
        if (body != null) request.Content = JsonContent.Create(body);
        if (authorize) request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", await Token());
        return await Read(await Http.SendAsync(request));
    }

    private static async Task<JsonNode> Read(HttpResponseMessage response)
    {
        var text = await response.Content.ReadAsStringAsync();
        if (response.IsSuccessStatusCode) return JsonNode.Parse(text)!;
        string? message = null;
        try { message = (string?)JsonNode.Parse(text)?["error"]?["message"]; } catch (System.Text.Json.JsonException) { }
        throw new CloudException(response.StatusCode, message ?? response.ReasonPhrase ?? "request failed");
    }

    private string Root => $"projects/{config.ProjectId}/databases/(default)/documents";

    private static JsonObject Text(string value) => new() { ["stringValue"] = value };
    private static JsonObject Number(long value) => new() { ["integerValue"] = value.ToString() };
    private static JsonObject List(IEnumerable<JsonObject> values) =>
        new() { ["arrayValue"] = new JsonObject { ["values"] = new JsonArray(values.ToArray<JsonNode>()) } };
    private static JsonObject Real(double value) => new() { ["doubleValue"] = value };
    private static JsonObject Map(Dictionary<string, JsonObject> values)
    {
        var fields = new JsonObject();
        foreach (var (key, value) in values) fields[key] = value;
        return new JsonObject { ["mapValue"] = new JsonObject { ["fields"] = fields } };
    }

    /// <summary>What is known about one item beyond its word and level.</summary>
    private static void Detail(Dictionary<string, JsonObject> into, Item item)
    {
        if (item.Snippet != null) into["snippet"] = Text(item.Snippet);
        if (item.Where != null) into["where"] = Text(item.Where);
        if (item.Context != null) into["context"] = Text(item.Context);
        if (item.Score is { } score) into["score"] = Real(score);
        if (item.Spot != null) into["spot"] = Text(item.Spot);
        if (item.Quiet) into["quiet"] = Bool(true);
        if (item.Supported is { } supported) into["supported"] = Bool(supported);
        if (item.Nearby != null) into["nearby"] = Text(item.Nearby);
        // Set only when it held the score down, so a reader can say so.
        if (item.Health) into["health"] = Bool(true);
    }

    private static JsonObject Bool(bool value) => new() { ["booleanValue"] = value };

    /// <summary>A document write. <paramref name="serverTime"/> names a field the server stamps, which the rules require.</summary>
    private JsonObject Update(string path, Dictionary<string, JsonObject> fields, string? serverTime = null, bool mask = false, bool mustBeNew = false)
    {
        var values = new JsonObject();
        foreach (var (key, value) in fields) values[key] = value;
        var write = new JsonObject { ["update"] = new JsonObject { ["name"] = $"{Root}/{path}", ["fields"] = values } };
        if (mask) write["updateMask"] = new JsonObject { ["fieldPaths"] = new JsonArray(fields.Keys.Select(k => (JsonNode)k).ToArray()) };
        if (serverTime != null)
            write["updateTransforms"] = new JsonArray(new JsonObject { ["fieldPath"] = serverTime, ["setToServerValue"] = "REQUEST_TIME" });
        if (mustBeNew) write["currentDocument"] = new JsonObject { ["exists"] = false };
        return write;
    }

    private Task Commit(JsonObject write) =>
        Send(HttpMethod.Post, $"{config.FirestoreUrl}/{Root}:commit", new JsonObject { ["writes"] = new JsonArray(write) });

    public Task Heartbeat(string deviceId, string deviceName, string state) => Commit(Update($"users/{Uid}/devices/{deviceId}",
        new() { ["name"] = Text(deviceName), ["platform"] = Text("windows"), ["state"] = Text(state), ["silent"] = Bool(false) },
        serverTime: "lastSeen"));

    public Task Write(Event e)
    {
        if (e.From is { } from)
        {
            var use = new Dictionary<string, JsonObject> { ["app"] = Text(e.App ?? ""), ["from"] = Number(from), ["to"] = Number(e.At), ["deviceId"] = Text(e.DeviceId) };
            return Commit(Update($"users/{Uid}/usage/{e.Id}", use, serverTime: "createdAt", mustBeNew: true));
        }
        var fields = new Dictionary<string, JsonObject> { ["kind"] = Text(e.Kind), ["deviceId"] = Text(e.DeviceId), ["at"] = Number(e.At) };
        if (e.Status != null) fields["status"] = Text(e.Status);
        if (e.Word != null)
        {
            fields["word"] = Text(e.Word);
            fields["severity"] = Number(e.Severity);
            fields["app"] = Text(e.App ?? "");
            if (e.Sketch != null) fields["sketch"] = Text(e.Sketch);
            if (e.Spot != null) fields["spot"] = Text(e.Spot);
            if (e.Screens != null) fields["screens"] = List(e.Screens.Select(s => Map(new()
                { ["at"] = Number(s.At), ["sketch"] = Text(s.Sketch), ["words"] = List(s.Words.Select(Text)) })));
            if (e.Visit != null) fields["visit"] = Text(e.Visit);
            if (e.Site != null) fields["site"] = Text(e.Site);
            // Led by the strongest word, so a reader that knows nothing of lists still shows it.
            var items = e.Items ?? [];
            if (items.FirstOrDefault(i => i.Word == e.Word) is { } lead)
            {
                Detail(fields, lead);
                var picture = lead.Word == ScreenEntry.PictureWord;
                if (items.Count > 1 || (!picture && lead.Count > 1)) fields["items"] = List(items.Select(i =>
                {
                    var item = new Dictionary<string, JsonObject> { ["word"] = Text(i.Word), ["severity"] = Number(i.Severity), ["count"] = Number(i.Count) };
                    Detail(item, i);
                    if (i.Listed is { } level && level != i.Severity) item["listed"] = Number(level);
                    return Map(item);
                }));
                if (!picture && items.Any(i => i.Word == ScreenEntry.PictureWord && !i.Quiet)) fields["picture"] = Bool(true);
                if (items.Count == 1 && lead.Listed is { } listed && listed != lead.Severity) fields["listed"] = Number(listed);
            }
        }
        return Commit(Update($"users/{Uid}/events/{e.Id}", fields, serverTime: "createdAt", mustBeNew: true));
    }

    public async Task<JsonNode?> Get(string path)
    {
        try { return await Send(HttpMethod.Get, $"{config.FirestoreUrl}/{Root}/{path}", null); }
        catch (CloudException e) when (e.Code == HttpStatusCode.NotFound) { return null; }
    }

    public async Task<string> CreateInvite()
    {
        var code = new string(Enumerable.Range(0, 8).Select(_ => CodeAlphabet[RandomNumberGenerator.GetInt32(CodeAlphabet.Length)]).ToArray());
        await Commit(Update($"invites/{code}", new() { ["ownerUid"] = Text(Uid), ["ownerEmail"] = Text(Session!.Email) }, serverTime: "createdAt"));
        return code;
    }
}
