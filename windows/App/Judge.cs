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
        judge = new ContextJudge(Margin);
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

    /// <summary>Log-odds that the text is explicit.</summary>
    private float Margin(string text)
    {
        using var options = new SessionOptions { IntraOpNumThreads = 2 };
        session ??= new InferenceSession(Path.Combine(folder, "context.onnx"), options);
        tokens ??= new WordPiece(File.ReadAllLines(Path.Combine(folder, "context-vocab.txt")));
        var ids = tokens.Encode(text);
        var shape = new[] { 1, ids.Length };
        using var result = session.Run(
        [
            NamedOnnxValue.CreateFromTensor("input_ids", new DenseTensor<long>(ids, shape)),
            NamedOnnxValue.CreateFromTensor("attention_mask", new DenseTensor<long>(Enumerable.Repeat(1L, ids.Length).ToArray(), shape)),
        ]);
        var logits = result[0].AsEnumerable<float>().ToArray();
        return logits[1] - logits[0];
    }

    public void Dispose()
    {
        session?.Dispose();
        session = null;
    }
}
