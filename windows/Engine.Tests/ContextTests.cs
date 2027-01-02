using StayAccountable.Engine;
using Xunit;

namespace StayAccountable.Engine.Tests;

/// <summary>The same cases as the Kotlin engine's tests.</summary>
public class ContextTests
{
    private static readonly string[] Vocab = ["[PAD]", "[UNK]", "[CLS]", "[SEP]", "play", "##ing", "##s", "cafe", "!", "-", "game", "中"];

    [Theory]
    [InlineData("playing games", new long[] { 2, 4, 5, 10, 6, 3 })]
    [InlineData("Café PLAY", new long[] { 2, 7, 4, 3 })]
    [InlineData("play-game!", new long[] { 2, 4, 9, 10, 8, 3 })]
    [InlineData("playxyz game", new long[] { 2, 1, 10, 3 })]
    [InlineData("play中game", new long[] { 2, 4, 11, 10, 3 })]
    [InlineData("play play play play play play play play", new long[] { 2, 4, 4, 4, 4, 4, 4, 3 })]
    [InlineData("play game\0", new long[] { 2, 4, 10, 3 })]
    [InlineData("play \U0001FAE6 game", new long[] { 2, 4, 1, 10, 3 })]
    public void Tokens(string text, long[] ids) => Assert.Equal(ids, new WordPiece(Vocab, 8).Encode(text));

    [Theory]
    [InlineData(0f, 0f, 3f, "likely")]
    [InlineData(1f, 1f, 1f, "unclear")]
    [InlineData(3f, 0f, 0f, "harmless")]
    [InlineData(0f, 3f, 0f, "unclear")]
    [InlineData(2f, -3f, 1.5f, "unclear")]
    public void Labels(float ordinary, float between, float explicitly, string label) =>
        Assert.Equal(label, new ContextJudge(_ => [ordinary, between, explicitly]).Judge("x").Label);

    [Theory]
    [InlineData("pornhub.com", true)]
    [InlineData("www.pornhub.com", true)]
    [InlineData("de.pornhub.com", true)]
    [InlineData("anything.xxx", true)]
    [InlineData("www.womanizer.com", true)]
    [InlineData("tenga.co", true)]
    [InlineData("google.com", false)]
    [InlineData("en.wikipedia.org", false)]
    [InlineData("plannedparenthood.org", false)]
    [InlineData("com", false)]
    [InlineData("", false)]
    public void KnownSites(string host, bool known) =>
        Assert.Equal(known, new AdultSites(File.ReadAllBytes(Path.Combine(AppContext.BaseDirectory, "adult-sites.bin"))).Contains(host));

    [Fact]
    public void Where()
    {
        Assert.Equal("page › button", Trail.Of(["Pane", "Document", "Group", "Button"], false));
        Assert.Equal("text", Trail.Of(["Pane"], false));
        Assert.Equal("typed in a text box", Trail.Of(["Edit"], true));
        Assert.Equal("typed: page › text box", Trail.Of(["Document", "Edit"], true));
    }

    private static readonly Matcher Words = new([new Word("sex", 6), new Word("sex toy", 8), new Word("porn", 10)]);
    private static string? Around(string text, string word = "sex") => Excerpt.Around(Words, word, text);

    [Fact]
    public void KeepsEightWordsEachSide()
    {
        var text = string.Join(' ', Enumerable.Range(1, 12).Select(i => $"a{i}")) + " sex " + string.Join(' ', Enumerable.Range(1, 12).Select(i => $"b{i}"));
        Assert.Equal("… " + string.Join(' ', Enumerable.Range(5, 8).Select(i => $"a{i}")) + " sex " +
                     string.Join(' ', Enumerable.Range(1, 8).Select(i => $"b{i}")) + " …", Around(text));
    }

    [Fact]
    public void FindsAndCleans()
    {
        Assert.Equal("Sex: tape inside", Around("Sex:\n tape   inside"));
        Assert.Equal("buy a sex toy now", Around("buy a sex toy now", "sex toy"));
        Assert.Equal("watch p0rn here", Around("watch p0rn here", "porn"));
        Assert.Null(Around("nothing to see"));
        Assert.Equal("[email] card [number] tel [number] sex code [hidden] key [hidden]",
            Around("jo.doe@mail.com card 4111 1111 1111 1111 tel 555-0199 sex code 482913 key Xk9#mQ2vLp8z"));
        Assert.Equal("sex password: [hidden] ok", Around("sex password: hunter2 ok"));
        Assert.Equal("sex at example.com today", Around("sex at https://www.example.com/reset?token=abc123 today"));
        Assert.Equal("go to porn.example now", Around("go to https://porn.example/x now", "porn"));
        var filler = string.Join(' ', Enumerable.Repeat("abcdefghijklmnopqrs", 8));
        var excerpt = Around($"{filler} sex {filler}")!;
        Assert.True(excerpt.Length <= 160 && excerpt.Contains(" sex "));
    }

    [Fact]
    public void PassesOverAnEverydaySaying()
    {
        var words = new Matcher([new Word("cum", 8)]);
        Assert.Equal("then cum on", Excerpt.Around(words, "cum", "then cum on"));
        Assert.Null(Excerpt.Around(words, "cum", "graduated cum laude today"));
    }

    [Fact]
    public void Pictures()
    {
        Assert.Equal([new Square(0, 0, 1080), new Square(0, 1200, 1080)], ImageCheck.Squares(1080, 2280));
        Assert.Equal([new Square(0, 0, 1080), new Square(840, 0, 1080)], ImageCheck.Squares(1920, 1080));
        Assert.Equal([new Square(50, 0, 1000)], ImageCheck.Squares(1100, 1000));
        Assert.Equal(0.9f, ImageCheck.Agreed(0.77f, 0.8f));
        Assert.Equal(0.89f, ImageCheck.Agreed(0.95f, 0.6f));
        Assert.Equal(0.6f, ImageCheck.Agreed(0.6f, 0.1f));
        Assert.Equal(0.3f, ImageCheck.Agreed(0.3f, null));
        Assert.True(ImageCheck.Clothes([new Word("bra", 5), new Word("sexy", 4)]));
        Assert.False(ImageCheck.Clothes([new Word("panties", 5), new Word("blowjob", 9)]));
        Assert.Equal(5, ImageCheck.Severity(ImageCheck.Faint(0.95f), Sensitivity.High));
        Assert.True(ImageCheck.Suspicious(0.5f));
        Assert.False(ImageCheck.Suspicious(0.49f));
        Assert.Equal(5, ImageCheck.Severity(0.2f, Sensitivity.High));
        Assert.Equal(9, ImageCheck.Severity(0.9f, Sensitivity.High));
        Assert.Null(ImageCheck.Severity(0.19f, Sensitivity.High));
        Assert.Equal(5, ImageCheck.Severity(0.3f, Sensitivity.Medium));
        Assert.Null(ImageCheck.Severity(0.29f, Sensitivity.Medium));
        Assert.Null(ImageCheck.Severity(0.89f, Sensitivity.Low));
        Assert.Equal(Sensitivity.High, ImageCheck.Level("nonsense"));
        Assert.Equal(Sensitivity.Low, ImageCheck.Level("low"));
    }

    [Fact]
    public void Skipped()
    {
        Assert.True(Skips.Program("1Password"));
        Assert.True(Skips.Program("KeePassXC"));
        Assert.False(Skips.Program("chrome"));
        Assert.True(Skips.Site("https://secure.chase.com/x"));
        Assert.False(Skips.Site("https://notchase.com/"));
        Assert.False(Skips.Site("chase.com is a bank"));
    }
}
