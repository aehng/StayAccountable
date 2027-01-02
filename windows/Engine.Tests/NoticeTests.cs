using StayAccountable.Engine;
using Xunit;

namespace StayAccountable.Engine.Tests;

public class NoticeTests
{
    [Fact]
    public void AnAgeNoticeNeedsAnAgeAdultWordsAndAChoice()
    {
        Assert.True(AdultSites.Notice(["This website contains adult content.", "You must be 18 or older.", "Enter"]));
        Assert.False(AdultSites.Notice(["New law: sites with pornography must check that visitors are over 18, ministers said on Tuesday."]));
        Assert.False(AdultSites.Notice(["You must be 18 or older to open an account.", "Enter your name"]));
    }

    [Fact]
    public void EncyclopediaWordsStopAtMedium()
    {
        Assert.Equal(7, Severity.OnSite(10, "en.wikipedia.org"));
        Assert.Equal(10, Severity.OnSite(10, "notwikipedia.org"));
        Assert.Equal(10, Severity.OnSite(10, "en.wikipedia.org", chosen: true));
    }
}
