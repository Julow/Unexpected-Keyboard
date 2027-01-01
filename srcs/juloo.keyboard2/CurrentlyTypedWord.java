package juloo.keyboard2;

import android.os.Build.VERSION;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import java.util.List;

/** Keep track of the word being typed. This also tracks whether the selection
    is empty. */
public final class CurrentlyTypedWord
{
  InputConnection _ic = null;
  Handler _handler;
  Callback _callback;

  /** The currently typed word. */
  StringBuilder _w = new StringBuilder();
  /** The word before the current word if they are separated by a space or a
      hyphen, [null] otherwise. */
  String _prev_w = null;
  /** This can be disabled if the editor doesn't support looking at the text
      before the cursor. */
  boolean _enabled = false;
  /** The current word is empty while the selection is ongoing. */
  boolean _has_selection = false;
  /** Used to avoid concurrent refreshes in [delayed_refresh()]. */
  boolean _refresh_pending = false;

  /** The estimated cursor position in code points. Used to avoid expensive IPC
      calls when the typed word can be estimated locally with [typed]. When the
      cursor position gets out of sync, the text before the cursor is queried
      again to the editor. */
  int _cursor;
  /** The cursor position within the current word relative to the end of the
      word in chars. Equal to [0] when the cursor is at the end of the word. */
  int _w_cursor;

  public CurrentlyTypedWord(Handler h, Callback cb)
  {
    _handler = h;
    _callback = cb;
  }

  public String get()
  {
    return _w.toString();
  }

  /** The word before the current word in the same phrase or [null]. */
  public String previous_word()
  {
    return _has_selection ? null : _prev_w;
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

  public void started(Config conf, InputConnection ic)
  {
    _ic = ic;
    _enabled = true;
    EditorConfig e = conf.editor_config;
    _has_selection = e.initial_sel_start != e.initial_sel_end;
    _cursor = e.initial_sel_start;
    _w_cursor = 0;
    if (!_has_selection)
    {
      set_current_word(e.initial_text_before_cursor);
      _w_cursor = (e.initial_text_after_cursor == null) ? 0 :
        -append_chars(e.initial_text_after_cursor); 
    }
  }

  public void typed(String s)
  {
    if (!_enabled)
      return;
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
    _w.delete(Math.max(c - remove_before, 0), Math.max(Math.min(c + remove_after, len), 0));
    _cursor -= remove_before;
    _w_cursor -= remove_after;
    callback();
    // The removed text goes beyond the current word, for example backspace
    // after a space. The current word is now part of the previous word, which
    // is not known locally. Query the editor once it has applied the change.
    if (c - remove_before < 0 || c + remove_after > len)
      delayed_refresh();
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
    boolean word_ended = false;
    // The previous word is only tracked when typing at the end of the word.
    StringBuilder typed_word = (_w_cursor == 0) ? new StringBuilder(_w) : null;
    // Iterate over code points as that's the unit of [_cursor].
    for (int i = start; i < end;)
    {
      int c = Character.codePointAt(s, i);
      i += Character.charCount(c);
      _cursor++;
      boolean wc = is_word_char(c);
      // [i >= end] might happen when the cursor is in the middle of a
      // surrogate pair
      if (!wc && i <= end)
      {
        insert_start = i;
        word_ended = true;
      }
      if (typed_word != null)
      {
        if (wc)
          typed_word.appendCodePoint(c);
        else
        {
          word_separator_typed(typed_word, c);
          typed_word.setLength(0);
        }
      }
    }
    if (word_ended)
      _w.setLength(0);
    _w.insert(Math.max(_w.length() + _w_cursor, 0), s, insert_start, end);
  }

  /** Update [_prev_w] after a word separator is typed. Words separated by a
      space or a hyphen ("fer-ho") are in the same phrase. Other separators
      like punctuation start a new phrase. */
  void word_separator_typed(CharSequence word, int sep)
  {
    if (sep == ' ' || sep == '-' || sep == '\u00A0')
    {
      if (word.length() > 0)
        _prev_w = word.toString();
    }
    else
      _prev_w = null;
  }

  /** Index after the first word in [s] if [s] has been truncated by the
      editor, as it is then possibly incomplete. */
  static int skip_partial_word(CharSequence s, int end)
  {
    if (end < TEXT_BEFORE_CURSOR_LENGTH)
      return 0;
    for (int i = 0; i < end;)
    {
      int c = Character.codePointAt(s, i);
      if (!is_word_char(c))
        return i;
      i += Character.charCount(c);
    }
    return 0;
  }

  /** Number of characters before the cursor that are queried to find the
      current and previous words. */
  public static final int TEXT_BEFORE_CURSOR_LENGTH = 40;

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
      set_current_word("");
    else if (VERSION.SDK_INT >= 31)
      set_current_word(_ic.getSurroundingText(TEXT_BEFORE_CURSOR_LENGTH, 20,
            0));
    else
      set_current_word(_ic.getTextBeforeCursor(TEXT_BEFORE_CURSOR_LENGTH, 0));
  }

  /** Refresh the current word by immediately querying the editor. */
  void set_current_word(CharSequence text_before_cursor)
  {
    _w.setLength(0);
    _prev_w = null;
    if (text_before_cursor == null)
      return;
    int saved_cursor = _cursor;
    int len = text_before_cursor.length();
    type_chars(text_before_cursor, skip_partial_word(text_before_cursor, len),
        len);
    _cursor = saved_cursor;
    callback();
  }

  /** Like above but take the text after the cursor into account. */
  void set_current_word(SurroundingText st)
  {
    _w.setLength(0);
    _prev_w = null;
    if (st == null)
      return;
    int saved_cursor = _cursor;
    int st_sel = st.getSelectionStart();
    CharSequence st_text = st.getText();
    type_chars(st_text, skip_partial_word(st_text, st_sel), st_sel);
    _w_cursor = -append_chars(st_text, st_sel, st_text.length());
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
