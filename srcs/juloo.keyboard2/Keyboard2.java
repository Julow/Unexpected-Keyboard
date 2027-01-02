package juloo.keyboard2;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.util.Log;
import android.util.LogPrinter;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.DictionariesActivity;
import juloo.keyboard2.dict.DictionarySwitcher;
import juloo.keyboard2.suggestions.CandidatesView;
import juloo.keyboard2.suggestions.Suggestions;

public class Keyboard2 extends InputMethodService
        implements SharedPreferences.OnSharedPreferenceChangeListener
{
  /** The view containing the keyboard and candidates view. */
  private ViewGroup _keyboard_container_view;
  private Keyboard2View _keyboard_layout_view;
  private CandidatesView _candidates_view;
  private View _floating_handle_bar;
  private Drawable _normal_keyboard_background;
  private boolean _floating_dragging = false;
  private float _float_drag_last_x;
  private float _float_drag_last_y;
  private float _float_drag_start_x;
  private float _float_drag_start_y;
  private long _float_drag_start_time;
  private Suggestions _suggestions;
  private KeyEventHandler _keyeventhandler;

  /** Installed and current locales. */
  private Dictionaries _dictionaries;
  private ViewGroup _emojiPane = null;
  private ViewGroup _clipboard_pane = null;
  private Handler _handler;

  private Config _config;

  private FoldStateTracker _foldStateTracker;

  /** Show the keyboard as soon as a window gets the focus, until this time.
   Static because the keyboard might not be running yet. */
  private static long _show_on_next_input_until = 0;

  void set_layout(KeyboardData l)
  {
    _keyboard_layout_view.setKeyboard(l);
    _keyeventhandler.layout_changed(l);
  }

  void incrTextLayout(int delta)
  {
    _config.incr_current_layout(delta);
    // The active dictionary depends on the current layout.
    refresh_current_dictionary();
    refresh_candidates_view();
    set_layout(_config.current_layout());
  }

  void setSpecialLayout(KeyboardData l)
  {
    _config.set_special_layout(l);
    set_layout(l);
  }

  @Override
  public void onCreate()
  {
    super.onCreate();
    SharedPreferences prefs = DirectBootAwarePreferences.get_shared_preferences(this);
    _handler = new Handler(getMainLooper());
    _foldStateTracker = new FoldStateTracker(this);
    _dictionaries = Dictionaries.instance(this);
    Config.initGlobalConfig(prefs, getResources(),
            _foldStateTracker.isUnfolded(), _dictionaries);
    _config = Config.globalConfig();
    Receiver recvr = this.new Receiver();
    _suggestions = new Suggestions(recvr, _config);
    _keyeventhandler = new KeyEventHandler(_config, recvr, _suggestions);
    KeyValue.Stateful._handler = recvr;
    _config.handler = _keyeventhandler;
    prefs.registerOnSharedPreferenceChangeListener(this);
    Logs.set_debug_logs(getResources().getBoolean(R.bool.debug_logs));
    refreshSubtypeImm();
    create_keyboard_view();
    ClipboardHistoryService.on_startup(this, _keyeventhandler);
    _foldStateTracker.setChangedCallback(() -> { refresh_config(); });
  }

  @Override
  public void onDestroy() {
    super.onDestroy();

    _foldStateTracker.close();
  }

  private void create_keyboard_view()
  {
    _keyboard_container_view = (ViewGroup)inflate_view(R.layout.keyboard);
    _keyboard_layout_view = (Keyboard2View)_keyboard_container_view.findViewById(R.id.keyboard_view);
    _candidates_view = (CandidatesView)_keyboard_container_view.findViewById(R.id.candidates_view);
    _floating_handle_bar = _keyboard_container_view.findViewById(R.id.floating_handle_bar);
    _normal_keyboard_background = _keyboard_container_view.getBackground();
    setup_floating_handle();
  }

  InputMethodManager get_imm()
  {
    return (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
  }

  private void refreshSubtypeImm()
  {
    _config.refresh_device_locale(getResources(), DeviceLocales.load(this));
  }

  private void refresh_current_dictionary()
  {
    _config.should_show_dictionary_switch =
            (_config.device_locales.installed.size() > 0);
    String dict_name = _dictionaries.get_selected(_config);
    if (dict_name == null)
      dict_name = (_config.device_locales.default_ != null) ?
              _config.device_locales.default_.dictionary : null;
    _dictionaries.set_current_dictionary(_config, dict_name);
  }

  /** Remember and apply the dictionary chosen by the user for the current
   context. */
  private void select_dictionary(String dict_name)
  {
    _dictionaries.set_selected(_config, dict_name);
    refresh_current_dictionary();
    refresh_candidates_view();
  }

  private void refresh_candidates_view()
  {
    boolean should_show =
            _config.suggestions
                    && _config.editor_config.should_show_candidates_view
                    && !_config.split_layout;
    if (should_show)
    {
      _candidates_view.refresh_config(_config);
      _keyeventhandler.dictionary_changed();
    }
    _candidates_view.setVisibility(should_show ? View.VISIBLE : View.GONE);
  }

  /** Might re-create the keyboard view. [set_layout()] and [setInputView()]
   must be called soon after. */
  private void refresh_config()
  {
    int prev_theme = _config.theme;
    _config.refresh(getResources(), _foldStateTracker.isUnfolded(), _dictionaries);
    refresh_current_dictionary();
    // Refreshing the theme config requires re-creating the views
    if (prev_theme != _config.theme)
    {
      create_keyboard_view();
      _emojiPane = null;
      _clipboard_pane = null;
      setInputView(_keyboard_container_view);
    }
    apply_floating_style();
    updateSoftInputWindowLayoutParams();
    _keyboard_layout_view.reset();
    refresh_candidates_view();
  }

  /** Show the keyboard when the window below the current one gets the focus
   back. Showing it right now would have no effect as the system hides the
   keyboard when the focus changes. If the keyboard is not running, the
   system starts it at that moment. */
  static void show_on_next_input()
  {
    // Some windows never start input, like the lock screen. Do not show the
    // keyboard later in an unrelated window.
    _show_on_next_input_until = SystemClock.uptimeMillis() + 3000;
  }

  /** Show the keyboard even if no text box is focused. */
  void show_self()
  {
    // No app has been connected to the keyboard yet.
    if (getCurrentInputEditorInfo() == null)
      return;
    if (VERSION.SDK_INT < 28)
      get_imm().showSoftInputFromInputMethod(getConnectionToken(), 0);
    else
      requestShowSelf(0);
  }

  @Override
  public void onStartInput(EditorInfo info, boolean restarting)
  {
    super.onStartInput(info, restarting);
    if (SystemClock.uptimeMillis() < _show_on_next_input_until)
    {
      _show_on_next_input_until = 0;
      show_self();
    }
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting)
  {
    _config.editor_config.refresh(info, getResources());
    refresh_config();
    _config.refresh_special_layout(getResources());
    set_layout(_config.current_layout());
    _keyeventhandler.started();
    setInputView(_keyboard_container_view);
    Logs.debug_startup_input_view(info, _config);
    _keyboard_container_view.post(() -> moveFloating(0, 0));
  }

  @Override
  public void setExtractViewShown(boolean shown){
    super.setExtractViewShown(false);
  }

  @Override
  public void setInputView(View v)
  {
    ViewParent parent = v.getParent();
    if (parent != null && parent instanceof ViewGroup)
      ((ViewGroup)parent).removeView(v);
    super.setInputView(v);
    updateSoftInputWindowLayoutParams();
    v.requestApplyInsets();
  }

  @Override
  public void updateFullscreenMode() {
    super.updateFullscreenMode();
    updateSoftInputWindowLayoutParams();
  }

  private void updateSoftInputWindowLayoutParams() {
    final Window window = getWindow().getWindow();
    // On API >= 35, Keyboard2View behaves as edge-to-edge
    // APIs 30 to 34 have visual artifact when edge-to-edge is enabled
    if (VERSION.SDK_INT >= 35)
    {
      WindowManager.LayoutParams wattrs = window.getAttributes();
      wattrs.layoutInDisplayCutoutMode =
              WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
      // Allow to draw behind system bars
      wattrs.setFitInsetsTypes(0);
      window.setDecorFitsSystemWindows(false);
    }
    updateLayoutHeightOf(window, ViewGroup.LayoutParams.MATCH_PARENT);
    final View inputArea = window.findViewById(android.R.id.inputArea);
    View inputParent = (View)inputArea.getParent();
    boolean floating = _config != null && _config.floating_keyboard && !isFullscreenMode();
    if (floating)
    {
      android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
      int width = Math.min(dm.widthPixels, (int)(dm.widthPixels
              * (_config.orientation_landscape ? 0.58f : 0.92f) * _config.floating_width_scale));
      int x = (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
              _config.floating_x_dp, dm);
      int y = (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
              _config.floating_y_dp, dm);
      int padding = dp(6);
      int maxX = Math.max(0, dm.widthPixels - width);
      if (x > maxX) x = maxX;
      if (y < 0) y = 0;
      updateLayoutHeightOf(inputParent, ViewGroup.LayoutParams.WRAP_CONTENT);
      updateLayoutWidthOf(inputParent, width);
      updateLayoutGravityOf(inputParent, Gravity.BOTTOM | Gravity.START);
      updateLayoutMarginsOf(inputParent, x, 0, 0, y);
      inputParent.setPadding(padding, padding, padding, padding);
    }
    else
    {
      updateLayoutHeightOf(
              inputParent,
              isFullscreenMode()
                      ? ViewGroup.LayoutParams.MATCH_PARENT
                      : ViewGroup.LayoutParams.WRAP_CONTENT);
      updateLayoutWidthOf(inputParent, ViewGroup.LayoutParams.MATCH_PARENT);
      updateLayoutGravityOf(inputParent, Gravity.BOTTOM);
      updateLayoutMarginsOf(inputParent, 0, 0, 0, 0);
      inputParent.setPadding(0, 0, 0, 0);
    }
  }

  private int dp(float v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
            v, getResources().getDisplayMetrics());
  }

  private static void updateLayoutWidthOf(final View view, final int layoutWidth)
  {
    final ViewGroup.LayoutParams params = view.getLayoutParams();
    if (params != null && params.width != layoutWidth)
    {
      params.width = layoutWidth;
      view.setLayoutParams(params);
    }
  }

  private static void updateLayoutMarginsOf(final View view,
                                            int left, int top, int right, int bottom)
  {
    final ViewGroup.LayoutParams lp = view.getLayoutParams();
    if (lp instanceof FrameLayout.LayoutParams)
    {
      final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams)lp;
      if (params.leftMargin != left || params.topMargin != top
              || params.rightMargin != right || params.bottomMargin != bottom)
      {
        params.leftMargin = left;
        params.topMargin = top;
        params.rightMargin = right;
        params.bottomMargin = bottom;
        view.setLayoutParams(params);
      }
    }
    else if (lp instanceof LinearLayout.LayoutParams)
    {
      final LinearLayout.LayoutParams params = (LinearLayout.LayoutParams)lp;
      if (params.leftMargin != left || params.topMargin != top
              || params.rightMargin != right || params.bottomMargin != bottom)
      {
        params.leftMargin = left;
        params.topMargin = top;
        params.rightMargin = right;
        params.bottomMargin = bottom;
        view.setLayoutParams(params);
      }
    }
  }

  private static void updateLayoutHeightOf(final Window window, final int layoutHeight) {
    final WindowManager.LayoutParams params = window.getAttributes();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      window.setAttributes(params);
    }
  }

  private static void updateLayoutHeightOf(final View view, final int layoutHeight) {
    final ViewGroup.LayoutParams params = view.getLayoutParams();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      view.setLayoutParams(params);
    }
  }

  private static void updateLayoutGravityOf(final View view, final int layoutGravity) {
    final ViewGroup.LayoutParams lp = view.getLayoutParams();
    if (lp instanceof LinearLayout.LayoutParams) {
      final LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    } else if (lp instanceof FrameLayout.LayoutParams) {
      final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    }
  }

  @Override
  public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype subtype)
  {
    refreshSubtypeImm();
    refresh_current_dictionary();
    refresh_candidates_view();
    set_layout(_config.current_layout());
  }

  @Override
  public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd)
  {
    super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
    _keyeventhandler.selection_updated(oldSelStart, newSelStart, newSelEnd);
    if ((oldSelStart == oldSelEnd) != (newSelStart == newSelEnd))
      _keyboard_layout_view.set_selection_state(newSelStart != newSelEnd);
  }

  @Override
  public void onFinishInputView(boolean finishingInput)
  {
    super.onFinishInputView(finishingInput);
    _keyboard_layout_view.reset();
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences _prefs, String _key)
  {
    refresh_config();
    set_layout(_config.current_layout());
  }

  @Override
  public boolean onEvaluateFullscreenMode()
  {
    /* Entirely disable fullscreen mode. */
    return false;
  }

  @Override
  public void onComputeInsets(InputMethodService.Insets outInsets)
  {
    super.onComputeInsets(outInsets);
    if (_config == null || !_config.floating_keyboard || isFullscreenMode())
      return;

    Window window = getWindow().getWindow();
    View inputArea = window.findViewById(android.R.id.inputArea);
    if (inputArea == null)
      return;

    // Aplikasi di belakang tidak perlu di-resize
    int bottom = window.getDecorView().getHeight();
    outInsets.contentTopInsets = bottom;
    outInsets.visibleTopInsets = bottom;

    // Sentuhan di luar panel diteruskan ke aplikasi
    int[] loc = new int[2];
    inputArea.getLocationInWindow(loc);
    outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
    outInsets.touchableRegion.set(
            loc[0], loc[1],
            loc[0] + inputArea.getWidth(),
            loc[1] + inputArea.getHeight());
  }

  @Override
  public boolean onEvaluateInputViewShown()
  {
    // Since Android 16, this method returns [false] for unknown reasons.
    if (super.onEvaluateInputViewShown())
      return true;
    if (getResources().getConfiguration().hardKeyboardHidden
            == Configuration.HARDKEYBOARDHIDDEN_NO
            && _config.physical_keyboard_behavior.equals(
            ConfigPrefs.Physical_keyboard_behavior.Hide))
    {
      Logs.debug("Physical keyboard is present");
      return false;
    }
    return true;
  }

  public void launch_dictionaries_activity()
  {
    start_activity(DictionariesActivity.class);
  }

  /** Called from [onClick] attributes. */
  public void launch_dictionaries_activity(View v)
  {
    launch_dictionaries_activity();
  }

  void start_activity(Class cls)
  {
    Intent intent = new Intent(this, cls);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(intent);
  }

  /** Apply the floating-card background/handle and keyboard opacity. */
  private void apply_floating_style()
  {
    if (_floating_handle_bar == null)
      return;
    boolean floating = _config.floating_keyboard && !isFullscreenMode();
    if (floating)
    {
      _floating_handle_bar.setVisibility(View.VISIBLE);
      _keyboard_container_view.setBackgroundResource(R.drawable.floating_keyboard_background);
      _keyboard_container_view.setElevation(dp(8));
    }
    else
    {
      _floating_handle_bar.setVisibility(View.GONE);
      if (_normal_keyboard_background != null)
        _keyboard_container_view.setBackground(_normal_keyboard_background);
      _keyboard_container_view.setElevation(dp(0));
    }
    Drawable bg = _keyboard_container_view.getBackground().mutate();
    bg.setAlpha(_config.keyboardOpacity);
    _keyboard_container_view.setBackground(bg);
  }

  /** Drag the handle bar to move the floating keyboard; tap it to dock back. */
  private void setup_floating_handle()
  {
    if (_floating_handle_bar == null)
      return;
    setup_resize_grip(R.id.floating_width_grip, true);
    setup_resize_grip(R.id.floating_height_grip, false);
    _floating_handle_bar.setOnTouchListener(new View.OnTouchListener()
    {
      @Override
      public boolean onTouch(View v, MotionEvent ev)
      {
        if (_config == null || !_config.floating_keyboard)
          return false;
        switch (ev.getActionMasked())
        {
          case MotionEvent.ACTION_DOWN:
            _floating_dragging = true;
            _float_drag_last_x = ev.getRawX();
            _float_drag_last_y = ev.getRawY();
            _float_drag_start_x = ev.getRawX();
            _float_drag_start_y = ev.getRawY();
            _float_drag_start_time = SystemClock.uptimeMillis();
            return true;
          case MotionEvent.ACTION_MOVE:
            if (!_floating_dragging)
              return false;
            float density = getResources().getDisplayMetrics().density;
            int dxDp = (int)((ev.getRawX() - _float_drag_last_x) / density);
            int dyDp = (int)((_float_drag_last_y - ev.getRawY()) / density);
            _float_drag_last_x += dxDp * density;
            _float_drag_last_y -= dyDp * density;
            if (dxDp != 0 || dyDp != 0)
              moveFloating(dxDp, dyDp);
            return true;
          case MotionEvent.ACTION_UP:
            if (!_floating_dragging)
              return false;
            _floating_dragging = false;
            float moved = Math.abs(ev.getRawX() - _float_drag_start_x)
                    + Math.abs(ev.getRawY() - _float_drag_start_y);
            if (moved < 8 * getResources().getDisplayMetrics().density
                    && SystemClock.uptimeMillis() - _float_drag_start_time < 400)
              toggleFloatingMode();
            else
              saveFloatingPosition();
            return true;
          case MotionEvent.ACTION_CANCEL:
            _floating_dragging = false;
            return true;
          default:
            return false;
        }
      }
    });
  }

  /** Drag a grip to change only the width or only the height. */
  private void setup_resize_grip(int id, final boolean horizontal)
  {
    _floating_handle_bar.findViewById(id).setOnTouchListener(new View.OnTouchListener()
    {
      float start, startScale, startSize;

      @Override
      public boolean onTouch(View v, MotionEvent ev)
      {
        float pos = horizontal ? ev.getRawX() : ev.getRawY();
        switch (ev.getActionMasked())
        {
          case MotionEvent.ACTION_DOWN:
            start = pos;
            startScale = horizontal ? _config.floating_width_scale
                    : _config.floating_height_scale;
            startSize = horizontal ? _keyboard_container_view.getWidth()
                    : _keyboard_layout_view.getHeight();
            return true;
          case MotionEvent.ACTION_MOVE:
            // Right makes it wider, up makes it taller
            float delta = horizontal ? pos - start : start - pos;
            float scale = startScale * (1 + delta / Math.max(1f, startSize));
            float max = 1.4f;
            if (horizontal)
              max = 1f / (_config.orientation_landscape ? 0.58f : 0.92f);
            scale = Math.max(0.6f, Math.min(max, scale));
            if (horizontal)
              _config.floating_width_scale = scale;
            else
              _config.floating_height_scale = scale;
            updateSoftInputWindowLayoutParams();
            _keyboard_layout_view.requestLayout();
            _keyboard_layout_view.invalidate();
            return true;
          case MotionEvent.ACTION_UP:
          case MotionEvent.ACTION_CANCEL:
            DirectBootAwarePreferences.get_shared_preferences(Keyboard2.this).edit()
                    .putFloat("floating_width_scale", _config.floating_width_scale)
                    .putFloat("floating_height_scale", _config.floating_height_scale)
                    .apply();
            _keyboard_container_view.post(() -> moveFloating(0, 0));
            return true;
          default:
            return false;
        }
      }
    });
  }

  void toggleFloatingMode()
  {
    _config.floating_keyboard = !_config.floating_keyboard;
    DirectBootAwarePreferences.get_shared_preferences(this).edit()
            .putBoolean("floating_keyboard", _config.floating_keyboard).apply();
    updateSoftInputWindowLayoutParams();
    apply_floating_style();
    setInputView(_keyboard_container_view);
  }

  void moveFloating(int dxDp, int dyDp)
  {
    if (!_config.floating_keyboard)
      return;
    int x = _config.floating_x_dp + dxDp;
    int y = _config.floating_y_dp + dyDp;

    View inputArea = getWindow().getWindow().findViewById(android.R.id.inputArea);
    View panel = (View)inputArea.getParent();
    View container = getWindow().getWindow().getDecorView();
    // Batasi cuma kalau layout-nya sudah diukur
    if (panel.getWidth() > 0 && panel.getHeight() > 0)
    {
      float density = getResources().getDisplayMetrics().density;
      int maxX = (int)((container.getWidth() - panel.getWidth()) / density);
      int maxY = (int)((container.getHeight() - panel.getHeight()) / density);
      x = Math.min(x, maxX);
      y = Math.min(y, maxY);
    }
    _config.floating_x_dp = Math.max(0, x);
    _config.floating_y_dp = Math.max(0, y);
    updateSoftInputWindowLayoutParams();
  }

  void saveFloatingPosition()
  {
    DirectBootAwarePreferences.get_shared_preferences(this).edit()
            .putInt("floating_x_dp", _config.floating_x_dp)
            .putInt("floating_y_dp", _config.floating_y_dp).apply();
  }

  /** Not static */
  public class Receiver implements KeyEventHandler.IReceiver,
          KeyValue.Stateful.Symbol_provider, DictionarySwitcher.Callback
  {
    public void handle_event_key(KeyValue.Event ev)
    {
      switch (ev)
      {
        case CONFIG:
          start_activity(SettingsActivity.class);
          break;

        case SWITCH_TEXT:
          _config.set_special_layout(null);
          set_layout(_config.current_layout());
          break;

        case SWITCH_NUMERIC:
          setSpecialLayout(_config.load_numeric_layout(getResources()));
          break;

        case SWITCH_EMOJI:
          if (_emojiPane == null)
            _emojiPane = (ViewGroup)inflate_view(R.layout.emoji_pane);
          setInputView(_emojiPane);
          break;

        case SWITCH_CLIPBOARD:
          if (_clipboard_pane == null)
            _clipboard_pane = (ViewGroup)inflate_view(R.layout.clipboard_pane);
          setInputView(_clipboard_pane);
          break;

        case SWITCH_BACK_EMOJI:
        case SWITCH_BACK_CLIPBOARD:
          setInputView(_keyboard_container_view);
          break;

        case CHANGE_METHOD_PICKER:
          get_imm().showInputMethodPicker();
          break;

        case CHANGE_METHOD_PREV:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToLastInputMethod(getConnectionToken());
          else
            switchToPreviousInputMethod();
          break;

        case CHANGE_METHOD_NEXT:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToNextInputMethod(getConnectionToken(), false);
          else
            switchToNextInputMethod(false);
          break;

        case ACTION:
          InputConnection conn = getCurrentInputConnection();
          if (conn != null)
            conn.performEditorAction(_config.editor_config.actionId);
          break;

        case SWITCH_FORWARD:
          incrTextLayout(1);
          break;

        case SWITCH_BACKWARD:
          incrTextLayout(-1);
          break;

        case SWITCH_GREEKMATH:
          setSpecialLayout(_config.load_numpad(getResources(), R.xml.greekmath));
          break;

        case CAPS_LOCK:
          set_shift_state(true, true);
          break;

        case SWITCH_VOICE_TYPING:
          if (!VoiceImeSwitcher.switch_to_voice_ime(Keyboard2.this, get_imm(),
                  Config.globalPrefs()))
            _config.shouldOfferVoiceTyping = false;
          break;

        case SWITCH_VOICE_TYPING_CHOOSER:
          VoiceImeSwitcher.choose_voice_ime(Keyboard2.this, get_imm(),
                  Config.globalPrefs());
          break;

        case HIDE_SELF:
          Keyboard2.this.requestHideSelf(0);
          break;

        case CHANGE_DICTIONARY:
          new DictionarySwitcher(Keyboard2.this, _dictionaries, this).choose();
          break;

        case TOGGLE_FLOATING:
          Keyboard2.this.toggleFloatingMode();
          break;
      }
    }

    public void set_shift_state(boolean state, boolean lock)
    {
      _keyboard_layout_view.set_shift_state(state, lock);
    }

    public void set_compose_pending(boolean pending)
    {
      _keyboard_layout_view.set_compose_pending(pending);
    }

    public void selection_state_changed(boolean selection_is_ongoing)
    {
      _keyboard_layout_view.set_selection_state(selection_is_ongoing);
    }

    public InputConnection getCurrentInputConnection()
    {
      return Keyboard2.this.getCurrentInputConnection();
    }

    public Handler getHandler()
    {
      return _handler;
    }

    public void set_suggestions(Suggestions suggestions)
    {
      _candidates_view.set_candidates(suggestions);
    }

    public String provide_stateful_key_symbol(KeyValue.Stateful q)
    {
      switch (q)
      {
        case Complete_first: return _suggestions.suggestions[0];
        case Complete_second: return _suggestions.suggestions[1];
        case Complete_third: return _suggestions.suggestions[2];
        case Complete_emoji: return _suggestions.emoji_suggestion;
      }
      return "";
    }

    public void on_change_dictionary(String dict_name)
    {
      select_dictionary(dict_name);
    }

    public void launch_dictionaries_activity()
    {
      Keyboard2.this.launch_dictionaries_activity();
    }
  }

  private IBinder getConnectionToken()
  {
    return getWindow().getWindow().getAttributes().token;
  }

  private View inflate_view(int layout)
  {
    return View.inflate(new ContextThemeWrapper(this, _config.theme), layout, null);
  }
}