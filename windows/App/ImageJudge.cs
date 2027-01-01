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
/// The phone's two picture classifiers, run on this computer. They only read the pixels they are
/// given: nothing is written or sent.
/// </summary>
public sealed class ImageJudge(string folder) : IDisposable
{
    // Which file, the size of picture it takes, and which of its answers says how explicit that is.
    private readonly Model first = new(Path.Combine(folder, "image.onnx"), 224, 1);
    private readonly Model second = new(Path.Combine(folder, "image-second.onnx"), 384, 0);

    /// <summary>Why the model cannot run here, or null if it can.</summary>
    public string? Problem()
    {
        try
        {
            using var blank = new Bitmap(224, 224);
            first.Highest(blank);
            second.Highest(blank);
            return null;
        }
        catch (Exception e) { return e.Message; }
    }

    /// <summary>How explicit the picture is, as <see cref="ImageCheck.Agreed"/> puts the two answers together, or null when the models cannot run.</summary>
    public float? Score(Bitmap picture, IReadOnlyList<Box>? pictures = null)
    {
        try
        {
            var found = first.Highest(picture);
            var score = ImageCheck.Agreed(found, ImageCheck.Suspicious(found) ? second.Highest(picture) : null);
            foreach (var box in ImageCheck.Parts(pictures ?? [], picture.Width, picture.Height))
            {
                var area = new Rectangle(box.Left, box.Top, box.Right - box.Left, box.Bottom - box.Top);
                var part = first.Explicit(picture, area);
                if (ImageCheck.Part(part, ImageCheck.Suspicious(part) ? second.Explicit(picture, area) : null) is { } sure)
                    score = Math.Max(score, sure);
            }
            return score;
        }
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

    private sealed class Model(string file, int size, int answer) : IDisposable
    {
        private InferenceSession? session;

        /// <summary>The highest explicit score over the picture's squares.</summary>
        public float Highest(Bitmap picture) => ImageCheck.Squares(picture.Width, picture.Height)
            .Max(square => Explicit(picture, new Rectangle(square.X, square.Y, square.Side, square.Side)));

        public float Explicit(Bitmap picture, Rectangle area)
        {
            using var options = Judge.Options();
            session ??= new InferenceSession(file, options);
            var part = Resize(picture, area, area.Width, area.Height);
            try
            {
                // Halved in steps: one large shrink would skip most of the pixels.
                while (Math.Min(part.Width, part.Height) >= size * 2)
                {
                    var half = Resize(part, new Rectangle(0, 0, part.Width, part.Height), part.Width / 2, part.Height / 2);
                    part.Dispose();
                    part = half;
                }
                using var small = Resize(part, new Rectangle(0, 0, part.Width, part.Height), size, size);
                var pixels = new int[size * size];
                var bits = small.LockBits(new Rectangle(0, 0, size, size), ImageLockMode.ReadOnly, PixelFormat.Format32bppRgb);
                try { Marshal.Copy(bits.Scan0, pixels, 0, pixels.Length); }
                finally { small.UnlockBits(bits); }
                var values = new float[3 * size * size];
                for (var i = 0; i < pixels.Length; i++)
                {
                    values[i] = (pixels[i] >> 16) & 255;
                    values[size * size + i] = (pixels[i] >> 8) & 255;
                    values[2 * size * size + i] = pixels[i] & 255;
                }
                using var result = session.Run([NamedOnnxValue.CreateFromTensor("image", new DenseTensor<float>(values, new[] { 1, 3, size, size }))]);
                return result[0].AsEnumerable<float>().ElementAt(answer);
            }
            finally { part.Dispose(); }
    }

    public void Dispose()
    {
        session?.Dispose();
        session = null;
    }
    }

    public void Dispose()
    {
        first.Dispose();
        second.Dispose();
    }
}
