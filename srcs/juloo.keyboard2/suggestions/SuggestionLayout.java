package juloo.keyboard2.suggestions;

import juloo.keyboard2.KeyboardData;
import juloo.keyboard2.KeyValue;

/** Fixed positions in layout units, indexed by dictionary rank. */
public final class SuggestionLayout
{
  public final float[] positions;
  public final float width;
  public final float emoji_position;
  public final float emoji_width;

  public SuggestionLayout(KeyboardData keyboard, int left, int right,
      float requested_width, float left_offset, float right_offset, boolean emoji)
  {
    float start = keyboard.keysWidth;
    float end = 0;
    float middle = keyboard.keysWidth / 2;
    float left_limit = middle;
    float right_limit = middle;
    // Look for a real gap in the transformed rows, including layouts split
    // by hand. A generated number row may span the whole keyboard.
    for (KeyboardData.Row row : keyboard.rows)
    {
      float x = 0;
      float previous = -1;
      for (KeyboardData.Key key : row.keys)
      {
        x += key.shift;
        if (key.width > 0 && !spacer(key))
        {
          start = Math.min(start, x);
          end = Math.max(end, x + key.width);
          if (previous > 0 && previous <= middle && x >= middle &&
              x - previous > right_limit - left_limit)
          {
            left_limit = previous;
            right_limit = x;
          }
          previous = x + key.width;
        }
        x += key.width;
      }
    }
    if (start >= end)
    {
      start = 0;
      end = keyboard.keysWidth;
    }
    if (left_limit == right_limit)
      left_limit = right_limit = (start + end) / 2;
    // Reserve the emoji slot even when the current word has no emoji.
    emoji_width = emoji ? Math.min(1f, (left_limit - start) / (left + 1)) : 0;
    emoji_position = left_limit - emoji_width;
    left_offset = offset(left_offset, emoji_position - start, left);
    right_offset = offset(right_offset, end - right_limit, right);
    start += left_offset;
    end -= right_offset;
    if (left > 0)
      requested_width = Math.min(requested_width, (emoji_position - start) / left);
    if (right > 0)
      requested_width = Math.min(requested_width, (end - right_limit) / right);
    width = requested_width;
    positions = new float[left + right];
    int rank = 0;
    for (int i = 0; i < Math.max(left, right); i++)
    {
      if (i < left)
        positions[rank++] = start + i * width;
      if (i < right)
        positions[rank++] = end - (i + 1) * width;
    }
  }

  /** Keep at least one key unit per word when space permits. */
  private static float offset(float requested, float available, int count)
  {
    return Math.min(requested, Math.max(0, available - count));
  }

  private static boolean spacer(KeyboardData.Key key)
  {
    if (key.indication != null || key.anticircle != null)
      return false;
    for (KeyValue value : key.keys)
      if (value != null)
        return false;
    return true;
  }
}
