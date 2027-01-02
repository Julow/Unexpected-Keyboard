package juloo.keyboard2;

import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import java.lang.reflect.Proxy;
import org.junit.Test;
import static org.junit.Assert.*;

public class CurrentlyTypedWordTest
{
  String suggested;
  final CurrentlyTypedWord word = new CurrentlyTypedWord(null, w -> suggested = w);

  void place_cursor(String before, String after)
  {
    word._enabled = true;
    word._cursor = before.length();
    word.set_current_word(before, after);
  }

  void remote_editor(String after)
  {
    remote_editor(null, after);
  }

  void remote_editor(String before, String after)
  {
    place_cursor("", "");
    word._transient_buffer = true;
    word._ic = (InputConnection)Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[] {InputConnection.class}, (proxy, method, args) -> {
          if (method.getName().equals("getTextBeforeCursor"))
            return before;
          assertEquals("getTextAfterCursor", method.getName());
          return after;
        });
  }

  @Test public void remote_flush_keeps_the_prefix_after_a_separator()
  {
    remote_editor("");
    word.typed("der rich");
    word.selection_updated(8, 0, 0);
    word.typed("ti");
    assertEquals("richti", suggested);
    assertEquals(0, word.cursor_relative());
    word.remove_surrounding_text(6, 0);
    assertEquals(0, word._cursor);
  }

  @Test public void remote_flush_does_not_move_the_first_letter_to_the_end()
  {
    remote_editor("");
    word.typed("s");
    word.selection_updated(1, 0, 0);
    word.typed("cree");
    assertEquals("scree", suggested);
    assertEquals(0, word.cursor_relative());
  }

  @Test public void backspace_after_remote_space_keeps_the_word_and_prior_context()
  {
    remote_editor("", "");
    word.context = "die";
    word.typed("Tastatur");
    word.typed(" ");
    word.selection_updated(9, 0, 0);
    word.event_sent(KeyEvent.KEYCODE_DEL, 0);
    assertEquals("Tastatur", suggested);
    assertEquals("die", word.context);
    for (int i = 0; i < 4; i++)
    {
      word.event_sent(KeyEvent.KEYCODE_DEL, 0);
      word.selection_updated(0, 1, 1);
    }
    word.typed("e");
    assertEquals("Taste", suggested);
    assertEquals(0, word.cursor_relative());
    assertEquals(1, word._cursor);
  }

  @Test public void remote_enter_drops_the_old_word_even_without_a_new_editor()
  {
    remote_editor("", "");
    word.context = "ein";
    word.typed("Altwort");
    word.event_sent(KeyEvent.KEYCODE_ENTER, 0);
    assertEquals("", suggested);
    assertEquals("", word.context);
    assertFalse(word._refresh_pending);
    word.typed("neu");
    assertEquals("neu", suggested);
  }

  @Test public void remote_backspace_keeps_the_prefix_when_the_buffer_only_echoes_the_tail()
  {
    remote_editor("etr", "");
    word.typed("Werbung ", true);
    for (int i = 0; i < 4; i++)
      word.event_sent(KeyEvent.KEYCODE_DEL, 0);
    assertEquals("Werb", suggested);
    word.typed("etr");
    word.selection_updated(0, 1, 1);
    assertEquals("Werbetr", suggested);
    assertEquals(3, word._cursor);
    assertEquals(0, word.cursor_relative());
  }

  @Test public void remote_space_survives_unavailable_text_after_the_cursor()
  {
    remote_editor("", null);
    word.typed("Werb");
    word.typed("ung ", true);
    word.selection_updated(8, 0, 0);
    word.event_sent(KeyEvent.KEYCODE_DEL, 0);
    assertEquals("Werbung", suggested);
    assertEquals(0, word._cursor);
  }

  @Test public void remote_space_requires_a_single_word_or_confirmed_suggestion()
  {
    remote_editor("", "");
    word.typed("pasted text ");
    assertFalse(word.remote_word_at_end());
    word.typed("'quoted'");
    word.typed(" ");
    assertFalse(word.remote_word_at_end());
  }

  @Test public void sensitive_editor_hints_prevent_remote_resume()
  {
    assertTrue(EditorConfig.sensitive_hint("Passwort"));
    assertTrue(EditorConfig.sensitive_hint("••••"));
    assertFalse(EditorConfig.sensitive_hint("Nachricht"));
    assertFalse(EditorConfig.sensitive_hint(null));
  }

  @Test public void releasing_shift_keeps_the_prefix_across_a_remote_flush()
  {
    remote_editor("");
    word.typed("bei änd");
    word.event_sent(KeyEvent.KEYCODE_SHIFT_LEFT, 0);
    word.selection_updated(7, 0, 0);
    word.typed("e");
    word.event_sent(KeyEvent.KEYCODE_SHIFT_RIGHT, 0);
    assertFalse(word._refresh_pending);
    assertEquals("ände", suggested);
  }

  @Test public void real_move_to_start_still_inserts_before_the_word()
  {
    remote_editor("s");
    word.typed("s");
    word.selection_updated(1, 0, 0);
    word.typed("a");
    assertEquals("as", suggested);
    assertEquals(-1, word.cursor_relative());
  }

  @Test public void delayed_selection_requires_a_confirmed_empty_editor()
  {
    remote_editor("", "");
    word.typed("auß");
    word.selection_updated(0, 1, 1);
    word.selection_updated(1, 0, 0);
    word.typed("er");
    assertEquals("außer", suggested);
    for (String before : new String[] { null, "a" })
    {
      remote_editor(before, "");
      word.typed("auß");
      word.selection_updated(3, 1, 1);
      assertEquals(-2, word.cursor_relative());
    }
  }

  @Test public void replace_word_in_sentence_then_continue_typing()
  {
    place_cursor("say he", "lo again");
    assertEquals("helo", suggested);
    assertEquals(-2, word.cursor_relative());
    assertFalse(word.is_eol());
    word.remove_surrounding_text(2, 2);
    word.typed("hello");
    assertEquals(0, word.cursor_relative());
    word.typed("s");
    assertEquals("hellos", suggested);
  }

  @Test public void spacing_depends_on_the_character_after_the_whole_word()
  {
    String text = "one two\nthree";
    word.set_current_word(text, 5, text, 5);
    assertEquals("two", suggested);
    assertTrue(word.is_eol());
    place_cursor("one t", "wo");
    assertTrue(word.is_eol());
    place_cursor("one t", "wo.");
    assertFalse(word.is_eol());
  }

  @Test public void separator_keeps_the_suffix_under_the_cursor()
  {
    place_cursor("firstsecond", " third");
    word.selection_updated(11, 5, 5);
    word.typed(" ");
    assertEquals("second", suggested);
    assertEquals(-6, word.cursor_relative());
    word.typed("a");
    assertEquals("asecond", suggested);
  }

  @Test public void german_compound_survives_typing_and_cursor_moves()
  {
    word.context = "";
    place_cursor("das Auto", "");
    word.typed("-");
    word.typed("Ha");
    assertEquals("Auto-Ha", suggested);
    word.typed("us ");
    assertEquals("das auto-haus", word.context);
    String compound = "Auto-Haus";
    for (int i = 0; i <= compound.length(); i++)
    {
      place_cursor("das " + compound.substring(0, i), compound.substring(i) + ".");
      assertEquals(compound, suggested);
      assertEquals(i - compound.length(), word.cursor_relative());
      assertFalse(word.is_eol());
    }
    place_cursor("Auto", "Haus");
    word.typed("-");
    assertEquals(compound, suggested);
    assertEquals(-4, word.cursor_relative());
  }

  @Test public void only_a_single_hyphen_between_letters_joins_german_words()
  {
    place_cursor("Auto-Haus", "");
    assertEquals("Haus", suggested);
    word.context = "";
    for (String prefix : new String[] {"Auto_", "Auto--", "12-", "-"})
    {
      place_cursor(prefix, "Haus");
      assertEquals("Haus", suggested);
      assertEquals(-4, word.cursor_relative());
    }
    place_cursor("Auto", "");
    word.typed("-");
    word.typed("12");
    assertEquals("12", suggested);
    word.typed("_Haus");
    assertEquals("Haus", suggested);
    place_cursor("Auto", "_Haus");
    assertEquals("Auto", suggested);
    assertFalse(word.is_eol());
  }

  @Test public void remote_flush_after_space_keeps_the_two_previous_words()
  {
    remote_editor("", "");
    word.context = "";
    word.typed("mit dem ");
    word.selection_updated(0, 1, 1);
    word.selection_updated(1, 0, 0);
    assertEquals("mit dem", word.context);
    word.typed("Au");
    assertEquals("Au", suggested);
    assertEquals("mit dem", word.context);
    word.selection_updated(2, 0, 2);
    assertEquals("", word.context);
  }

  @Test public void punctuation_stays_outside_the_replacement_range()
  {
    for (String marks : new String[] {"''", "„“", "()", "«»", "‘’"})
    {
      place_cursor(marks.charAt(0) + "Wo", "rt" + marks.charAt(1));
      assertEquals("Wort", suggested);
      assertEquals(-2, word.cursor_relative());
      assertFalse(word.is_eol());
    }
    place_cursor("'Wort", "");
    word.typed("'");
    assertEquals("", suggested);
    assertEquals("", word.get());
    word.selection_updated(6, 3, 3);
    assertEquals("Wort", suggested);
    assertEquals(-2, word.cursor_relative());
    assertFalse(word.is_eol());
  }

  @Test public void apostrophes_join_letters_across_edits_and_cursor_moves()
  {
    place_cursor("geht", "");
    word.typed("'");
    word.typed("s");
    assertEquals("geht's", suggested);
    place_cursor("geht'", "s?");
    assertEquals("geht's", suggested);
    assertEquals(-1, word.cursor_relative());
    word.remove_surrounding_text(0, 1);
    assertEquals("", suggested);
    word.typed("2");
    assertEquals("2", suggested);
  }

  @Test public void selection_and_missing_context_clear_previous_suggestions()
  {
    place_cursor("one tw", "o");
    word.selection_updated(6, 4, 7);
    assertEquals("", suggested);
    assertEquals(0, word.cursor_relative());
    word.set_current_word("other", "");
    word.set_current_word(null, null);
    assertEquals("", suggested);
  }

  @Test public void editor_offsets_count_utf16_units()
  {
    place_cursor("say ", "");
    word.typed("a\uD801\uDC00b");
    word.selection_updated(4, 8, 8);
    word.selection_updated(8, 7, 7);
    assertEquals(-1, word.cursor_relative());
    assertEquals("a\uD801\uDC00b", suggested);
    place_cursor("a'\uD801", "\uDC00b");
    assertEquals("a'\uD801\uDC00b", suggested);
    assertEquals(-2, word.cursor_relative());
    place_cursor("one\uD83D", "\uDE00two");
    assertEquals("", suggested);
    assertEquals(0, word.cursor_relative());
  }
}
