package juloo.keyboard2;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.suggestions.Autocorrect;
import org.junit.Test;
import static org.junit.Assert.*;

public class AutocorrectTest
{
  public AutocorrectTest() {}

  static final float EPS = 0.001f;

  @Test
  public void cost()
  {
    Autocorrect.Confusions none = Autocorrect.Confusions.EMPTY;
    assertEquals(0.f, Autocorrect.cost("hello", "Hello", none), EPS);
    assertEquals(0.5f, Autocorrect.cost("helo", "hello", none), EPS);
    assertEquals(0.5f, Autocorrect.cost("helllo", "hello", none), EPS);
    assertEquals(1.f, Autocorrect.cost("hllo", "hello", none), EPS);
    assertEquals(0.5f, Autocorrect.cost("teh", "the", none), EPS);
    assertEquals(0.25f, Autocorrect.cost("dont", "don't", none), EPS);
    assertEquals(0.25f, Autocorrect.cost("cafe", "café", none), EPS);
    assertEquals(4.f, Autocorrect.cost("hel", "helping", none), EPS);
    Autocorrect.Confusions ao = Autocorrect.Confusions.parse("a>o");
    assertEquals(0.25f, Autocorrect.cost("cat", "cot", ao), EPS);
    assertEquals(1.f, Autocorrect.cost("cot", "cat", ao), EPS);
    assertEquals(1.3f, Autocorrect.cost("bat", "cat", ao), EPS);
  }

  @Test
  public void confusions_parse()
  {
    Autocorrect.Confusions c = Autocorrect.Confusions.parse("a>o, e=i ;uy");
    assertTrue(c.confused('a', 'o'));
    assertFalse(c.confused('o', 'a'));
    assertTrue(c.confused('e', 'i'));
    assertTrue(c.confused('I', 'E'));
    assertTrue(c.confused('u', 'y'));
    assertTrue(Autocorrect.Confusions.parse("").is_empty());
    assertTrue(Autocorrect.Confusions.parse(null).is_empty());
  }

  @Test
  public void within_limit()
  {
    assertFalse(Autocorrect.within_limit(1.f, 3, 30));
    assertTrue(Autocorrect.within_limit(0.25f, 3, 30));
    assertTrue(Autocorrect.within_limit(1.f, 4, 30));
    assertFalse(Autocorrect.within_limit(2.f, 5, 30));
    assertTrue(Autocorrect.within_limit(1.f, 3, 34));
  }

  @Test
  public void confusion_variants()
  {
    Autocorrect.Confusions c = Autocorrect.Confusions.parse("a>o");
    List<String> v = Autocorrect.confusion_variants("banana", c, 2, 64);
    assertTrue(v.contains("bonana"));
    assertTrue(v.contains("bonono") == false);
    assertTrue(v.contains("banono"));
    assertFalse(v.contains("banana"));
    assertEquals(3, Autocorrect.confusion_variants("banana", c, 1, 64).size());
  }

  static Autocorrect.Lookup words(String... ws)
  {
    final Map<String, Integer> m = new HashMap<String, Integer>();
    for (String w : ws)
    {
      int i = w.indexOf(':');
      m.put(w.substring(0, i), Integer.parseInt(w.substring(i + 1)));
    }
    return new Autocorrect.Lookup() {
      public int score(String w)
      {
        Integer f = m.get(w);
        if (f == null)
          f = m.get(w.toUpperCase());
        return (f == null) ? -1 : f;
      }
      public String form(String w)
      {
        return m.containsKey(w) ? w : w.toUpperCase();
      }
    };
  }

  static String split_text(String w, Autocorrect.Lookup l)
  {
    Autocorrect.Split s = Autocorrect.split(w, l, 3);
    return (s == null) ? null : s.text;
  }

  @Test
  public void split()
  {
    Autocorrect.Lookup l = words("at:14", "the:15", "a:15", "b:3", "hello:12",
        "world:12", "of:15", "is:15", "this:15", "thi:1", "s:2", "I:15",
        "am:14", "char:10", "ctr:1", "go:15", "oh:13", "keyboard:5",
        "layout:6", "so:15", "ms:3");
    assertEquals("at the", split_text("atthe", l));
    assertEquals("hello world", split_text("helloworld", l));
    assertEquals("of a", split_text("ofa", l));
    assertEquals("this is a", split_text("thisisa", l));
    assertEquals("I am", split_text("iam", l));
    assertEquals("keyboard layout", split_text("keyboardlayout", l));
    assertNull(split_text("thisisatthe", l));
    assertNull(split_text("ofb", l));
    assertNull(split_text("hello", l));
    assertNull(split_text("xyz", l));
    assertNull(split_text("charactr", l));
    assertNull(split_text("soms", l));
    Autocorrect.Split s = Autocorrect.split("atthe", l, 3);
    assertEquals(2, s.words);
    assertEquals(1.f, s.cost(), EPS);
  }

  static Autocorrect.KeyPositions qwerty()
  {
    Autocorrect.KeyPositions k = new Autocorrect.KeyPositions();
    String[] rows = { "qwertyuiop", "asdfghjkl", "zxcvbnm" };
    for (int r = 0; r < rows.length; r++)
      for (int c = 0; c < rows[r].length(); c++)
        k.add(rows[r].charAt(c), c + r * 0.5f + 0.5f, r + 0.5f);
    return k;
  }

  @Test
  public void adjacent_keys()
  {
    Autocorrect.KeyPositions k = qwerty();
    assertTrue(k.adjacent('g', 'h'));
    assertTrue(k.adjacent('g', 't'));
    assertTrue(k.adjacent('G', 'b'));
    assertFalse(k.adjacent('g', 'k'));
    assertFalse(k.adjacent('q', 'p'));
    assertEquals(26, k.letters().length());
    Autocorrect.Confusions none = Autocorrect.Confusions.EMPTY;
    assertEquals(0.6f, Autocorrect.cost("hellp", "hello", none, k), EPS);
    assertEquals(1.f, Autocorrect.cost("hellq", "hello", none, k), EPS);
    // Changing the first letter costs more.
    assertEquals(0.9f, Autocorrect.cost("jello", "hello", none, k), EPS);
    assertEquals(0.5f, Autocorrect.cost("soem", "some", none, k), EPS);
  }

  @Test
  public void edits()
  {
    List<String> e = Autocorrect.edits("soem", "abcdefghijklmnopqrstuvwxyz");
    assertTrue(e.contains("some"));
    assertTrue(e.contains("seem"));
    assertTrue(Autocorrect.edits("charactr", "abcdefghijklmnopqrstuvwxyz").contains("character"));
    assertTrue(Autocorrect.edits("helllo", "abc").contains("hello"));
    assertFalse(e.contains("soem"));
  }

  @Test
  public void edits_likely_first()
  {
    String abc = "abcdefghijklmnopqrstuvwxyz";
    Autocorrect.Confusions conf = Autocorrect.Confusions.parse("a>o");
    List<String> e = Autocorrect.edits("helo", abc, conf, null);
    // Doubled letter and swap come before an unrelated insertion.
    assertTrue(e.indexOf("hello") < e.indexOf("hxelo"));
    assertTrue(e.indexOf("hleo") < e.indexOf("hxelo"));
    List<String> c = Autocorrect.edits("cat", abc, conf, null);
    assertTrue(c.indexOf("cot") < c.indexOf("cxt"));
    // Same edits as without ordering.
    assertEquals(new java.util.HashSet<String>(Autocorrect.edits("helo", abc)),
        new java.util.HashSet<String>(e));
  }

  @Test
  public void all_caps()
  {
    assertTrue(Autocorrect.is_all_caps("IMA"));
    assertTrue(Autocorrect.is_all_caps("NASA"));
    assertFalse(Autocorrect.is_all_caps("I"));
    assertFalse(Autocorrect.is_all_caps("Ima"));
    assertFalse(Autocorrect.is_all_caps("ima"));
    assertFalse(Autocorrect.is_all_caps("42"));
  }

  @Test
  public void rank()
  {
    // A common word one edit away beats a rare word that is closer.
    assertTrue(Autocorrect.rank(1.f, 15) < Autocorrect.rank(0.6f, 7));
    // Splitting into common words beats a rare close word.
    assertTrue(Autocorrect.rank(1.f, 14) < Autocorrect.rank(1.f, 5));
  }
}
