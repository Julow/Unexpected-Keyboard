package juloo.keyboard2.suggestions;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import org.junit.Test;
import static org.junit.Assert.*;

public class PersonalDictionaryTest
{
  @Test public void reject_entire_password_like_tokens()
  {
    for (String token : new String[]{"Sommer2027", "2027Sommer", "Schnee!", "ab_CD",
        "Qxzbtr", "uNtErWeGs", "abcdEEEE", "aaaaaaaa", "a@b", "123456", "-Auto",
        "Auto-", "Auto--Haus", "Auto_Haus", "Auto-123", "Auto-XyZ", "Auto-!Haus", "SommerHaus"})
      assertFalse(token, PersonalDictionary.ordinary_word(token));
  }

  @Test public void accept_ordinary_german_spelling()
  {
    for (String word : new String[]{"Tastaturlayouts", "Größe", "übermorgen",
        "Straße", "Wärmepumpe", "Strumpf", "Zauberwald", "Auto-Haus", "E-Mail",
        "RDP-App", "USB-C-Kabel", "test-zeichen", "Sommerhaus"})
      assertTrue(word, PersonalDictionary.ordinary_word(word));
  }

  @Test public void accept_confirmed_words_and_lowercase_histories()
  {
    assertTrue(PersonalDictionary.valid_entries(Collections.emptyMap()));
    Map<String, Integer> entries = new TreeMap<>();
    entries.put(":Straße", 2);
    entries.put("die:Wärmepumpe", 255);
    entries.put("usb-c-kabel und:E-Mail", 3);
    entries.put("e-mail rdp-app:Auto-Haus", 4);
    assertTrue(PersonalDictionary.valid_entries(entries));
  }

  @Test public void reject_invalid_or_sensitive_entries()
  {
    assertFalse(PersonalDictionary.valid_entries(null));
    for (String key : new String[]{null, "", "Haus", ":", "mein:", "mein::Haus", "mein:Auto Haus",
        "Mein:Haus", "ich  bin:hier", "ich bin im:Haus", " ich:bin", "ich :bin", "ich bin:hier!",
        "e--mail:Haus", "RDP-App:Haus", ":rdp-App", ":Sommer2027", ":Passwort",
        "mein kennwort:heute", "passcode ist:hier", ":abcdefghijklmnopqrstuvwxyzabcdefg"})
      assertFalse(key, PersonalDictionary.valid_entries(Collections.singletonMap(key, 2)));
    for (Integer count : new Integer[]{null, -1, 0, 1, 256})
      assertFalse(PersonalDictionary.valid_entries(Collections.singletonMap(":Haus", count)));
  }

  @Test public void import_keeps_maximum_and_can_be_repeated()
  {
    Map<String, Integer> local = new TreeMap<>();
    local.put(":Haus", 20);
    local.put("mein:Haus", 3);
    Map<String, Integer> incoming = new TreeMap<>();
    incoming.put(":Haus", 10);
    incoming.put("mein:Haus", 5);
    incoming.put("das ist:mein", 2);
    Map<String, Integer> changes = PersonalDictionary.import_changes(local, incoming);
    assertEquals(2, changes.size());
    assertFalse(changes.containsKey(":Haus"));
    assertEquals(Integer.valueOf(5), changes.get("mein:Haus"));
    assertEquals(Integer.valueOf(2), changes.get("das ist:mein"));
    assertEquals(Integer.valueOf(3), local.get("mein:Haus"));
    local.putAll(changes);
    assertTrue(PersonalDictionary.import_changes(local, incoming).isEmpty());
    incoming.put(":Auto", 10);
    incoming.put("mein:Passwort", 2);
    assertNull(PersonalDictionary.import_changes(local, incoming));
    assertFalse(local.containsKey(":Auto"));
  }

  @Test public void full_dictionary_allows_updates_but_never_evicts_on_import()
  {
    Map<String, Integer> full = new TreeMap<>();
    for (int i = 0; i < PersonalDictionary.CAPACITY; i++)
      full.put(":Baum" + (char)('a' + i / (26 * 26)) + (char)('a' + i / 26 % 26)
          + (char)('a' + i % 26), 2);
    assertTrue(PersonalDictionary.valid_entries(full));
    Map<String, Integer> update = Collections.singletonMap(":Baumaaa", 3);
    assertEquals(update, PersonalDictionary.import_changes(full, update));
    assertNull(PersonalDictionary.import_changes(full, Collections.singletonMap(":Haus", 2)));
    assertEquals(PersonalDictionary.CAPACITY, full.size());
    full.put(":Haus", 2);
    assertFalse(PersonalDictionary.valid_entries(full));
  }

  @Test public void change_complete_words_in_all_positions()
  {
    assertEquals(":Sonne", PersonalDictionary.revise(":Sone", "Sone", "Sonne"));
    assertEquals("die:Sonne", PersonalDictionary.revise("die:Sone", "Sone", "Sonne"));
    assertEquals("sonne und:Sonne", PersonalDictionary.revise("sone und:Sone", "Sone", "Sonne"));
    assertEquals("die sonne:scheint", PersonalDictionary.revise("die sone:scheint", "Sone", "Sonne"));
    assertNull(PersonalDictionary.revise("die sone:scheint", "Sone", null));
    assertEquals("haus:Auto-Haus", PersonalDictionary.revise("haus:Auto-Haus", "Auto", null));
    assertEquals(":Hausboot", PersonalDictionary.revise(":Hausboot", "Haus", null));
  }
}
