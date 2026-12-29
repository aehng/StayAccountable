using StayAccountable.Engine;
using Xunit;

/// <summary>The same cases as the phone's SketchTest, so both write the same drawing.</summary>
public class SketchTests
{
    [Fact]
    public void ABlockIsFourCharactersOnAGrid()
    {
        // 100..300 by 200..260 on 640 by 1280 is cell 10,10, 20 wide and 3 tall, on a screen twice as tall as wide.
        Assert.Equal("gKKTC", Sketch.Encode([new Box(100, 200, 300, 260)], 640, 1280));
        Assert.Equal("KKTC", Sketch.Spot(new Box(100, 200, 300, 260), 640, 1280));
        Assert.Null(Sketch.Encode([new Box(700, 0, 800, 100), new Box(0, 0, 640, 1280)], 640, 1280));
        Assert.Null(Sketch.Spot(new Box(0, 0, 10, 10), 0, 0));
    }

    [Fact]
    public void PastSixtyNeighboursAreMergedAndNeverMoreThanSixtyAreKept()
    {
        var lines = Enumerable.Range(0, 50).SelectMany(row => new[] { new Box(0, row * 20, 300, row * 20 + 20), new Box(340, row * 20, 640, row * 20 + 20) });
        Assert.Equal(1 + 4 * 2, Sketch.Encode(lines.ToList(), 640, 1280)!.Length);
        var small = Enumerable.Range(0, 100).Select(i => new Box(i % 10 * 60, i / 10 * 100, i % 10 * 60 + 10, i / 10 * 100 + 20));
        Assert.True(Sketch.Encode(small.ToList(), 640, 1280)!.Length <= 1 + 4 * Sketch.Max);
    }

    [Fact]
    public void AnEntryKeepsWhereItsWordsSat()
    {
        var entry = new ScreenEntry { Sketch = "gKKTC" };
        entry.Add("lingerie", 5, 1, "KKTC");
        Assert.Equal("KKTC", entry.Items.Single().Spot);
        Assert.Equal("gKKTC", entry.Sketch);
    }
}
