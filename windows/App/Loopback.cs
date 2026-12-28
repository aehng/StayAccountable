using System.IO;
using System.Net;
using System.Security.Cryptography;

namespace StayAccountable.Client;

/// <summary>
/// Google sign-in through the browser: our own web page signs in and posts Google's token back to this
/// computer. The random state ties the answer to the page this program opened.
/// </summary>
public sealed class Loopback : IDisposable
{
    private readonly HttpListener listener = new();
    private readonly string state = Convert.ToHexString(RandomNumberGenerator.GetBytes(16));

    public Uri Page { get; }

    public Loopback(string webUrl)
    {
        var probe = new System.Net.Sockets.TcpListener(IPAddress.Loopback, 0);
        probe.Start();
        var port = ((IPEndPoint)probe.LocalEndpoint).Port;
        probe.Stop();
        listener.Prefixes.Add($"http://localhost:{port}/");
        listener.Start();
        Page = new Uri($"{webUrl}/desktop.html?port={port}&state={state}");
    }

    /// <summary>Waits for the page to answer. Anything without the right state is refused.</summary>
    public async Task<string> Token(CancellationToken stop)
    {
        using var cancel = stop.Register(listener.Stop);
        try
        {
            while (true)
            {
                var context = await listener.GetContextAsync();
                using var reader = new StreamReader(context.Request.InputStream);
                var form = System.Web.HttpUtility.ParseQueryString(await reader.ReadToEndAsync(stop));
                var token = form["token"];
                var ok = context.Request.HttpMethod == "POST" && form["state"] == state && !string.IsNullOrEmpty(token);
                context.Response.StatusCode = ok ? 200 : 400;
                context.Response.ContentType = "text/html; charset=utf-8";
                var page = ok ? "<h1>Signed in</h1><p>You can close this tab and go back to StayAccountable.</p>" : "Not expected.";
                await context.Response.OutputStream.WriteAsync(System.Text.Encoding.UTF8.GetBytes(page), stop);
                context.Response.Close();
                if (ok) return token!;
            }
        }
        catch (Exception e) when (stop.IsCancellationRequested && e is HttpListenerException or ObjectDisposedException or InvalidOperationException)
        {
            throw new OperationCanceledException(stop);
        }
    }

    public void Dispose() => listener.Close();
}
