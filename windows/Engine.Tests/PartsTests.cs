using StayAccountable.Engine;
using Xunit;

namespace StayAccountable.Engine.Tests;

public class PartsTests
{
    [Fact]
    public void OnlyBigPicturesOnTheScreenLargestFirst()
    {
        var parts = ImageCheck.Parts([new Box(-50, 0, 250, 300), new Box(0, 0, 100, 900), new Box(0, 0, 500, 500)], 1000, 800);
        Assert.Equal([new Box(0, 0, 500, 500), new Box(0, 0, 250, 300)], parts);
    }

    [Fact]
    public void APictureAddsOnlyASureResult()
    {
        Assert.Equal(0.9f, ImageCheck.Part(0.6f, 0.86f));
        Assert.Null(ImageCheck.Part(0.6f, 0.8f));
        Assert.Null(ImageCheck.Part(0.4f, null));
    }
}
