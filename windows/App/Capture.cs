using System.Diagnostics;
using System.Runtime.InteropServices;

namespace StayAccountable.Client;

/// <summary>A picture of a window as it is on screen, held in memory only. The caller drops it after looking.</summary>
public static class Capture
{
    private const int FrameBounds = 9; // DWMWA_EXTENDED_FRAME_BOUNDS: without the invisible resize border.

    [StructLayout(LayoutKind.Sequential)]
    private struct Rect
    {
        public int Left, Top, Right, Bottom;
    }

    [DllImport("dwmapi.dll")] private static extern int DwmGetWindowAttribute(IntPtr window, int attribute, out Rect value, int size);
    [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr window, out Rect value);

    /// <summary>A rough fingerprint, to tell whether the picture changed. Kept in memory only.</summary>
    public static int Print(Bitmap picture)
    {
        using var small = new Bitmap(picture, 32, 32);
        var hash = new HashCode();
        for (var y = 0; y < 32; y++)
            for (var x = 0; x < 32; x++) hash.Add(small.GetPixel(x, y).ToArgb() & 0xF0F0F0);
        return hash.ToHashCode();
    }

    /// <summary>Null when there is nothing to see: a locked screen, a tiny or vanished window.</summary>
    public static Bitmap? Window(IntPtr window)
    {
        if (DwmGetWindowAttribute(window, FrameBounds, out var r, Marshal.SizeOf<Rect>()) != 0 && !GetWindowRect(window, out r)) return null;
        var area = Rectangle.Intersect(Rectangle.FromLTRB(r.Left, r.Top, r.Right, r.Bottom), SystemInformation.VirtualScreen);
        if (area.Width < 200 || area.Height < 200) return null;
        var picture = new Bitmap(area.Width, area.Height);
        try
        {
            using var drawing = Graphics.FromImage(picture);
            drawing.CopyFromScreen(area.Location, Point.Empty, area.Size);
            return picture;
        }
        catch (Exception e) when (e is System.ComponentModel.Win32Exception or ExternalException)
        {
            Debug.WriteLine(e);
            picture.Dispose();
            return null;
        }
    }
}
