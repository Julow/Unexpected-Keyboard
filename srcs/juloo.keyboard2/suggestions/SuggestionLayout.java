package juloo.keyboard2.suggestions;

import java.util.Arrays;
import juloo.keyboard2.KeyboardData;
import juloo.keyboard2.KeyValue;

/** Fixed positions in layout units, indexed by dictionary rank. */
public final class SuggestionLayout
{
  public final float[] positions;
  public final float height;
  public final float width;
  public final float emoji_position;
  public final float emoji_width;

  public SuggestionLayout(KeyboardData keyboard, int left, int right,
      float requested_width, float left_offset, float right_offset, boolean emoji)
  {
    int rows = keyboard.rows.size();
    float[] heights = new float[rows];
    float[] starts = new float[rows];
    float[] ends = new float[rows];
    int count = 0;
    float middle = keyboard.keysWidth / 2;
    float left_limit = middle;
    float right_limit = middle;
    // Look for a real gap in the transformed rows, including layouts split
    // by hand. A generated number row may span the whole keyboard.
    for (KeyboardData.Row row : keyboard.rows)
    {
      float x = 0;
      float first = -1;
      float previous = -1;
      for (KeyboardData.Key key : row.keys)
      {
        x += key.shift;
        if (key.width > 0 && !spacer(key))
        {
          if (first < 0)
            first = x;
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
      if (first >= 0)
      {
        heights[count] = row.height;
        starts[count] = first;
        ends[count] = previous;
        count++;
      }
    }
    // Use the typical row rather than a short toolbar or an isolated key
    // beyond the edge of the typing area. Empty rows contribute no samples.
    Arrays.sort(heights, 0, count);
    Arrays.sort(starts, 0, count);
    Arrays.sort(ends, 0, count);
    height = count == 0 ? 1f : heights[count / 2];
    float start = count == 0 ? 0 : starts[(count - 1) / 2];
    float end = count == 0 ? keyboard.keysWidth : ends[count / 2];
    if (left_limit == right_limit)
      left_limit = right_limit = (start + end) / 2;
    else
    {
      // Staggered rows can begin or end inside another row's central gap.
      if (start >= left_limit)
        start = starts[0];
      if (end <= right_limit)
        end = ends[count - 1];
    }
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
