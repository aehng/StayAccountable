using StayAccountable.Engine;
using Xunit;

/// <summary>The same cases as the phone's ScreenEntryTest.</summary>
public class ScreenEntryDetailTests
{
    private static ScreenEntry With(params (string Word, int Severity, string? Context)[] words)
    {
        var entry = new ScreenEntry();
        foreach (var (word, severity, context) in words) entry.Add(word, severity, 1, context: context);
        return entry;
    }

    [Fact]
    public void ItemsJudgedHarmlessAddNothingOnTopOfAnother() =>
        Assert.Equal(6, With(("lingerie", 6, null), ("sex", 5, "harmless"), ("breast", 3, "harmless")).Severity);

    [Fact]
    public void AShopPageWithAPictureAddsHalfAndAQuarter()
    {
        var entry = With(("bikini", 2, null), ("lingerie", 6, null));
        entry.Picture(5, 0.5);
        Assert.Equal(9, entry.Severity);
        Assert.True(entry.HasPicture);
        Assert.Equal("lingerie", entry.Lead);
    }

    [Fact]
    public void SeveralChecksOfOnePictureAreOneItemAtTheSurest()
    {
        var entry = new ScreenEntry();
        entry.Picture(5, 0.5);
        entry.Picture(9, 0.95);
        entry.Picture(5, 0.4);
        var item = entry.Items.Single();
        Assert.Equal((ScreenEntry.PictureWord, 9, 3, "picture", 0.95), (item.Word, item.Severity, item.Count, item.Context, item.Score));
        Assert.Equal(ScreenEntry.PictureWord, entry.Lead);
    }

    [Fact]
    public void AnItemKeepsItsDetail()
    {
        var entry = new ScreenEntry();
        entry.Add("sex", 8, 2, "KKTC", "about sex here", "Text", "likely", 9.5, listed: 7);
        entry.Seen("sex", 3);
        var item = entry.Items.Single();
        Assert.Equal(new Item("sex", 8, 3, "KKTC", "about sex here", "Text", "likely", 9.5, 7), item);
    }

    [Fact]
    public void ContextMovesALevelAsOnThePhone()
    {
        Assert.Equal(8, Severity.InContext(2, "likely"));
        Assert.Equal(10, Severity.InContext(10, "likely"));
        Assert.Equal(5, Severity.InContext(9, "harmless"));
        Assert.Equal(3, Severity.InContext(7, "harmless"));
        Assert.Equal(4, Severity.InContext(4, "harmless"));
        Assert.Equal(7, Severity.InContext(7, "unclear"));
        Assert.Equal(7, Severity.InContext(7, null));
    }
}

public class VisitTests
{
    [Fact]
    public void ScreensLessThanFiveMinutesApartAreOneVisit()
    {
        var made = 0;
        Visit Next(Visit? previous, long at) => Visit.Next(previous, at, () => $"v{++made}");
        var first = Next(null, 1_000_000);
        Assert.Equal("v1", Next(first, 1_000_000 + Visit.GapMs - 1).Id);
        Assert.Equal("v2", Next(first, 1_000_000 + Visit.GapMs).Id);
        Assert.Equal("v3", Next(first, 999_999).Id);
    }
}
