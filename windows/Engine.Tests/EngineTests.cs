using StayAccountable.Engine;
using Xunit;

public class EngineTests
{
    private static string Spec(string name) => File.ReadAllText(Path.Combine(AppContext.BaseDirectory, name));
    private readonly Matcher matcher = new(WordList.Parse(Spec("cases-words.csv")));

    [Fact]
    public void EverySpecCaseMatchesExactlyTheExpectedWords()
    {
        var failures = new List<string>();
        foreach (var line in Spec("matching-cases.tsv").Split('\n', StringSplitOptions.RemoveEmptyEntries))
        {
            var parts = line.TrimEnd('\r').Split('\t');
            var want = parts[1] == "-" ? new HashSet<string>() : parts[1].Split('|').ToHashSet();
            var got = matcher.Match(parts[0]).Select(w => w.Text).ToHashSet();
            if (!want.SetEquals(got)) failures.Add($"'{parts[0]}': expected {parts[1]}, got {string.Join('|', got)}");
        }
        Assert.Empty(failures);
    }

    [Fact]
    public void MostSevereComesFirst() => Assert.Equal(new[] { "cat", "dog" }, matcher.Match("dog and cat").Select(w => w.Text));

    [Fact]
    public void RepeatsAreLimitedPerWordAndApp()
    {
        long now = 1_000_000;
        var filter = new RepeatFilter(60_000, () => now);
        Assert.True(filter.Allow("cat", "chrome"));
        now += 59_999;
        Assert.False(filter.Allow("cat", "chrome"));
        Assert.True(filter.Allow("cat", "notepad"));
        now += 1;
        Assert.True(filter.Allow("cat", "chrome"));
        now -= 3_600_000;
        Assert.True(filter.Allow("cat", "chrome"));
    }
}

public class WordWeightTests
{
    [Fact]
    public void PartnerWeightsChangeAddAndTurnOffWords()
    {
        var words = new List<Word> { new("kiss", 2), new("sex", 7) };
        var result = WordList.Apply(words, new Dictionary<string, int> { ["Kiss"] = 0, ["sex"] = 9, ["casino"] = 5, [" "] = 5 });
        Assert.Equal(new[] { new Word("sex", 9, true), new Word("casino", 5, true) }, result);
    }

    [Fact]
    public void AScreenScoresItsStrongestWordPlusHalfTheSecondAndAQuarterOfTheThird()
    {
        var entry = new ScreenEntry();
        entry.Add("bikini", 2, 1);
        entry.Add("lingerie", 6, 3);
        entry.Add("model", 5, 1);
        Assert.Equal(7, entry.Severity);
        Assert.Equal("lingerie", entry.Lead);
        Assert.Equal(new[] { "lingerie", "model", "bikini" }, entry.Items.Select(i => i.Word));
    }

    [Fact]
    public void RepeatsAddNothingAndTheScoreStopsAtTen()
    {
        var entry = new ScreenEntry();
        entry.Add("sex", 3, 40);
        entry.Seen("sex", 2);
        Assert.Equal(3, entry.Severity);
        Assert.Equal(40, entry.Items.Single().Count);
        entry.Add("a", 9, 1);
        entry.Add("b", 8, 1);
        Assert.Equal(10, entry.Severity);
    }

    [Fact]
    public void CountingFindsEveryTimeAWordIsThere()
    {
        var matcher = new Matcher(new[] { new Word("lingerie", 6), new Word("bikini", 2) });
        var found = matcher.Count("Lingerie, lingerie and l1ngerie. Bikini.").ToDictionary(p => p.Key.Text, p => p.Value);
        Assert.Equal(3, found["lingerie"]);
        Assert.Equal(1, found["bikini"]);
    }
}
