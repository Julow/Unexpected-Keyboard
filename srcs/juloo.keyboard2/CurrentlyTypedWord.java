package juloo.keyboard2;

import android.os.Build.VERSION;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;

/** Keep track of the word being typed. This also tracks whether the selection
    is empty. */
public final class CurrentlyTypedWord
{
  /** Read enough on each side for longer words, including compounds. */
  static final int CONTEXT_LENGTH = 64;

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
  /** Only keep text that was just typed into a transient editor. */
  boolean _transient_buffer;
  private boolean _typed_at_end;

  /** The estimated cursor position in UTF-16 units. Used to avoid expensive IPC
      calls when the typed word can be estimated locally with [typed]. When the
      cursor position gets out of sync, the text before the cursor is queried
      again to the editor. */
  int _cursor;
  /** The cursor position within the current word relative to the end of the
      word in chars. Equal to [0] when the cursor is at the end of the word. */
  int _w_cursor;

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
    _handler.removeCallbacks(delayed_refresh_run);
    _refresh_pending = false;
    EditorConfig e = conf.editor_config;
    _ic = e.should_show_candidates_view ? ic : null;
    _transient_buffer = e.transient_input_buffer;
    _enabled = true;
    _has_selection = e.initial_sel_start != e.initial_sel_end;
    _cursor = e.initial_sel_start;
    if (_has_selection || !e.should_show_candidates_view
        || e.initial_text_before_cursor == null || e.initial_text_after_cursor == null)
      refresh_current_word();
    else
      set_current_word(e.initial_text_before_cursor, e.initial_text_after_cursor);
  }

  public void typed(String s)
  {
    if (!_enabled)
      return;
    _has_selection = false;
    _cursor += s.length();
    type_chars(s);
    _typed_at_end = _w_cursor == 0 && _w.length() > 0;
    callback();
  }

  public void selection_updated(int oldSelStart, int newSelStart, int newSelEnd)
  {
    // Avoid the expensive [refresh_current_word] call when [typed] was called
    // before.
    if (!_enabled)
      return;
    boolean new_has_sel = newSelStart != newSelEnd;
    if (new_has_sel || _has_selection) // Selection was on or is now on.
    {
      _cursor = newSelStart;
      _has_selection = new_has_sel;
      refresh_current_word();
    }
    else if (newSelStart != _cursor)
    {
      // Windows App can flush its local buffer while the remote caret stays
      // at the end of the word. A real move to the start leaves text ahead.
      if (_transient_buffer && _typed_at_end && !_refresh_pending && _ic != null)
      {
        // A delayed nonzero selection can refer to an already flushed
        // buffer. Require an explicitly empty editor on both sides then.
        if (known_empty(_ic.getTextAfterCursor(1, 0)) &&
            (newSelStart == 0 || known_empty(_ic.getTextBeforeCursor(1, 0))))
        {
          _cursor = 0;
          return;
        }
      }
      _typed_at_end = false;
      // Reuse the cached word only if the editor moved from our known cursor.
      boolean known_start = oldSelStart == _cursor;
      _w_cursor += newSelStart - _cursor;
      _cursor = newSelStart;
      if (!known_start || _w_cursor < -_w.length() || _w_cursor > 0)
        refresh_current_word();
    }
  }

  private static boolean known_empty(CharSequence text)
  {
    return text != null && text.length() == 0;
  }

  public void event_sent(int code, int meta)
  {
    // Shift alone does not move the cursor. A delayed read could replace
    // the typed prefix with an older or empty remote input buffer.
    if (!_enabled || code == KeyEvent.KEYCODE_SHIFT_LEFT || code == KeyEvent.KEYCODE_SHIFT_RIGHT)
      return;
    _typed_at_end = false;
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
    int len = _w.length();
    int c = len + _w_cursor;
    int end = Math.min(c + remove_after, len);
    _w.delete(Math.max(c - remove_before, 0), end);
    // A remote word can span more than one local input buffer.
    _cursor -= remove_before;
    if (_transient_buffer && _cursor < 0)
      _cursor = 0;
    // Only the part of the suffix that survived is still after the cursor.
    _w_cursor = end - len;
    callback();
  }

  void callback()
  {
    String w = _w.toString();
    _callback.currently_typed_word(w);
  }

  /** Estimate the currently typed word after [chars] has been typed. */
  void type_chars(CharSequence s, int start, int end)
  {
    int insert_start = start;
    for (int i = start; i < end;)
    {
      int c = Character.codePointAt(s, i);
      i += Character.charCount(c);
      // [i >= end] might happen when the cursor is in the middle of a
      // surrogate pair
      if (!is_word_char(c) && i <= end)
        insert_start = i;
    }
    // Inserting a separator inside a word leaves the suffix in the editor.
    if (insert_start > start)
      _w.delete(0, _w.length() + _w_cursor);
    _w.insert(_w.length() + _w_cursor, s, insert_start, end);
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
    if (_has_selection || _ic == null)
    {
      set_current_word(null, null);
      return;
    }
    if (VERSION.SDK_INT >= 31)
    {
      SurroundingText st = _ic.getSurroundingText(CONTEXT_LENGTH, CONTEXT_LENGTH, 0);
      if (st != null)
      {
        int sel = st.getSelectionStart();
        if (sel != st.getSelectionEnd())
          set_current_word(null, null);
        else
          set_current_word(st.getText(), sel, st.getText(), sel);
        return;
      }
    }
    set_current_word(_ic.getTextBeforeCursor(CONTEXT_LENGTH, 0),
        _ic.getTextAfterCursor(CONTEXT_LENGTH, 0));
  }

  /** [before] and [after] can be null. */
  void set_current_word(CharSequence before, CharSequence after)
  {
    set_current_word(before, (before == null) ? 0 : before.length(), after, 0);
  }

  void set_current_word(CharSequence before, int before_len, CharSequence after, int after_start)
  {
    _typed_at_end = false;
    _w.setLength(0);
    _w_cursor = 0;
    _char_after = '\0';
    if (before != null)
    {
      type_chars(before, 0, before_len);
      if (after != null)
      {
        _w_cursor = -append_chars(after, after_start, after.length());
        int word_end = after_start - _w_cursor;
        if (word_end < after.length())
          _char_after = after.charAt(word_end);
      }
    }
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
