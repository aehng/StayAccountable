using StayAccountable.Engine;
using Xunit;

/// <summary>The same cases as the phone's tests for what is worth recording.</summary>
public class RecordRulesTests
{
    private static ScreenEntry With(params (string Word, int Severity)[] words)
    {
        var entry = new ScreenEntry();
        foreach (var (word, severity) in words) entry.Add(word, severity, 1, context: "unclear");
        return entry;
    }

    [Fact]
    public void MildWordsAloneAreNotWorthRecording()
    {
        Assert.False(With(("romance", 2)).WorthRecording);
        Assert.False(With(("romance", 2), ("kiss", 2), ("flirt", 2)).WorthRecording);
        Assert.False(With(("lingerie", 3)).WorthRecording);
        Assert.False(new ScreenEntry().WorthRecording);
        Assert.True(With(("nude", 5)).WorthRecording);
        Assert.True(With(("lingerie", 3), ("nude", 3)).WorthRecording);
    }

    [Fact]
    public void AWordOnlyInAnAddressPathOrCodeIsNotReadable()
    {
        var matcher = new Matcher([new Word("bj", 8), new Word("porn", 10), new Word("sex toy", 8)]);
        const string address = "shop.example/item?id=Xq_bj_kLm2abc9&ref=abcdefgh12345";
        Assert.Empty(Excerpt.Readable(matcher, matcher.Count(address).Keys, [address]));
        const string site = "go to https://porn.example/x";
        Assert.Single(Excerpt.Readable(matcher, matcher.Count(site).Keys, [site]));
        Assert.Single(Excerpt.Readable(matcher, matcher.Count("sex\ntoy").Keys, ["sex", "toy"]));
    }

    [Fact]
    public void AFaintPictureNeedsTheScreensWords()
    {
        Assert.Null(ImageCheck.Severity(0.49f, Sensitivity.High, supported: false));
        Assert.Equal(5, ImageCheck.Severity(0.49f, Sensitivity.High, supported: true));
        Assert.Equal(9, ImageCheck.Severity(0.9f, Sensitivity.Low, supported: false));
        Assert.False(ImageCheck.Supports(["romance", "kiss"]));
        Assert.True(ImageCheck.Supports(["romance", "bikini"]));
    }
}

public class PictureContextTests
{
    [Fact]
    public void KeepsTheHighestRankedLineAndCleansIt()
    {
        Assert.Equal("our summer range is here", PictureContext.Line(["Home", "our summer range is here", "your basket is empty now"],
            line => line.StartsWith("our") ? -3f : -9f));
        Assert.Equal("write to [email] today", PictureContext.Line(["write to jo@mail.com today"], _ => 0f));
        Assert.Null(PictureContext.Line(["Home", "My cart"], _ => 0f));
        Assert.Equal("this line has the most words", PictureContext.Line(["a short line", "this line has the most words"], _ => null));
    }
}

public class UncountedPictureTests
{
    [Fact]
    public void NeverReplacesOneThatCounts()
    {
        var entry = new ScreenEntry();
        entry.Picture(5, 0.3, supported: true, nearby: "a line");
        entry.Picture(5, 0.8, quiet: true, supported: false);
        var item = Assert.Single(entry.Items);
        Assert.Equal(0.3, item.Score);
        Assert.True(item.Supported);
        Assert.Equal("a line", item.Nearby);
    }
}
