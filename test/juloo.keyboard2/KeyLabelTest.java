package juloo.keyboard2;

import org.junit.Test;
import static org.junit.Assert.*;

public class KeyLabelTest
{
  @Test public void keep_short_labels_and_shrink_to_the_key_width()
  {
    assertEquals(1f, KeyLabel.scale(48, 0, 30, 1, 29), 0f);
    assertEquals(1f, KeyLabel.scale(48, 0, 0, 0, 0), 0f);
    assertEquals(0.5f, KeyLabel.scale(48, 0, 96, 1, 95), 0f);
    assertEquals(0.01f, KeyLabel.scale(4, 0, 400, 0, 400), 0f);
  }

  @Test public void keep_overhanging_glyphs_inside_both_edges()
  {
    assertEquals(0.8f, KeyLabel.scale(40, 0, 40, -5, 40), 0f);
    assertEquals(0.8f, KeyLabel.scale(40, 0, 40, 0, 45), 0f);
    // Fallback glyphs extending beyond the font's ascent or descent.
    assertEquals(0.75f, KeyLabel.scale(18, -14, 4, -17, 4), 0f);
    assertEquals(0.75f, KeyLabel.scale(18, -14, 4, -14, 7), 0f);
  }
}
