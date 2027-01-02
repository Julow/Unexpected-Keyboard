package juloo.keyboard2;

import org.junit.Test;
import static org.junit.Assert.*;

public class WordContextTest
{
  private final CurrentlyTypedWord word = new CurrentlyTypedWord(null, text -> {});

  @Test public void remember_completed_words_not_the_unfinished_prefix()
  {
    word._enabled = true;
    word.context = "";
    word.typed("Ich fahre m");
    word.typed("it");
    word.typed(" ");
    word.typed("dem ");
    assertEquals("mit dem", word.context);
    assertEquals("", word.get());
    word.typed("Z");
    assertEquals("mit dem", word.context);
    assertEquals("Z", word.get());
    word.typed("ug. ");
    assertEquals("", word.context);
  }

  @Test public void rebuild_context_on_navigation_and_drop_it_on_selection()
  {
    word.context = "";
    word.set_current_word("mit dem Au", "to nach Hause");
    assertEquals("mit dem", word.context);
    assertEquals("Auto", word.get());
    word.set_current_word("auf dem ", "");
    assertEquals("auf dem", word.context);
    word.set_current_word(null, null);
    assertEquals("", word.context);
  }

  @Test public void no_context_by_default()
  {
    word.set_current_word("mit dem ", "");
    assertNull(word.context);
  }
}
