package juloo.keyboard2;

import android.os.Build.VERSION;
import android.os.Handler;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import androidx.annotation.RequiresApi;

/** Keep track of the word being typed. This also tracks whether the selection
    is empty. */
public final class CurrentlyTypedWord
{
  InputConnection _ic = null;
  Handler _handler;
  Callback _callback;

  /** The currently typed word. */
  StringBuilder _w = new StringBuilder();
  /** This can be disabled if the editor doesn't support looking at the text
      before the cursor. */
  boolean _enabled = false;
  /** The current word is empty while the selection is ongoing. */
  boolean _has_selection = false;
  /** Used to avoid concurrent refreshes in [delayed_refresh()]. */
  boolean _refresh_pending = false;

  /** The estimated cursor position in UTF-16 units. Used to avoid expensive IPC
      calls when the typed word can be estimated locally with [typed]. When the
      cursor position gets out of sync, the text before the cursor is queried
      again to the editor. */
  int _cursor;
  /** The cursor position within the current word relative to the end of the
      word in chars. Equal to [0] when the cursor is at the end of the word. */
  int _w_cursor;
  /** Exact suggestion including the space we added, until the next edit. */
  String _spaced_suggestion;

  /** Char after the current word. ['\0'] if it's the end of the input. */
  char _char_after = '\0';

  public CurrentlyTypedWord(Handler h, Callback cb)
  {
    _handler = h;
    _callback = cb;
  }

  public String get()
  {
    return _w.toString();
  }

  public boolean is_selection_not_empty()
  {
    return _has_selection;
  }

  /** The cursor position relative to the end of the word. */
  public int cursor_relative()
  {
    return _w_cursor;
  }

  /** Whether the current word is followed by the end of the line. */
  public boolean is_eol()
  {
    switch (_char_after)
    {
      case '\0':
      case '\n': return true;
      default: return false;
    }
  }

  public void started(Config conf, InputConnection ic)
  {
    _ic = ic;
    _spaced_suggestion = null;
    _enabled = true;
    EditorConfig e = conf.editor_config;
    _has_selection = e.initial_sel_start != e.initial_sel_end;
    _cursor = e.initial_sel_start;
    _w_cursor = 0;
    if (!_has_selection)
      set_current_word(e.initial_text_before_cursor, e.initial_text_after_cursor);
  }

  public void typed(String s)
  {
    typed(s, false);
  }

  void typed(String s, boolean suggestion_with_space)
  {
    if (!_enabled)
      return;
    _spaced_suggestion = suggestion_with_space ? s : null;
    _has_selection = false;
    type_chars(s);
    callback();
  }

  public void selection_updated(int oldSelStart, int newSelStart, int newSelEnd)
  {
    // Avoid the expensive [refresh_current_word] call when [typed] was called
    // before.
    if (!_enabled)
      return;
    boolean new_has_sel = newSelStart != newSelEnd;
    if (new_has_sel || newSelStart != _cursor)
      _spaced_suggestion = null;
    if (new_has_sel || _has_selection) // Selection was on or is now on.
    {
      _cursor = newSelStart;
      _has_selection = new_has_sel;
      refresh_current_word();
    }
    else if (newSelStart != _cursor)
    {
      _cursor = newSelStart;
      _w_cursor += newSelStart - oldSelStart;
      if (_w_cursor < -_w.length() || _w_cursor > 0)
        refresh_current_word();
    }
  }

  public void event_sent(int code, int meta)
  {
    if (!_enabled)
      return;
    if (code != KeyEvent.KEYCODE_SHIFT_LEFT && code != KeyEvent.KEYCODE_SHIFT_RIGHT)
      _spaced_suggestion = null;
    switch (code)
    {
      case KeyEvent.KEYCODE_DEL:
        if (meta == 0 && _w.length() + _w_cursor > 0)
          remove_surrounding_text(1, 0);
        else
          delayed_refresh();
        break;
      default:
        delayed_refresh();
        break;
    }
  }

  public void remove_surrounding_text(int remove_before, int remove_after)
  {
    if (!_enabled)
      return;
    _spaced_suggestion = null;
    int len = _w.length();
    int c = len + _w_cursor;
    _w.delete(Math.max(c - remove_before, 0), Math.max(Math.min(c + remove_after, len), 0));
    _cursor -= remove_before;
    _w_cursor -= remove_after;
    callback();
  }

  /** Editor callbacks can arrive late. Verify the text and selection before
      deleting even a single character. */
  boolean has_suggestion_space(InputConnection conn)
  {
    String expected = _spaced_suggestion;
    if (expected == null || conn != _ic || _has_selection)
      return false;
    if (VERSION.SDK_INT >= 31)
    {
      SurroundingText st = conn.getSurroundingText(expected.length(), 0, 0);
      if (st != null)
      {
        int cursor = st.getSelectionStart();
        return cursor == st.getSelectionEnd() && cursor >= expected.length()
            && (st.getOffset() < 0 || st.getOffset() + cursor == _cursor)
            && TextUtils.regionMatches(st.getText(), cursor - expected.length(),
                expected, 0, expected.length());
      }
    }
    CharSequence before = conn.getTextBeforeCursor(expected.length(), 0);
    return before != null && expected.contentEquals(before)
        && TextUtils.isEmpty(conn.getSelectedText(0));
  }

  void callback()
  {
    String w = _w.toString();
    _callback.currently_typed_word(w);
  }

  /** Estimate the currently typed word after [chars] has been typed. */
  void type_chars(CharSequence s, int start, int end)
  {
    int insert_start = 0;
    // Editor selection offsets count UTF-16 units, even for non-BMP letters.
    _cursor += end - start;
    for (int i = start; i < end;)
    {
      int c = Character.codePointAt(s, i);
      i += Character.charCount(c);
      // [i >= end] might happen when the cursor is in the middle of a
      // surrogate pair
      if (!is_word_char(c) && i <= end)
        insert_start = i;
    }
    if (insert_start > 0)
      _w.setLength(0);
    _w.insert(Math.max(_w.length() + _w_cursor, 0), s, insert_start, end);
  }

  void type_chars(CharSequence s)
  {
    type_chars(s, 0, s.length());
  }

  /** Append chars to the current word without moving the cursor. Return the
      number of characters that were added in the current word. */
  int append_chars(CharSequence s, int start, int end)
  {
    int i = start;
    while (i < end)
    {
      int c = Character.codePointAt(s, i);
      if (!is_word_char(c))
        break;
      _w.appendCodePoint(c);
      i += Character.charCount(c);
    }
    return i - start;
  }

  int append_chars(CharSequence s)
  {
    return append_chars(s, 0, s.length());
  }

  /** Refresh the current word by immediately querying the editor. */
  void refresh_current_word()
  {
    Logs.debug("Refresh current word");
    _refresh_pending = false;
    _w_cursor = 0;
    if (_has_selection)
      set_current_word(null, null);
    else if (VERSION.SDK_INT >= 31)
      set_current_word(_ic.getSurroundingText(20, 20, 0));
    else
      set_current_word(_ic.getTextBeforeCursor(20, 0),
          _ic.getTextAfterCursor(20, 0));
  }

  /** [before] and [after] can be null. */
  void set_current_word(CharSequence before, CharSequence after)
  {
    set_current_word(before, (before == null) ? 0 : before.length(), after, 0);
  }

  @RequiresApi(31)
  void set_current_word(SurroundingText st)
  {
    if (st == null)
    {
      set_current_word(null, 0, null, 0);
      return;
    }
    CharSequence text = st.getText();
    int sel = st.getSelectionStart();
    set_current_word(text, sel, text, sel);
  }

  void set_current_word(CharSequence before, int before_len, CharSequence after, int after_start)
  {
    _w.setLength(0);
    _w_cursor = 0;
    _char_after = '\0';
    if (before == null)
      return;
    int saved_cursor = _cursor;
    type_chars(before, 0, before_len);
    if (after != null && after_start < after.length())
    {
      _w_cursor = -append_chars(after, after_start, after.length());
      _char_after = after.charAt(after_start);
    }
    _cursor = saved_cursor;
    callback();
  }

  /** Wait some time to let the editor finishes reacting to changes and call
      [refresh_current_word]. */
  void delayed_refresh()
  {
    _refresh_pending = true;
    _handler.postDelayed(delayed_refresh_run, 50);
  }

  Runnable delayed_refresh_run = new Runnable()
  {
    public void run()
    {
      if (_refresh_pending)
        refresh_current_word();
    }
  };

  /** A word is the longest consecutive sequence for which [is_word_char]
      returns [true]. */
  public static boolean is_word_char(int c)
  {
    return Character.isLetterOrDigit(c) || (c == '\'');
  }

  public static interface Callback
  {
    public void currently_typed_word(String word);
  }
}
