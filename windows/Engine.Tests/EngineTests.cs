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
