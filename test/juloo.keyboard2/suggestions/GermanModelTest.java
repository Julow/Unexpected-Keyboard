package juloo.keyboard2.suggestions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import org.junit.Test;
import static org.junit.Assert.*;

public class GermanModelTest
{
  private final GermanModel model;

  public GermanModelTest() throws IOException
  {
    model = new GermanModel(new BufferedReader(new StringReader(
        "mit dem\tAuto Zug Fahrrad\nauf dem\tTisch\ndem\tZug Weg\ndie einstellungen\tändern anpassen\n")));
  }

  @Test public void two_words_then_one_word_then_dictionary()
  {
    String[] words = new String[3];
    assertEquals(3, model.complete("mit dem", "", null, words, 0, 3));
    assertArrayEquals(new String[]{"Auto", "Zug", "Fahrrad"}, words);
    assertEquals(3, model.complete("auf dem", "", null, words, 0, 3));
    assertArrayEquals(new String[]{"Tisch", "Zug", "Weg"}, words);
    words[0] = "Zucker";
    assertEquals(2, model.complete("mit dem", "Zu", null, words, 1, 3));
    assertArrayEquals(new String[]{"Zug", "Zucker", null}, words);
  }

  @Test public void respect_accents_and_never_displace_an_exact_match()
  {
    String[] words = { "andere", "Ende", null };
    assertEquals(1, model.complete("die einstellungen", "ände", null, words, 2, 3));
    assertArrayEquals(new String[]{"ändern", null, null}, words);
    words[0] = "an";
    assertEquals(2, model.complete("die einstellungen", "an", null, words, 1, 3));
    assertArrayEquals(new String[]{"an", "anpassen", null}, words);
  }

  @Test public void unknown_history_keeps_original_order()
  {
    String[] words = { "Ende", "andere", null };
    assertEquals(2, model.complete("unbekannt", "ande", null, words, 2, 3));
    assertArrayEquals(new String[]{"Ende", "andere", null}, words);
  }
}
