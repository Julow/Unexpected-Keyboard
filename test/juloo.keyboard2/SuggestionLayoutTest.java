package juloo.keyboard2;

import java.util.Arrays;
import juloo.keyboard2.suggestions.SuggestionLayout;
import org.junit.Test;
import static juloo.keyboard2.LayoutLandscapeModifierTest.*;
import static org.junit.Assert.*;

public class SuggestionLayoutTest
{
  @Test public void match_the_first_populated_row_but_ignore_outlying_edges()
  {
    KeyboardData.Row regular = new KeyboardData.Row(Arrays.asList(
          key("a", 5).withShift(1), key("b", 5).withShift(8)), .6f, 0);
    KeyboardData.Row toolbar = new KeyboardData.Row(Arrays.asList(
          key("x", 6), key("y", 5).withShift(8)), .5f, .25f);
    KeyboardData.Row bottom = row_of(key("a", 5).withShift(1),
        key("b", 5).withShift(8), key("z", .1f).withShift(2));
    KeyboardData kw = KeyboardData.EMPTY.with_rows(Arrays.asList(
          toolbar, regular, regular, regular, bottom));
    SuggestionLayout row = new SuggestionLayout(kw, 2, 2, 3, 0, 0, false);
    assertEquals(toolbar.height, row.height, EPS);
    assertEquals(2.5f, row.width, EPS);
    assertArrayEquals(new float[] {1, 16.5f, 3.5f, 14}, row.positions, EPS);

    KeyboardData reordered = kw.with_rows(Arrays.asList(
          regular, toolbar, regular, regular, bottom));
    SuggestionLayout moved = new SuggestionLayout(reordered, 2, 2, 3, 0, 0, false);
    assertEquals(regular.height, moved.height, EPS);
    assertArrayEquals(row.positions, moved.positions, EPS);
  }

  @Test public void ignore_empty_rows_when_measuring_custom_key_height()
  {
    KeyboardData.Row tall = new KeyboardData.Row(Arrays.asList(
          key("a", 8).withShift(2)), 1.25f, .1f);
    KeyboardData kw = KeyboardData.EMPTY.with_rows(Arrays.asList(
          row_of(key(12)), tall, row_of(key(12)), row_of(key("x", 8).withShift(2)),
          row_of(key("y", 8).withShift(2))));
    SuggestionLayout row = new SuggestionLayout(kw, 1, 1, 2, 0, 0, false);
    assertEquals(tall.height, row.height, EPS);
    assertArrayEquals(new float[] {2, 8}, row.positions, EPS);
  }

  @Test public void manual_split_preserves_spacers_and_outer_offsets()
  {
    KeyboardData kw = KeyboardData.EMPTY.with_rows(Arrays.asList(
          row_of(key("a", 6).withShift(1), key(8), key("b", 6), key(1))));
    SuggestionLayout row = new SuggestionLayout(kw, 2, 2, 2, 0.5f, 1, false);
    assertEquals(2, row.width, EPS);
    assertArrayEquals(new float[] {1.5f, 18, 3.5f, 16}, row.positions, EPS);
  }

  @Test public void automatic_split_keeps_the_middle_empty()
  {
    KeyboardData kw = KeyboardData.EMPTY.with_rows(Arrays.asList(
          row_of(key("a", 5), key("b", 5))));
    KeyboardData split = LayoutLandscapeModifier.transform_to_landscape(kw, false);
    assertEquals(2, split.rows.get(0).keys.size());
    SuggestionLayout row = new SuggestionLayout(split, 2, 2, 4, 0, 0, false);
    assertEquals(2.5f, row.width, EPS);
    assertArrayEquals(new float[] {0, 12.5f, 2.5f, 10}, row.positions, EPS);
  }

  @Test public void all_counts_fit_with_large_offsets_and_separate_emoji()
  {
    KeyboardData kw = KeyboardData.EMPTY.with_rows(Arrays.asList(
          row_of(key("a", 4), key("b", 5).withShift(7)), row_of(key("1", 16))));
    for (int left = 0; left <= 3; left++)
      for (int right = 0; right <= 3; right++)
      {
        SuggestionLayout row = new SuggestionLayout(kw, left, right, 4, 3, 3, true);
        assertEquals(left + right, row.positions.length);
        assertEquals(4, row.emoji_position + row.emoji_width, EPS);
        assertTrue(row.width >= 1);
        int on_left = 0;
        for (int i = 0; i < row.positions.length; i++)
        {
          float x = row.positions[i];
          assertTrue(x >= 0 && x + row.width <= 16 + EPS);
          if (x < 11)
          {
            assertTrue(x + row.width <= row.emoji_position + EPS);
            on_left++;
          }
          for (int j = 0; j < i; j++)
            assertTrue(Math.abs(x - row.positions[j]) >= row.width - EPS);
        }
        assertEquals(left, on_left);
      }
  }

  @Test public void narrow_keyboard_uses_two_contiguous_halves()
  {
    KeyboardData kw = KeyboardData.EMPTY.with_rows(Arrays.asList(
          row_of(key("a", 5), key("b", 5))));
    SuggestionLayout row = new SuggestionLayout(kw, 0, 3, 3, 0, 0, false);
    assertEquals(5f / 3, row.width, EPS);
    assertArrayEquals(new float[] {25f / 3, 20f / 3, 5}, row.positions, EPS);
  }
}
