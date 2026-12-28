using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text.Json.Nodes;

namespace StayAccountable.Client;

public record FirebaseConfig(string ProjectId, string ApiKey, string AuthUrl, string TokenUrl, string FirestoreUrl)
{
    public static FirebaseConfig Production(string projectId, string apiKey) => new(projectId, apiKey,
        "https://identitytoolkit.googleapis.com/v1", "https://securetoken.googleapis.com/v1", "https://firestore.googleapis.com/v1");

    public static FirebaseConfig Emulator(string projectId) => new(projectId, "emulator",
        "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1", "http://127.0.0.1:9099/securetoken.googleapis.com/v1", "http://127.0.0.1:8080/v1");

    public static FirebaseConfig FromGoogleServices(string json)
    {
        var root = JsonNode.Parse(json)!;
        return Production((string)root["project_info"]!["project_id"]!, (string)root["client"]![0]!["api_key"]![0]!["current_key"]!);
    }
}

public record Session(string Uid, string Email, string RefreshToken);

/// <summary>One record under users/{uid}/events. The id is chosen here so a resend cannot duplicate it.</summary>
public record Event(string Id, string Kind, string DeviceId, long At, string? Status, string? Word, int Severity, string? App)
{
    private static string NewId() => Guid.NewGuid().ToString("N");
    private static long Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    public static Event StatusChange(string device, string status) => new(NewId(), "status", device, Now(), status, null, 0, null);
    public static Event Detection(string device, string word, int severity, string app) => new(NewId(), "detection", device, Now(), null, word, severity, app);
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
        Session = new Session((string)reply["localId"]!, (string)reply["email"]!, (string)reply["refreshToken"]!);
        Remember((string)reply["idToken"]!, (string)reply["expiresIn"]!);
        await Commit(Update($"users/{Uid}", new() { ["email"] = Text(Session.Email), ["name"] = Text(Session.Email) }, mask: true));
    }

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
        var fields = new Dictionary<string, JsonObject> { ["kind"] = Text(e.Kind), ["deviceId"] = Text(e.DeviceId), ["at"] = Number(e.At) };
        if (e.Status != null) fields["status"] = Text(e.Status);
        if (e.Word != null)
        {
            fields["word"] = Text(e.Word);
            fields["severity"] = Number(e.Severity);
            fields["app"] = Text(e.App ?? "");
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
