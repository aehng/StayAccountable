using StayAccountable.Engine;
using Xunit;

/// <summary>The same cases as the phone's SketchTest, so both write the same drawing.</summary>
public class SketchTests
{
    private static string? Encode(params Box[] boxes) => Sketch.Encode(boxes, 640, 1280);

    [Fact]
    public void ABlockIsFiveCharactersAsThePhoneWritesThem()
    {
        // Cell 10,20, 20 wide and 6 tall, a picture: ((((10*128+20)*64+19)*128+5)*16+12) in base 64.
        Assert.Equal("~gKKJhc", Encode(new Box(100, 200, 300, 260, Sketch.Picture)));
        Assert.Equal("KKTC", Sketch.Spot(new Box(100, 200, 300, 260), 640, 1280));
        Assert.Null(Encode(new Box(700, 0, 800, 100), new Box(0, 0, 640, 1280)));
        Assert.Null(Sketch.Spot(new Box(0, 0, 10, 10), 0, 0));
    }

    [Theory]
    [InlineData(6, 40, 0)]
    [InlineData(14, 40, 1)]
    [InlineData(24, 40, 2)]
    [InlineData(60, 120, 7)]
    [InlineData(500, 800, 11)]
    [InlineData(7, 80, 1)]
    public void TextSaysHowManyLinesItWasAndHowFullTheLastOne(int chars, int height, int kind) =>
        Assert.Equal(kind, Sketch.Text(chars, 400, height, 40));

    [Fact]
    public void PastAHundredTextIsMergedAndNeverMoreAreKept()
    {
        var lines = Enumerable.Range(0, 80).SelectMany(row => new[] { new Box(0, row * 10, 300, row * 10 + 10), new Box(340, row * 10, 640, row * 10 + 10) });
        Assert.Equal(2 + 5 * 2, Sketch.Encode(lines.ToList(), 640, 1280)!.Length);
        var small = Enumerable.Range(0, 150).Select(i => new Box(i % 10 * 60, i / 10 * 60, i % 10 * 60 + 20, i / 10 * 60 + 20, Sketch.Button));
        Assert.Equal(2 + 5 * Sketch.Max, Sketch.Encode(small.ToList(), 640, 1280)!.Length);
    }

    [Fact]
    public void AnEntryKeepsWhereItsWordsSat()
    {
        var entry = new ScreenEntry { Sketch = "~gKKJhc" };
        entry.Add("lingerie", 5, 1, "KKTC");
        Assert.Equal("KKTC", entry.Items.Single().Spot);
        Assert.Equal("~gKKJhc", entry.Sketch);
    }
}

public class SketchKindTests
{
    [Theory]
    [InlineData("Edit", true, 3, Sketch.Field)]
    [InlineData("Image", true, 0, Sketch.Picture)]
    [InlineData("Button", false, 4, Sketch.Button)]
    [InlineData("Text", true, 6, 0)]
    [InlineData("ListItem", false, 0, Sketch.Card)]
    [InlineData("Pane", false, 0, null)]
    [InlineData("Pane", true, 0, null)]
    public void WhatAThingIsDecidesHowItIsDrawn(string type, bool leaf, int chars, int? kind) =>
        Assert.Equal(kind, Sketch.What(type, leaf, chars, new Box(0, 0, 400, 40 * (type == "ListItem" ? 4 : 1)), 1000, 1000, 40));
}
