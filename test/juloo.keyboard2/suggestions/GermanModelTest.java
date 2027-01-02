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
        "mit dem\tAuto Zug Fahrrad\nauf dem\tTisch\ndem\tZug Weg\ndie einstellungen\tändern anpassen\n"
        + "#änd\tändern ändert\n#öff\töffnen\n#auß\taußerdem außer außen\nich\tändere\n")));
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

  @Test public void missing_lowercase_completion_keeps_nouns_and_respects_context()
  {
    String[] words = { "Änderung", "Änderungen", "Änderungsrate" };
    assertEquals(3, model.complete("aber bei", "änd", null, words, 3, 3));
    assertArrayEquals(new String[]{"ändern", "Änderung", "Änderungen"}, words);
    words[0] = "Änderung";
    assertEquals(3, model.complete("ich", "ände", null, words, 1, 3));
    assertArrayEquals(new String[]{"ändere", "ändern", "Änderung"}, words);
    assertEquals(1, model.complete("", "öff", null, words, 0, 3));
    assertArrayEquals(new String[]{"öffnen", null, null}, words);
    assertEquals(1, model.complete("", "ändern", null, words, 0, 3));
    assertArrayEquals(new String[]{"ändern", null, null}, words);
  }

  @Test public void keep_capitalization_and_existing_lowercase_completions()
  {
    String[] words = { "Änderung", "Änderungen", null };
    assertEquals(2, model.complete("", "Änd", null, words, 2, 3));
    assertEquals(2, model.complete("", "än", null, words, 2, 3));
    assertArrayEquals(new String[]{"Änderung", "Änderungen", null}, words);
    words[1] = "ändert";
    assertEquals(2, model.complete("", "änd", null, words, 2, 3));
    assertArrayEquals(new String[]{"Änderung", "ändert", null}, words);
  }

  @Test public void common_completion_visible_without_overwriting_an_exact_match()
  {
    String[] words = { "außen", "Außenminister", "außer" };
    assertEquals(3, model.complete("", "auß", null, words, 3, 3));
    assertArrayEquals(new String[]{"außerdem", "außen", "Außenminister"}, words);
    words[0] = "außer";
    assertEquals(2, model.complete("", "außer", null, words, 1, 3));
    assertArrayEquals(new String[]{"außer", "außerdem", null}, words);
  }
}
