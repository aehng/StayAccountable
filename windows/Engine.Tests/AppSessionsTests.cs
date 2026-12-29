using StayAccountable.Engine;
using Xunit;

/// <summary>The same cases as the phone's AppSessionsTest.</summary>
public class AppSessionsTests
{
    private const long Minute = 60_000;
    private readonly AppSessions sessions = new();

    [Fact]
    public void ASessionEndsWhenAnotherProgramComesToTheFront()
    {
        Assert.Null(sessions.Seen("chrome", 0));
        Assert.Null(sessions.Seen("chrome", Minute));
        Assert.Equal(new AppSession("chrome", 0, 2 * Minute), sessions.Seen("mail", 2 * Minute));
        Assert.Equal(new AppSession("mail", 2 * Minute, 3 * Minute), sessions.Stop(3 * Minute));
        Assert.Null(sessions.Stop(4 * Minute));
    }

    [Fact]
    public void AFlickerIsNotASessionAndALongOneIsWrittenInPieces()
    {
        sessions.Seen("dialog", 0);
        Assert.Null(sessions.Seen("video", 3_000));
        Assert.Equal(new AppSession("video", 3_000, 3_000 + 10 * Minute), sessions.Seen("video", 3_000 + 10 * Minute));
    }
}
