package juloo.keyboard2;

import android.os.Handler;
import android.view.inputmethod.InputConnection;
import android.view.KeyEvent;

import java.util.Set;

public final class Autocapitalisation
{
  boolean _enabled = false;
  boolean _layout_enabled = true;
  boolean _should_enable_shift = false;
  boolean _should_disable_shift = false;
  boolean _should_update_caps_mode = false;

  Handler _handler;
  InputConnection _ic;
  Callback _callback;
  int _caps_mode;

  /** Keep track of the cursor to recognize cursor movements from typing. */
  int _cursor;

  private static Set<Character> additional_end_of_sentence_characters = Set.of('…');

  public Autocapitalisation(Handler h, Callback cb)
  {
    _handler = h;
    _callback = cb;
  }

  /**
   * The events are: started, typed, event sent, selection updated
   * [started] does initialisation work and must be called before any other
   * event.
   */
  public void started(Config config, InputConnection ic)
  {
    _ic = ic;
    EditorConfig ec = config.editor_config;
    _caps_mode = ec.caps_mode;
    if (!is_enabled(config))
    {
      _enabled = false;
      return;
    }
    _enabled = true;
    _should_enable_shift = ec.caps_initially_enabled;
    _should_update_caps_mode = ec.caps_initially_updated;
    callback_now(true);
  }

  /** Re-apply the shift state after layout changes and handle the
      [autocapitalisation] attribute. */
  public void layout_changed(Config config, KeyboardData l)
  {
    _layout_enabled = l.autocapitalisation;
    if (_layout_enabled)
      unpause(is_enabled(config));
    else
      pause();
  }

  public void typed(CharSequence c)
  {
    for (int i = 0; i < c.length(); i++)
      type_one_char(c.charAt(i));
    callback(false);
  }

  public void event_sent(int code, int meta)
  {
    switch (code)
    {
      case KeyEvent.KEYCODE_DEL:
        if (_cursor > 0) _cursor--;
        _should_update_caps_mode = true;
        break;
      case KeyEvent.KEYCODE_ENTER:
        _cursor++;
        break;
      // Ignore shift key events to avoid interferences when it is disabled.
      case KeyEvent.KEYCODE_SHIFT_LEFT:
        return;
      default:
        if (meta != 0)
        {
          _should_enable_shift = false;
          _should_update_caps_mode = false;
          return;
        }
        break;
    }
    callback(true);
  }

  public void stop()
  {
    _should_enable_shift = false;
    _should_update_caps_mode = false;
    callback_now(true);
  }

  /** Pause auto capitalisation until [unpause()] is called. */
  public boolean pause()
  {
    boolean was_enabled = _enabled;
    stop();
    _enabled = false;
    return was_enabled;
  }

  /** Continue auto capitalisation after [pause()] was called. Argument is the
      output of [pause()]. */
  public void unpause(boolean was_enabled)
  {
    _enabled = was_enabled;
    _should_update_caps_mode = true;
    callback_now(true);
  }

  public static interface Callback
  {
    public void update_shift_state(boolean should_enable, boolean should_disable);
  }

  /** Returns [true] if shift might be disabled. */
  public void selection_updated(int old_cursor, int new_cursor)
  {
    if (new_cursor == _cursor) // Just typing
      return;
    if (new_cursor == 0 && _ic != null)
    {
      // Detect whether the input box has been cleared
      CharSequence t = _ic.getTextAfterCursor(1, 0);
      if (t != null && t.equals(""))
        _should_update_caps_mode = true;
    }
    _cursor = new_cursor;
    _should_enable_shift = false;
    callback(true);
  }

  Runnable delayed_callback = new Runnable()
  {
    public void run()
    {
      if (_should_update_caps_mode && _ic != null)
      {
        _should_enable_shift = _enabled && ((_ic.getCursorCapsMode(_caps_mode) != 0)
            || ends_sentence_with_additional_characters());
        _should_update_caps_mode = false;
      }
      _callback.update_shift_state(_should_enable_shift, _should_disable_shift);
    }
  };

  boolean is_enabled(Config config)
  {
    return _layout_enabled && config.autocapitalisation
      && config.editor_config.caps_mode != 0;
  }

  /** Update the shift state if [_should_update_caps_mode] is true, then call
      [_callback.update_shift_state]. This is done after a short delay to wait
      for the editor to handle the events, as this might be called before the
      corresponding event is sent. */
  void callback(boolean might_disable)
  {
    _should_disable_shift = might_disable;
    // The callback must be delayed because [getCursorCapsMode] would sometimes
    // be called before the editor finished handling the previous event.
    _handler.postDelayed(delayed_callback, 50);
  }

  /** Like [callback] but runs immediately. */
  void callback_now(boolean might_disable)
  {
    _should_disable_shift = might_disable;
    delayed_callback.run();
  }

  void type_one_char(char c)
  {
    _cursor++;
    if (is_trigger_character(c))
      _should_update_caps_mode = true;
    else
      _should_enable_shift = false;
  }

  boolean is_trigger_character(char c)
  {
    switch (c)
    {
      case ' ':
        return true;
      default:
        return false;
    }
  }

  /** Android's [InputConnection.getCursorCapsMode()] only recognizes simple punctuation as end
   *  of sentence.
   */
  boolean ends_sentence_with_additional_characters()
  {
    CharSequence before = _ic.getTextBeforeCursor(20, 0);
    if (before == null) {
      return false;
    }
    int i = before.length();
    while (i > 0 && (Character.isWhitespace(before.charAt(i - 1)))) {
      i--;
    }
    return i > 0 && additional_end_of_sentence_characters.contains(before.charAt(i - 1));
  }
}
