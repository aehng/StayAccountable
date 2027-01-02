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
    public void ALaterScreenWithSomethingNewKeepsItsOwnSketch()
    {
        var entry = With(("lingerie", 6, null), ("bikini", 2, null));
        entry.Sketch = "~first";
        entry.Screen(7, "~later", ["bikini"]);
        entry.Screen(8, "~nothing", []);
        var screen = Assert.Single(entry.Screens!);
        Assert.Equal((7L, "~later", "bikini"), (screen.At, screen.Sketch, screen.Words.Single()));
        Assert.Null(With(("lingerie", 6, null)).Screens);
    }

    [Theory]
    [InlineData("fetish", null, false, 8)]
    [InlineData("vibrator", null, false, 7)]
    [InlineData("lingerie", null, false, 7)]
    [InlineData("fetish", null, true, 6)]
    public void AMediumWordAndASuspiciousPictureTogetherAreHigh(string word, string? context, bool quiet, int expected)
    {
        var entry = With((word, 6, context));
        entry.Picture(5, 0.5, quiet);
        Assert.Equal(expected, entry.Severity);
    }

    [Theory]
    [InlineData("dildo", "unclear", 9)]
    [InlineData("dildo", "harmless", 4)]
    [InlineData("porn", "unclear", 7)]
    public void ASexToyStaysHighWhenItsContextIsUnclear(string word, string label, int expected) =>
        Assert.Equal(expected, Severity.InContext(9, label, word));

    [Fact]
    public void ItemsJudgedHarmlessAddNothingOnTopOfAnother() =>
        Assert.Equal(6, With(("lingerie", 6, null), ("sex", 5, "harmless"), ("breast", 3, "harmless")).Severity);

    [Fact]
    public void AShopPageWithAPictureAddsHalfAndAQuarter()
    {
        var entry = With(("bikini", 2, null), ("lingerie", 6, null));
        entry.Picture(5, 0.5);
        // Nothing on it is High, so it cannot add up to High.
        Assert.Equal(7, entry.Severity);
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
        Assert.Equal(4, Severity.InContext(9, "harmless"));
        Assert.Equal(7, Severity.InContext(10, "unclear"));
        Assert.Equal(9, Severity.InContext(9, null));
        Assert.Equal(9, Severity.InContext(9, "unclear", chosen: true));
        Assert.Equal(5, Severity.InContext(9, "harmless", chosen: true));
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

public class HealthPageTests
{
    [Fact]
    public void AKissInACartoonIsNotRaisedButElsewhereItIs()
    {
        Assert.Equal(2, Severity.InContext(2, "likely", "kiss", "cartoon swans flirt and kiss"));
        Assert.Equal(8, Severity.InContext(2, "likely", "kiss", "hot girls kiss and grind"));
        Assert.Equal(8, Severity.InContext(2, "likely", "bikini", "cartoon bikini"));
    }

    private const string Anatomy = "Anatomy of the penis and testicles - symptoms and treatment";
    private const string Explicit = "she sucked on her nipples while he stroked his penis";

    private static ScreenEntry Screen(string text, params (string Word, int Listed)[] words)
    {
        var entry = new ScreenEntry();
        var health = Severity.IsHealthPage(text);
        foreach (var (word, listed) in words)
            entry.Add(word, Severity.InContext(listed, "likely"), 1, context: "likely", listed: listed, health: health);
        return entry;
    }

    [Fact]
    public void AnAnatomyPageIsMediumAndExplicitTextWithTheSameWordsIsHigh()
    {
        Assert.Equal(7, Screen(Anatomy, ("penis", 7), ("testicles", 6)).Severity);
        Assert.All(Screen(Anatomy, ("penis", 7)).Items, i => Assert.True(i.Health && i.Severity == 7));
        Assert.Equal(10, Screen(Explicit, ("nipples", 6), ("penis", 7)).Severity);
    }

    [Fact]
    public void ACrudeWordOrAPictureKeepsItHigh()
    {
        Assert.Equal(10, Screen(Anatomy, ("penis", 7), ("porn", 10)).Severity);
        var pictured = Screen(Anatomy, ("penis", 7));
        pictured.Picture(8, 0.9);
        Assert.Equal(10, pictured.Severity);
        Assert.All(pictured.Items, i => Assert.False(i.Health));
    }

    [Fact]
    public void APictureUnderThePartnersLevelIsKeptButAddsNothing()
    {
        var entry = new ScreenEntry();
        entry.Add("cat", 9, 1);
        entry.Picture(5, 0.25, quiet: true);
        Assert.Equal(9, entry.Severity);
        entry.Picture(9, 0.95);
        Assert.Equal(10, entry.Severity);
        Assert.DoesNotContain(entry.Items, i => i.Quiet);
    }
}
