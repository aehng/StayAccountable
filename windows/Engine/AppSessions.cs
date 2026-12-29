namespace StayAccountable.Engine;

public record AppSession(string App, long From, long To);

/// <summary>Turns "this program is in front" sightings into stretches of use, as the phone's AppSessions does.</summary>
public class AppSessions(long shortest = 5_000, long longest = 10 * 60_000)
{
    private string? app;
    private long from;

    /// <summary>Returns a stretch that has just ended, or a piece of a long one.</summary>
    public AppSession? Seen(string name, long at)
    {
        if (name == app && at - from < longest) return null;
        var ended = Stop(at);
        (app, from) = (name, at);
        return ended;
    }

    /// <summary>The computer went quiet, or monitoring is ending.</summary>
    public AppSession? Stop(long at)
    {
        if (app is not { } current) return null;
        app = null;
        return at - from < shortest ? null : new AppSession(current, from, at);
    }
}
