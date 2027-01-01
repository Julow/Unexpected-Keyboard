package juloo.keyboard2.suggestions;

import android.content.Context;
import android.graphics.Canvas;
import android.text.InputType;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Locale;
import juloo.keyboard2.Config;
import juloo.keyboard2.Keyboard2View;
import juloo.keyboard2.KeyboardData;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.Pointers;
import juloo.keyboard2.R;
import juloo.keyboard2.Theme;
import juloo.keyboard2.dict.SupportedDictionaries;

public class CandidatesView extends FrameLayout
{
  private final SuggestionKey[] _words = new SuggestionKey[Suggestions.MAX_COUNT];
  private SuggestionKey _emoji;
  private int _visible_count;
  private Keyboard2View _keyboard;
  private View _controls;

  public CandidatesView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
  }

  @Override
  protected void onFinishInflate()
  {
    super.onFinishInflate();
    for (int i = 0; i < _words.length; i++)
      _words[i] = new SuggestionKey();
    _emoji = new SuggestionKey();
    _controls = findViewById(R.id.dictionary_controls);
    findViewById(R.id.dictionary_switch).setOnClickListener(v ->
        Config.globalConfig().handler.key_up(
          KeyValue.getKeyByName("change_dictionary"), Pointers.Modifiers.EMPTY));
  }

  public void set_candidates(Suggestions s)
  {
    int count = s == null ? 0 : Math.min(s.count, _visible_count);
    for (int i = 0; i < _words.length; i++)
      _words[i].set_word(i < count ? s.suggestions[i] : null);
    String emoji = s == null ? null : s.emoji_suggestion;
    _emoji.set_word(emoji);
    _controls.setVisibility(count == 0 && emoji == null ? VISIBLE : GONE);
  }

  public void refresh_config(Config config)
  {
    _visible_count = config.suggestion_count();
    set_candidates(null);
    TextView install = findViewById(R.id.install_dictionary);
    install.setVisibility(config.current_dictionary == null ? VISIBLE : GONE);
    if (config.device_locales.default_ == null)
      install.setText(R.string.launcher_button_dictionaries);
    else
      install.setText(getResources().getString(R.string.candidates_status_click_to_install,
            Locale.forLanguageTag(config.device_locales.default_.lang_tag).getDisplayName()));
    int visibility = config.should_show_dictionary_switch ? VISIBLE : GONE;
    findViewById(R.id.dictionary_switch).setVisibility(visibility);
    TextView lang = findViewById(R.id.candidates_lang_name);
    lang.setVisibility(visibility);
    if (config.current_dictionary_name == null)
      lang.setText(R.string.dictionary_switcher_title);
    else
      lang.setText(SupportedDictionaries.get(getResources())
          .get_display_name(config.current_dictionary_name));
    if (_keyboard != null)
      _keyboard.requestLayout();
  }

  @Override
  protected void onVisibilityChanged(View changed, int visibility)
  {
    super.onVisibilityChanged(changed, visibility);
    // The sibling keyboard reserves the height of this row.
    if (changed == this && _keyboard != null)
      _keyboard.requestLayout();
  }

  /** The keyboard is measured first, so that both views use the same insets
      and key dimensions. Positions are physical, even in RTL locales. */
  public void set_geometry(Keyboard2View keyboard, KeyboardData layout, Config config,
      Theme.Computed theme, float left, float unit)
  {
    _keyboard = keyboard;
    if (getVisibility() != VISIBLE)
      return;
    LayoutParams params = (LayoutParams)getLayoutParams();
    params.leftMargin = Math.round(left);
    params.topMargin = Math.round(theme.margin_top);
    params.width = Math.round(unit * layout.keysWidth);
    params.height = Math.round(theme.row_height - theme.vertical_margin);
    SuggestionLayout row = new SuggestionLayout(layout, config.suggestions_count_left,
        config.suggestions_count_right, config.suggestions_key_width,
        config.suggestions_offset_left, config.suggestions_offset_right,
        config.emoji_dictionary != null);
    for (int i = 0; i < row.positions.length; i++)
      _words[i].place(row.positions[i], row.width, unit, theme.margin_left);
    _emoji.place(row.emoji_position, row.emoji_width, unit, theme.margin_left);
    forceLayout();
  }

  private final class SuggestionKey extends View
  {
    private String _word;

    SuggestionKey()
    {
      super(CandidatesView.this.getContext());
      setVisibility(INVISIBLE);
      setOnClickListener(v -> {
        if (_word != null)
          Config.globalConfig().handler.suggestion_entered(_word);
      });
      addView(this, new LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.TOP | Gravity.LEFT));
    }

    void set_word(String word)
    {
      if (TextUtils.equals(word, _word))
        return;
      cancelPendingInputEvents();
      setPressed(false);
      _word = word;
      setContentDescription(word);
      setVisibility(word == null ? INVISIBLE : VISIBLE);
      invalidate();
    }

    void place(float x, float width, float unit, float margin)
    {
      LayoutParams params = (LayoutParams)getLayoutParams();
      params.leftMargin = Math.round(x * unit + margin);
      params.width = Math.max(0, Math.round((x + width) * unit - margin) - params.leftMargin);
    }

    @Override
    protected void drawableStateChanged()
    {
      super.drawableStateChanged();
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas)
    {
      if (_word != null)
        _keyboard.drawSuggestion(canvas, _word, getWidth(), getHeight(), isPressed());
    }
  }

  /** Whether the candidates view should be shown for a given editor. */
  public static boolean should_show(EditorInfo info)
  {
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    int flags = info.inputType & InputType.TYPE_MASK_FLAGS;
    switch (info.inputType & InputType.TYPE_MASK_CLASS)
    {
      case InputType.TYPE_CLASS_TEXT:
        switch (variation)
        {
          case InputType.TYPE_TEXT_VARIATION_PASSWORD:
          case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
          case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            return false;
          default:
            /* Editor requested that we don't show suggestions. Enable
               suggestions anyway when the flags [NO_SUGGESTIONS] and
               [AUTO_CORRECT] are present at the same time. This happens with
               Google Keep. */
            if ((flags &
                  (InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                   | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT))
                == InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
              return false;
            return true;
        }
      case InputType.TYPE_CLASS_NUMBER:
        // Beware of TYPE_NUMBER_VARIATION_PASSWORD
        return false;
      default: return false;
    }
  }
}
