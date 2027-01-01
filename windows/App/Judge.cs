using System.Diagnostics;
using System.IO;
using Microsoft.ML.OnnxRuntime;
using Microsoft.ML.OnnxRuntime.Tensors;
using StayAccountable.Engine;

namespace StayAccountable.Client;

/// <summary>The phone's context classifier (DistilBERT), run on this computer. Loaded at the first match, not before.</summary>
public sealed class Judge : IDisposable
{
    private readonly string folder;
    private readonly ContextJudge judge;
    private InferenceSession? session;
    private WordPiece? tokens;

    public Judge(string folder)
    {
        this.folder = folder;
        judge = new ContextJudge(Answer);
    }

    /// <summary>
    /// How both kinds of model are run. Without the precise setting, a processor with no VNNI instructions (most
    /// laptops before 2020) overflows in the 8-bit sums, and the context model then gives nearly the same answer to any text.
    /// </summary>
    internal static SessionOptions Options()
    {
        var options = new SessionOptions { IntraOpNumThreads = 2 };
        options.AddSessionConfigEntry("session.x64quantprecision", "1");
        return options;
    }

    /// <summary>Why the model cannot run here, or null if it can.</summary>
    public string? Problem()
    {
        try { judge.Judge("a test"); return null; }
        catch (Exception e) { return e.Message; }
    }

    /// <summary>Null when the model cannot run; the match is recorded either way.</summary>
    public Judgment? Of(string text)
    {
        try { return judge.Judge(text); }
        catch (Exception e) when (e is OnnxRuntimeException or IOException or DllNotFoundException or TypeInitializationException or OutOfMemoryException)
        {
            Debug.WriteLine(e);
            return null;
        }
    }

    /// <summary>How ordinary, how suggestive and how explicit the text is.</summary>
    private float[] Answer(string text)
    {
        using var options = Options();
        session ??= new InferenceSession(Path.Combine(folder, "context.onnx"), options);
        tokens ??= new WordPiece(File.ReadAllLines(Path.Combine(folder, "context-vocab.txt")));
        var ids = tokens.Encode(text);
        var shape = new[] { 1, ids.Length };
        using var result = session.Run(
        [
            NamedOnnxValue.CreateFromTensor("input_ids", new DenseTensor<long>(ids, shape)),
            NamedOnnxValue.CreateFromTensor("attention_mask", new DenseTensor<long>(Enumerable.Repeat(1L, ids.Length).ToArray(), shape)),
        ]);
        return result[0].AsEnumerable<float>().ToArray();
    }

    public void Dispose()
    {
        session?.Dispose();
        session = null;
    }
}
