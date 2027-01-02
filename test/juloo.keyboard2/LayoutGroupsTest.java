package juloo.keyboard2;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class LayoutGroupsTest
{
  private final LayoutGroups groups = new LayoutGroups();
  private final Set<String> rules = new HashSet<>(Arrays.asList(
      ":0", ":1", "one:2", "one:3", "two:1", "two:3", "single:2"));

  private void open(String app)
  {
    groups.refresh(rules, app, 4, true);
  }

  @Test public void transferable_keys_distinguish_rules_from_remembered_layouts()
  {
    assertTrue(LayoutGroups.valid_assignment_key(LayoutGroups.DEFAULT, false));
    assertTrue(LayoutGroups.valid_assignment_key("org.example.client", false));
    assertFalse(LayoutGroups.valid_assignment_key("org.example.client", true));
    for (boolean wide : new boolean[]{ false, true })
    {
      groups.refresh(rules, "org.example.client", 4, wide);
      assertTrue(groups.select_for_app(1));
    }
    assertEquals(2, groups.selections().size());
    for (String entry : groups.selections())
    {
      String key = entry.substring(0, entry.lastIndexOf(':'));
      assertTrue(LayoutGroups.valid_assignment_key(key, true));
      assertFalse(LayoutGroups.valid_assignment_key(key, false));
    }
    for (String key : new String[]{ ":wide", "org.example:wide:narrow", "my app", "app:other" })
    {
      assertFalse(LayoutGroups.valid_assignment_key(key, false));
      assertFalse(LayoutGroups.valid_assignment_key(key, true));
    }
  }

  @Test public void switch_apps_and_restore_normal_layout()
  {
    open(null);
    assertEquals(1, groups.current(1));
    assertEquals(0, groups.next(1, 1, 4));
    assertFalse(groups.select_for_app(0));

    open("one");
    assertEquals(2, groups.current(1));
    assertEquals(3, groups.next(2, -1, 4));
    assertTrue(groups.select_for_app(3));
    open("one");
    assertEquals(3, groups.current(1));
    assertEquals(2, groups.next(3, 1, 4));

    open("two");
    assertEquals(1, groups.current(1));
    assertEquals(3, groups.next(1, 1, 4));
    assertTrue(groups.select_for_app(3));
    open("one");
    assertEquals(3, groups.current(1));
    assertTrue(groups.select_for_app(2));
    open("two");
    assertEquals(3, groups.current(1));
    open("one");
    assertEquals(2, groups.current(1));
    open("other");
    assertEquals(1, groups.current(1));
    assertEquals(0, groups.current(3));
  }

  @Test public void stale_selections_cannot_escape_a_group_or_the_layout_list()
  {
    groups.refresh(Collections.emptySet(), "one", 4, true);
    groups.select_for_app(0);
    open("one");
    assertEquals(2, groups.current(1));
    open("single");
    groups.select_for_app(3);
    groups.refresh(rules, "single", 3, true);
    assertEquals(2, groups.current(0));
  }

  @Test public void apps_sharing_the_default_remember_independent_choices_after_restart()
  {
    open("chat");
    assertTrue(groups.select_for_app(1));
    open("mail");
    assertEquals(0, groups.current(0));
    assertTrue(groups.select_for_app(0));

    LayoutGroups restarted = new LayoutGroups();
    restarted.refresh(rules, "chat", 4, true, groups.selections());
    assertEquals(1, restarted.current(0));
    restarted.refresh(rules, "mail", 4, true, groups.selections());
    assertEquals(0, restarted.current(1));
  }

  @Test public void single_layout_allows_manual_override()
  {
    groups.refresh(rules, "single", 4, false);
    assertEquals(2, groups.current(0));
    assertEquals(1, groups.next(2, -1, 4));
    assertTrue(groups.select_for_app(1));
    groups.refresh(rules, "single", 4, false);
    assertEquals(1, groups.current(0));
    open("single");
    assertEquals(2, groups.current(0));
    assertTrue(groups.select_for_app(3));
    open("two");
    groups.refresh(rules, "single", 4, false);
    assertEquals(1, groups.current(0));
    open("single");
    assertEquals(3, groups.current(0));
  }

  @Test public void missing_rules_or_disabled()
  {
    groups.refresh(Collections.emptySet(), "one", 4, true);
    assertTrue(groups.select_for_app(2));
    groups.refresh(Collections.emptySet(), "two", 4, true);
    assertEquals(3, groups.current(3));
    groups.refresh(Collections.emptySet(), "one", 4, true);
    assertEquals(2, groups.current(3));
    groups.refresh(Collections.emptySet(), null, 4, true, Collections.emptySet());
    assertEquals(3, groups.current(3));
    assertEquals(0, groups.next(3, 1, 4));
    assertEquals(3, groups.next(0, -1, 4));
    assertFalse(groups.select_for_app(2));
    open(null);
    assertEquals(0, groups.current(3));
    groups.refresh(rules, "one", 2, true);
    assertEquals(1, groups.current(1));
  }

  @Test public void removed_layout_adjusts_all_groups()
  {
    Set<String> updated = LayoutGroups.remove_layout(rules, 1);
    assertEquals(new HashSet<>(Arrays.asList(
        ":0", "one:1", "one:2", "two:2", "single:1")), updated);
    open("one");
    groups.select_for_app(3);
    groups.refresh(updated, "one", 3, true, LayoutGroups.remove_layout(groups.selections(), 1));
    assertEquals(2, groups.current(0));
    groups.refresh(LayoutGroups.remove_layout(updated, 2), "one", 2, true,
        LayoutGroups.remove_layout(groups.selections(), 2));
    assertEquals(1, groups.current(0));
  }

  @Test public void changing_a_rule_only_resets_affected_apps()
  {
    open("chat");
    groups.select_for_app(1);
    open("one");
    groups.select_for_app(3);
    Set<String> saved = groups.selections();
    groups.refresh(rules, "one", 4, true, LayoutGroups.reset_rule(saved, "", rules));
    assertEquals(3, groups.current(0));
    open("chat");
    assertEquals(0, groups.current(0));
    groups.refresh(rules, "one", 4, true, LayoutGroups.reset_rule(saved, "one", rules));
    assertEquals(2, groups.current(0));
    open("chat");
    assertEquals(1, groups.current(0));
  }
}
