package juloo.keyboard2;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

/** Fit a single line using the key's centered label paint. */
final class KeyLabel
{
  private static Rect _ink;

  /** Allow for glyphs extending past the advance or font metrics on either
      side, keeping the original center and never scaling up. */
  static float scale(float space, float start, float end, float inkStart, float inkEnd)
  {
    float overhang = Math.max(0, Math.max(start - inkStart, inkEnd - end));
    float needed = end - start + 2 * overhang;
    return needed > space ? space / needed : 1f;
  }

  static void draw(Canvas canvas, Paint paint, String label, float centerX,
      float top, float width, float height, float padding)
  {
    width -= 2 * padding;
    height -= 2 * padding;
    top += padding;
    if (width <= 0 || height <= 0 || label.isEmpty())
      return;
    if (_ink == null)
      _ink = new Rect();
    float size = paint.getTextSize();
    int saved = canvas.save();
    try
    {
      canvas.clipRect(centerX - width / 2, top, centerX + width / 2, top + height);
      // Check the result once more after resizing for font hinting and rounding.
      for (int pass = 0; pass < 2; pass++)
      {
        paint.getTextBounds(label, 0, label.length(), _ink);
        float sx = scale(width, 0, paint.measureText(label), _ink.left, _ink.right);
        float sy = scale(height, paint.ascent(), paint.descent(), _ink.top, _ink.bottom);
        float factor = Math.min(sx, sy);
        if (factor == 1f)
          break;
        paint.setTextSize(paint.getTextSize() * factor);
      }
      float baseline = top + (height - paint.ascent() - paint.descent()) / 2;
      canvas.drawText(label, centerX, baseline, paint);
    }
    finally
    {
      paint.setTextSize(size);
      canvas.restoreToCount(saved);
    }
  }
}
