package juloo.keyboard2;

import android.os.Build.VERSION;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import java.util.Locale;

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
  /** At most two completed words. Null disables tracking. */
  String context;
  private boolean _suppress_text;
  /** This can be disabled if the editor doesn't support looking at the text
      before the cursor. */
  boolean _enabled = false;
  /** The current word is empty while the selection is ongoing. */
  boolean _has_selection = false;
  /** Used to avoid concurrent refreshes in [delayed_refresh()]. */
  boolean _refresh_pending = false;
  /** Only keep text that was just typed into a transient editor. */
  boolean _transient_buffer;
  boolean _typed_at_end;

  /** The estimated cursor position in UTF-16 units. Used to avoid expensive IPC
      calls when the typed word can be estimated locally with [typed]. When the
      cursor position gets out of sync, the text before the cursor is queried
      again to the editor. */
  int _cursor;
  /** The cursor position within the current word relative to the end of the
      word in chars. Equal to [0] when the cursor is at the end of the word. */
  int _w_cursor;
  /** One word and the space just typed after it. RDP may have already
      cleared its buffer by the time Backspace removes the space. */
  private String _remote_word, _remote_context;

  /** Char after the current word. ['\0'] if it's the end of the input. */
  char _char_after = '\0';

  public CurrentlyTypedWord(Handler h, Callback cb)
  {
    _handler = h;
    _callback = cb;
  }

  public String get()
  {
    // Keep a possible apostrophe for the next keystroke, but never offer
    // to replace a word and its closing quote together.
    if (pending_quote())
      return "";
    return _w.toString();
  }

  private boolean pending_quote()
  {
    return _w.length() > 0 && _w.charAt(_w.length() - 1) == '\'';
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
    EditorConfig e = conf.editor_config;
    boolean resume = e.restarting_remote_field && _enabled && remote_word_at_end()
        && _w.length() <= CONTEXT_LENGTH && (_w.length() > 0 || _remote_word != null);
    _handler.removeCallbacks(delayed_refresh_run);
    _refresh_pending = false;
    _suppress_text = !e.should_show_candidates_view;
    _ic = _suppress_text ? null : ic;
    _transient_buffer = e.transient_input_buffer;
    _enabled = true;
    _has_selection = e.initial_sel_start != e.initial_sel_end;
    if (resume && !_has_selection && keep_remote_word(e.initial_sel_start))
    {
      // Only carry the word currently being edited across this restart.
      _remote_context = context;
      callback();
      return;
    }
    _cursor = e.initial_sel_start;
    if (_transient_buffer || _has_selection || _suppress_text
        || e.initial_text_before_cursor == null || e.initial_text_after_cursor == null)
      refresh_current_word();
    else
      set_current_word(e.initial_text_before_cursor, e.initial_text_after_cursor);
  }

  void finished()
  {
    _refresh_pending = false;
    _enabled = false;
    _ic = null;
    _w = new StringBuilder();
    forget_remote_space();
    context = null;
  }

  private void forget_remote_space()
  {
    _remote_word = _remote_context = null;
  }

  public void typed(String s)
  {
    // Read before commit so a delayed refresh cannot discard the first
    // letters of a new word after RDP clears its buffer.
    if (_enabled && _transient_buffer && _refresh_pending)
      refresh_current_word();
    typed(s, false);
  }

  void typed(String s, boolean suggestion_with_space)
  {
    if (!_enabled)
      return;
    _has_selection = false;
    _cursor += s.length();
    if (_suppress_text)
      return;
    forget_remote_space();
    int len = _w.length() + s.length();
    if (_transient_buffer && _w_cursor == 0 && is_eol() && len > 1 && len <= CONTEXT_LENGTH + 1
        && (suggestion_with_space || (s.equals(" ") && !pending_quote())))
    {
      _remote_word = _w.toString() + s;
      _remote_context = context;
    }
    type_chars(s);
    _typed_at_end = _w_cursor == 0 && (_w.length() > 0 || _remote_word != null
        || (context != null && !context.isEmpty()));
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
      if (remote_word_at_end() && keep_remote_word(newSelStart))
        return;
      _typed_at_end = false;
      forget_remote_space();
      // Reuse the cached word only if the editor moved from our known cursor.
      boolean known_start = oldSelStart == _cursor;
      _w_cursor += newSelStart - _cursor;
      _cursor = newSelStart;
      if (!known_start || _w_cursor < -_w.length() || _w_cursor > 0)
        refresh_current_word();
      else if (pending_quote())
      {
        update_boundaries(_w.length() + _w_cursor);
        callback();
      }
    }
  }

  boolean remote_word_at_end()
  {
    return _transient_buffer && _typed_at_end && _w_cursor == 0 && !_has_selection && !_refresh_pending;
  }

  /** RDP can restart with an empty buffer, then report a stale cursor while
      Android only holds the most recent letters. Keep the locally typed word
      when the visible text agrees, without treating a real move as a flush. */
  private boolean keep_remote_word(int position)
  {
    if (_ic == null)
      return false;
    CharSequence after = _ic.getTextAfterCursor(1, 0);
    if (after != null && after.length() > 0)
      return false;
    CharSequence before = _ic.getTextBeforeCursor(CONTEXT_LENGTH + 1, 0);
    // When the local cursor already counts only a suffix, a missing reply
    // is not evidence that the remote prefix has disappeared.
    boolean split = _cursor >= 0 && _cursor < _w.length();
    if (before == null || before.length() == 0)
    {
      if (position != 0 && !split && (before == null || after == null))
        return false;
      _cursor = 0;
      return true;
    }
    int n = before.length();
    if (after == null && (!split || n != _cursor))
      return false;
    String local = _remote_word == null ? get() : _remote_word;
    if (n > CONTEXT_LENGTH + 1 || !local.endsWith(before.toString()))
      return false;
    _cursor = n;
    return true;
  }

  /** A submitted line can be followed by new input without an editor restart. */
  void remote_line_ended()
  {
    if (!_enabled || !_transient_buffer)
      return;
    _refresh_pending = _has_selection = false;
    _cursor = 0;
    set_current_word(null, null);
  }

  public void event_sent(int code, int meta)
  {
    // Shift alone does not move the cursor. A delayed read could replace
    // the typed prefix with an older or empty remote input buffer.
    if (!_enabled || code == KeyEvent.KEYCODE_SHIFT_LEFT || code == KeyEvent.KEYCODE_SHIFT_RIGHT)
      return;
    if (code == KeyEvent.KEYCODE_ENTER && _transient_buffer)
    {
      remote_line_ended();
      return;
    }
    boolean backspace = code == KeyEvent.KEYCODE_DEL && meta == 0;
    _typed_at_end = backspace && remote_word_at_end();
    if (_typed_at_end && _remote_word != null && _w.length() == 0)
    {
      // Restore only the local prefix. The editor already received Backspace.
      _w.append(_remote_word);
      if (context != null && _remote_context != null)
        context = _remote_context;
    }
    forget_remote_space();
    if (backspace && _w.length() + _w_cursor > 0)
      remove_surrounding_text(1, 0);
    else
      delayed_refresh();
  }

  public void remove_surrounding_text(int remove_before, int remove_after)
  {
    if (!_enabled)
      return;
    int len = _w.length();
    int c = len + _w_cursor;
    if (context != null && remove_before > c)
      context = "";
    int end = Math.min(c + remove_after, len);
    _w.delete(Math.max(c - remove_before, 0), end);
    // A remote word can span more than one local input buffer.
    _cursor -= remove_before;
    if (_transient_buffer && _cursor < 0)
      _cursor = 0;
    // Only the part of the suffix that survived is still after the cursor.
    _w_cursor = end - len;
    update_boundaries(_w.length() + _w_cursor);
    callback();
  }

  void callback()
  {
    _callback.currently_typed_word(get());
  }

  void type_chars(CharSequence s, int start, int end)
  {
    int pos = _w.length() + _w_cursor;
    _w.insert(pos, s, start, end);
    update_boundaries(pos);
  }

  void type_chars(CharSequence s)
  {
    type_chars(s, 0, s.length());
  }

  /** Reuse the word boundaries used for suggestions, including committed
      completions and text restored by a cursor move. */
  private void remember(int start, int end, int separator)
  {
    if ((separator != ' ' && separator != '\t') || end - start > 32)
    {
      context = "";
      return;
    }
    String word = _w.substring(start, end);
    if (word.isEmpty())
      return;
    String previous = context.substring(context.indexOf(' ') + 1);
    context = (previous.isEmpty() ? "" : previous + " ") + word.toLowerCase(Locale.GERMAN);
  }

  /** Join letters across the cursor, including hyphens in German compounds. */
  private void update_boundaries(int pos)
  {
    int cursor = _w.length() + _w_cursor;
    // Recheck a pending joiner when its right neighbour changes.
    if (pos > 0 && is_joiner(_w.charAt(pos - 1)))
      pos--;
    int word_start = 0;
    for (int i = pos; i < _w.length();)
    {
      int c = _w.codePointAt(i);
      int next = i + Character.charCount(c);
      if (!is_word_char(i, c))
      {
        if (i >= cursor)
        {
          _char_after = _w.charAt(i);
          _w.setLength(i);
          break;
        }
        // A cursor inside a surrogate pair must not leave half a separator
        // in the replacement range.
        if (next > cursor)
          next = cursor;
        if (context != null)
          remember(word_start, i, c);
        word_start = next;
      }
      i = next;
    }
    _w_cursor = cursor - _w.length();
    _w.delete(0, word_start);
  }

  private boolean is_joiner(int c)
  {
    return c == '\'' || (c == '-' && context != null);
  }

  /** Keep a joiner between letters, or pending at the typing position. */
  private boolean is_word_char(int i, int c)
  {
    if (!is_joiner(c))
      return is_word_char(c);
    return i > 0 && Character.isLetter(_w.codePointBefore(i))
        && (i + 1 == _w.length() ? _w_cursor == 0 : Character.isLetter(_w.codePointAt(i + 1)));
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
    forget_remote_space();
    if (context != null)
      context = "";
    _typed_at_end = false;
    _w.setLength(0);
    _w_cursor = 0;
    _char_after = '\0';
    if (before != null)
    {
      if (after != null)
      {
        _w.append(after, after_start, after.length());
        _w_cursor = -_w.length();
      }
      type_chars(before, 0, before_len);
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

  /** Potential word characters before checking the neighbours of an apostrophe. */
  public static boolean is_word_char(int c)
  {
    return Character.isLetterOrDigit(c) || (c == '\'');
  }

  public static interface Callback
  {
    public void currently_typed_word(String word);
  }
}
