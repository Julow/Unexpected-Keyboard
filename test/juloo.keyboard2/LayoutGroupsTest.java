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

  @Test public void switch_apps_and_restore_normal_layout()
  {
    groups.refresh(rules, "other", 4, true);
    assertEquals(1, groups.current(1));
    assertEquals(0, groups.next(1, 1, 4));
    assertFalse(groups.select_for_app(0));

    groups.refresh(rules, "one", 4, true);
    assertEquals(2, groups.current(1));
    assertEquals(3, groups.next(2, -1, 4));
    assertTrue(groups.select_for_app(3));
    groups.refresh(rules, "one", 4, true);
    assertEquals(3, groups.current(1));
    assertEquals(2, groups.next(3, 1, 4));

    groups.refresh(rules, "two", 4, true);
    assertEquals(1, groups.current(1));
    assertEquals(3, groups.next(1, 1, 4));
    groups.refresh(rules, "other", 4, true);
    assertEquals(1, groups.current(1));
    assertEquals(0, groups.current(3));
  }

  @Test public void single_layout_allows_manual_override()
  {
    groups.refresh(rules, "single", 4, false);
    assertEquals(2, groups.current(0));
    assertEquals(1, groups.next(2, -1, 4));
    assertTrue(groups.select_for_app(1));
    groups.refresh(rules, "single", 4, false);
    assertEquals(1, groups.current(0));
    groups.refresh(rules, "single", 4, true);
    assertEquals(2, groups.current(0));
  }

  @Test public void missing_rules_or_disabled()
  {
    groups.refresh(rules, "one", 4, true);
    groups.refresh(Collections.emptySet(), "one", 4, true);
    assertEquals(3, groups.current(3));
    assertEquals(0, groups.next(3, 1, 4));
    assertEquals(3, groups.next(0, -1, 4));
    assertFalse(groups.select_for_app(2));
    groups.refresh(rules, null, 4, true);
    assertEquals(0, groups.current(3));
    groups.refresh(rules, "one", 2, true);
    assertEquals(1, groups.current(1));
  }

  @Test public void removed_layout_adjusts_all_groups()
  {
    Set<String> updated = LayoutGroups.remove_layout(rules, 1);
    assertEquals(new HashSet<>(Arrays.asList(
        ":0", "one:1", "one:2", "two:2", "single:1")), updated);
    groups.refresh(rules, "one", 4, true);
    groups.select_for_app(3);
    groups.refresh(updated, "one", 3, true);
    assertEquals(1, groups.current(0));
  }
}
