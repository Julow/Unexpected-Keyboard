package juloo.keyboard2;

import org.junit.Test;
import static org.junit.Assert.*;

public class KeyEventHandlerTest
{
  private final CurrentlyTypedWord word = new CurrentlyTypedWord(null, w -> {});

  @Test public void only_an_automatic_space_survives_the_selection_callback()
  {
    word._enabled = true;
    String suggestion = "a\uD801\uDC00 ";
    word.typed(suggestion, true);
    assertEquals(suggestion.length(), word._cursor);
    word.selection_updated(0, suggestion.length(), suggestion.length());
    assertEquals(suggestion, word._spaced_suggestion);
    word.typed(" ");
    assertNull(word._spaced_suggestion);
    word.typed(suggestion);
    assertNull(word._spaced_suggestion);
  }

  @Test public void editing_invalidates_the_suggestion_space()
  {
    word._enabled = true;
    word.typed("Hello ", true);
    word.remove_surrounding_text(1, 0);
    assertNull(word._spaced_suggestion);
    word.typed("Hi ", true);
    word.selection_updated(8, 5, 8);
    assertNull(word._spaced_suggestion);
  }

  @Test public void punctuation_keys_after_a_word()
  {
    for (String text : new String[]{".", ",", ":", ";", "!", "?", "…", "?!", "...", ")", "]", "}"})
      assertTrue(text, KeyEventHandler.closes_word(text));
  }

  @Test public void other_keys_preserve_a_word_boundary()
  {
    for (String text : new String[]{"", " ", "(", "[", "{", "-", "’", "a", "1", ".com", "! "})
      assertFalse(text, KeyEventHandler.closes_word(text));
  }
}
