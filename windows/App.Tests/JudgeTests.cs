using System.Drawing;
using System.IO;
using StayAccountable.Client;
using Xunit;
using Xunit.Abstractions;

namespace StayAccountable.App.Tests;

/// <summary>The real models, as copied next to the program.</summary>
public class JudgeTests(ITestOutputHelper output)
{
    private static string Folder => AppContext.BaseDirectory;

    [Fact]
    public void TheModelsRunWithTheRuntimeThatShipsWithThem()
    {
        Assert.Null(MonitorLoop.ModelProblem());
        Assert.True(File.Exists(Path.Combine(Folder, "vcruntime140_1.dll")));
        var loaded = System.Diagnostics.Process.GetCurrentProcess().Modules.Cast<System.Diagnostics.ProcessModule>()
            .Single(m => m.ModuleName.Equals("onnxruntime.dll", StringComparison.OrdinalIgnoreCase));
        Assert.StartsWith("1.22", loaded.FileVersionInfo.ProductVersion);
    }

    // Fails where the 8-bit model overflows and answers everything alike.
    [Fact]
    public void ExplicitAndOrdinaryTextAreToldApart()
    {
        using var judge = new Judge(Folder);
        Assert.Equal("likely", judge.Of("free porn videos, she gets fucked hard")!.Label);
        Assert.Equal("harmless", judge.Of("quarterly sales report, revenue is up eight percent")!.Label);
    }

    [Fact]
    public void ContextCases()
    {
        using var judge = new Judge(Folder);
        var lines = File.ReadAllLines(Path.Combine(Folder, "context-cases.tsv")).Where(l => l.Contains('\t')).ToList();
        var right = 0;
        foreach (var line in lines)
        {
            var (expected, text) = (line.Split('\t')[0], line.Split('\t')[1]);
            var judged = judge.Of(text)!;
            output.WriteLine($"{expected}\t{judged.Label}\t{judged.Score}\t{text}");
            if (judged.Label == expected) right++;
        }
        output.WriteLine($"{right} of {lines.Count} as labelled");
    }

    [Fact]
    public void PlainPicturesAreNotFlagged()
    {
        using var judge = new ImageJudge(Folder);
        using var picture = new Bitmap(1920, 1080);
        using (var drawing = Graphics.FromImage(picture)) drawing.Clear(Color.White);
        var score = judge.Score(picture);
        output.WriteLine($"white screen: {score}");
        Assert.True(score < 0.2f, $"{score}");
    }
}
