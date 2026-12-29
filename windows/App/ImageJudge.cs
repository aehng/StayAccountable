using System.Diagnostics;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using Microsoft.ML.OnnxRuntime;
using Microsoft.ML.OnnxRuntime.Tensors;
using StayAccountable.Engine;

namespace StayAccountable.Client;

/// <summary>
/// The phone's picture classifier (SwiftFormer-XS), run on this computer. It only reads the pixels it is
/// given: nothing is written or sent.
/// </summary>
public sealed class ImageJudge(string folder) : IDisposable
{
    private const int Size = 224;
    private InferenceSession? session;

    /// <summary>Why the model cannot run here, or null if it can.</summary>
    public string? Problem()
    {
        try
        {
            using var blank = new Bitmap(Size, Size);
            Explicit(blank, new Square(0, 0, Size));
            return null;
        }
        catch (Exception e) { return e.Message; }
    }

    /// <summary>The highest explicit score over the picture's squares, or null when the model cannot run.</summary>
    public float? Score(Bitmap picture)
    {
        try { return ImageCheck.Squares(picture.Width, picture.Height).Max(square => Explicit(picture, square)); }
        catch (Exception e) when (e is OnnxRuntimeException or IOException or DllNotFoundException or TypeInitializationException
                                      or OutOfMemoryException or ExternalException or ArgumentException)
        {
            Debug.WriteLine(e);
            return null;
        }
    }

    private static Bitmap Resize(Bitmap from, Rectangle part, int width, int height)
    {
        var to = new Bitmap(width, height, PixelFormat.Format32bppRgb);
        using var drawing = Graphics.FromImage(to);
        drawing.InterpolationMode = InterpolationMode.Bilinear;
        drawing.PixelOffsetMode = PixelOffsetMode.Half;
        using var edges = new ImageAttributes();
        edges.SetWrapMode(WrapMode.TileFlipXY);
        drawing.DrawImage(from, new Rectangle(0, 0, width, height), part.X, part.Y, part.Width, part.Height, GraphicsUnit.Pixel, edges);
        return to;
    }

    private float Explicit(Bitmap picture, Square square)
    {
        using var options = new SessionOptions { IntraOpNumThreads = 2 };
        session ??= new InferenceSession(Path.Combine(folder, "image.onnx"), options);
        var side = square.Side;
        var part = Resize(picture, new Rectangle(square.X, square.Y, side, side), side, side);
        try
        {
            // Halved in steps: one large shrink would skip most of the pixels.
            while (part.Width >= Size * 2)
            {
                var half = Resize(part, new Rectangle(0, 0, part.Width, part.Height), part.Width / 2, part.Height / 2);
                part.Dispose();
                part = half;
            }
            using var small = Resize(part, new Rectangle(0, 0, part.Width, part.Height), Size, Size);
            var pixels = new int[Size * Size];
            var bits = small.LockBits(new Rectangle(0, 0, Size, Size), ImageLockMode.ReadOnly, PixelFormat.Format32bppRgb);
            try { Marshal.Copy(bits.Scan0, pixels, 0, pixels.Length); }
            finally { small.UnlockBits(bits); }
            var values = new float[3 * Size * Size];
            for (var i = 0; i < pixels.Length; i++)
            {
                values[i] = (pixels[i] >> 16) & 255;
                values[Size * Size + i] = (pixels[i] >> 8) & 255;
                values[2 * Size * Size + i] = pixels[i] & 255;
            }
            using var result = session.Run([NamedOnnxValue.CreateFromTensor("image", new DenseTensor<float>(values, new[] { 1, 3, Size, Size }))]);
            // Gore, explicit, neither.
            return result[0].AsEnumerable<float>().ElementAt(1);
        }
        finally { part.Dispose(); }
    }

    public void Dispose()
    {
        session?.Dispose();
        session = null;
    }
}
