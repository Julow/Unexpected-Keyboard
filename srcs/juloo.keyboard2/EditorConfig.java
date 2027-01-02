package juloo.keyboard2;

import android.content.res.Resources;
import android.os.Build.VERSION;
import android.text.InputType;
import android.text.TextUtils;
import android.view.inputmethod.EditorInfo;
import java.util.regex.Pattern;
import juloo.keyboard2.suggestions.CandidatesView;

public final class EditorConfig
{
  /** Key that replaces the "ACTION" key. Might be [null] to remove that key. */
  public KeyValue action_key_replacement = null;
  /** Key that replaces the "ENTER" key. Might be [null] to not replace the
      enter key. */
  public KeyValue enter_key_replacement = null;
  public String packageName;
  public int actionId;
  /** Whether selection mode turns on automatically when text is selected. */
  public boolean selection_mode_enabled = true;
  /** Whether the numeric layout should be shown by default. */
  public boolean numeric_layout = false;
  /** Workaround some apps which answers to [getExtractedText] but do not react
      to [setSelection] while returning [true]. */
  public boolean should_move_cursor_force_fallback = false;
  /** Whether to insert the clipboard text with [commitText] instead of the
      [performContextMenuAction] action. */
  public boolean should_paste_using_commit_text = false;

  /** Autocapitalisation. */
  public int caps_mode; // Argument for [getCursorCapsMode()]
  // Whether caps state is on initially.
  public boolean caps_initially_enabled = false;
  // Whether caps state should be updated right away.
  public boolean caps_initially_updated = false;

  /** CurrentlyTypedWord. */
  public CharSequence initial_text_before_cursor = null; // Might be [null].
  public CharSequence initial_text_after_cursor = null; // Might be [null].
  public int initial_sel_start;
  public int initial_sel_end;
  /** The remote document can keep the text when the local input buffer is cleared. */
  boolean transient_input_buffer;
  boolean restarting_remote_field;
  private int field_id;

  /** Suggestions. */
  // Doesn't override [_config.suggestions_enabled].
  public boolean should_show_candidates_view;
  public boolean allow_context;
  private boolean allow_learning;
  private static final Pattern MASK = Pattern.compile("[•●⬤⚫◉∙◦]|[*＊]{2,}");

  /** Editors can reveal a mask even when they omit the password variation. */
  boolean check_learning_text(CharSequence before)
  {
    if (before == null || before.length() == 0)
      return false;
    if (MASK.matcher(before).find())
      allow_learning = false;
    return allow_learning;
  }

  public boolean allows_learning(Config conf)
  {
    return allow_learning && conf.learn_locally;
  }

  private static final Pattern SENSITIVE = Pattern.compile(
      "password|passwort|kennwort|passphrase|passcode|passwd|passkey|secret|token|"
      + "einmalcode|sicherheitscode|bestätigungscode|verification.?code|login|"
      + "(?:^|[^a-z])(?:pin|tan|otp|2fa|cvv|cvc|pwd|pass)(?:$|[^a-z])",
      Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  public static boolean sensitive_hint(CharSequence hint)
  {
    return hint != null && (SENSITIVE.matcher(hint).find() || MASK.matcher(hint).find());
  }

  public EditorConfig() {}

  public void refresh(EditorInfo info, Resources res)
  {
    refresh(info, res, false);
  }

  void refresh(EditorInfo info, Resources res, boolean restarting)
  {
    boolean same_field = restarting && transient_input_buffer && allow_learning
        && field_id == info.fieldId;
    field_id = info.fieldId;
    packageName = info.packageName;
    int inputType = info.inputType & InputType.TYPE_MASK_CLASS;
    int options = info.imeOptions;
    /* Selection mode.
       Editors with [TYPE_NULL] are for example Termux and Emacs. */
    selection_mode_enabled = inputType != InputType.TYPE_NULL;
    /* Editors with type null may not handle [performContextMenuAction]. */
    should_paste_using_commit_text = inputType == InputType.TYPE_NULL;
    enter_key_replacement = null;
    /* Action key. Looks at [info.actionLabel] first. */
    if (info.actionLabel != null)
    {
      actionId = info.actionId;
      action_key_replacement =
        KeyValue.makeActionKey(info.actionLabel.toString());
    }
    else
    {
      actionId = options & EditorInfo.IME_MASK_ACTION;
      String label = actionLabel_of_imeAction(actionId, res);
      action_key_replacement = null;
      if (label != null)
      {
        action_key_replacement = KeyValue.makeActionKey(label);
        // Swap the enter and action keys
        if ((options & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0)
        {
          enter_key_replacement = action_key_replacement;
          action_key_replacement = KeyValue.ENTER;
        }
      }
    }
    /* Numeric layout */
    switch (inputType)
    {
      case InputType.TYPE_CLASS_NUMBER:
      case InputType.TYPE_CLASS_PHONE:
      case InputType.TYPE_CLASS_DATETIME:
        numeric_layout = true;
        break;
      default:
        numeric_layout = false;
        break;
    }
    /* setSelection fallback */
    should_move_cursor_force_fallback = _should_move_cursor_force_fallback(info);
    /* Autocapitalisation */
    caps_mode = info.inputType & TextUtils.CAP_MODE_SENTENCES;
    caps_initially_enabled = (info.initialCapsMode != 0);
    caps_initially_updated = caps_should_update_state(info);
    /* CurrentlyTypedWord */
    should_show_candidates_view = CandidatesView.should_show(info);
    if (VERSION.SDK_INT >= 30 && should_show_candidates_view)
    {
      initial_text_before_cursor = info.getInitialTextBeforeCursor(CurrentlyTypedWord.CONTEXT_LENGTH, 0);
      initial_text_after_cursor = info.getInitialTextAfterCursor(CurrentlyTypedWord.CONTEXT_LENGTH, 0);
    }
    else
      initial_text_before_cursor = initial_text_after_cursor = null;
    initial_sel_start = info.initialSelStart;
    initial_sel_end = info.initialSelEnd;
    transient_input_buffer = "com.microsoft.rdc.androidx".equals(info.packageName);
    /* Suggestions */
    allow_context = should_show_candidates_view
        && (info.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
        && (VERSION.SDK_INT < 26 || (options & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0);
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    allow_learning = allow_context && (variation == InputType.TYPE_TEXT_VARIATION_NORMAL
        || variation == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
        || variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
        || variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT)
        && !sensitive_hint(info.hintText) && !sensitive_hint(info.label)
        && !sensitive_hint(info.fieldName)
        && !sensitive_hint(initial_text_before_cursor) && !sensitive_hint(initial_text_after_cursor);
    // Both sides of a restart must be ordinary text fields, independently of
    // whether the user opted into learning. Never resume after a masked input.
    restarting_remote_field = same_field && transient_input_buffer && allow_learning;
  }

  String actionLabel_of_imeAction(int action, Resources res)
  {
    int id;
    switch (action)
    {
      case EditorInfo.IME_ACTION_NEXT: id = R.string.key_action_next; break;
      case EditorInfo.IME_ACTION_DONE: id = R.string.key_action_done; break;
      case EditorInfo.IME_ACTION_GO: id = R.string.key_action_go; break;
      case EditorInfo.IME_ACTION_PREVIOUS: id = R.string.key_action_prev; break;
      case EditorInfo.IME_ACTION_SEARCH: id = R.string.key_action_search; break;
      case EditorInfo.IME_ACTION_SEND: id = R.string.key_action_send; break;
      case EditorInfo.IME_ACTION_UNSPECIFIED:
      case EditorInfo.IME_ACTION_NONE:
      default: return null;
    }
    return res.getString(id);
  }

  boolean _should_move_cursor_force_fallback(EditorInfo info)
  {
    // This catch Acode: which sets several variations at once.
    if ((info.inputType & InputType.TYPE_MASK_VARIATION &
          InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0)
      return true;
    // Godot editor: Doesn't handle setSelection() but returns true.
    return info.packageName != null && info.packageName.startsWith("org.godotengine.editor");
  }

  /** Whether the caps state should be updated when input starts. [inputType]
      is the field from the editor info object. */
  boolean caps_should_update_state(EditorInfo info)
  {
    int class_ = info.inputType & InputType.TYPE_MASK_CLASS;
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    if (class_ != InputType.TYPE_CLASS_TEXT)
      return false;
    switch (variation)
    {
      case InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE:
      case InputType.TYPE_TEXT_VARIATION_NORMAL:
      case InputType.TYPE_TEXT_VARIATION_PERSON_NAME:
      case InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE:
      case InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT:
      case InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT:
        return true;
      default:
        return false;
    }
  }
}
