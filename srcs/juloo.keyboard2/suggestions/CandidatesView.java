package juloo.keyboard2.suggestions;

import android.content.Context;
import android.content.Intent;
import android.os.Build.VERSION;
import android.text.InputType;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import juloo.keyboard2.Config;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.Pointers;
import juloo.keyboard2.R;
import juloo.keyboard2.dict.PersonalDictionaryActivity;
import juloo.keyboard2.dict.SupportedDictionaries;

public class CandidatesView extends LinearLayout
{
  static final int NUM_CANDIDATES = 4;

  /** Candidates currently visible. Entries can be [null] when there are less
      than [NUM_CANDIDATES] suggestions.
      - Entries at indexes [0] to [2] are word suggestions.
      - Entry at index [3] is the emoji suggestion. */
  String[] _items = new String[NUM_CANDIDATES];

  /** All the suggestions, shown [Suggestions.PAGE_SIZE] at a time. */
  String[] _all = new String[Suggestions.MAX_COUNT];
  int _all_count = 0;
  /** Page currently shown. */
  int _page = 0;
  /** Shows the page number when there's more than one page. Tapping it
      turns the page. */
  TextView _page_view;
  /** Where the current touch started, to recognize swipes. */
  float _touch_x;
  float _touch_y;

  /** Text views showing the candidates in [_items]. Text views visibility is
      set to [GONE] when there are less than [NUM_CANDIDATES] suggestions. */
  TextView[] _item_views = new TextView[NUM_CANDIDATES];

  /** Message when no dictionary is installed. Visible when no candidates are
      shown. Might be [null]. */
  View _status_no_dict = null;

  View _dictionary_switch_button;
  boolean should_show_dictionary_switch = false;

  TextView _lang_name_view;

  /** Button to add the current word to the personal dictionary. */
  TextView _add_word_btn;
  /** Word currently being typed, pre-filled when [_add_word_btn] is tapped. */
  String _current_word = null;
  /** Set when backspace undoes an autocorrect: the word the user typed and the
      correction that was inserted. Takes priority over [_current_word]. */
  String _pending_word = null;
  String _pending_replacement = null;

  public CandidatesView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
  }

  @Override
  protected void onFinishInflate()
  {
    super.onFinishInflate();
    setup_item_view(0, R.id.candidates_middle);
    setup_item_view(1, R.id.candidates_right);
    setup_item_view(2, R.id.candidates_left);
    setup_item_view(3, R.id.candidates_emoji);
    setup_dictionary_switch_button();
    _lang_name_view = (TextView)findViewById(R.id.candidates_lang_name);
    setup_add_word_button();
    _page_view = (TextView)findViewById(R.id.candidates_page);
    _page_view.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v) { turn_page(1); }
        });
  }

  /** Called with the word being typed, or [null] when no word is typed. */
  public void set_current_word(String word)
  {
    _current_word = word;
  }

  /** Called when backspace undoes an autocorrect. Highlights the add-word
      button and remembers the words to pre-fill. */
  public void on_autocorrect_undone(String original, String corrected)
  {
    _pending_word = original;
    _pending_replacement = corrected;
    set_add_word_highlight(true);
  }

  void set_add_word_highlight(boolean highlighted)
  {
    TypedValue tv = new TypedValue();
    getContext().getTheme().resolveAttribute(
        highlighted ? R.attr.colorLabelActivated : R.attr.colorLabel, tv, true);
    _add_word_btn.setTextColor(tv.data);
  }

  void setup_add_word_button()
  {
    _add_word_btn = (TextView)findViewById(R.id.candidates_add_word);
    _add_word_btn.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            Intent i = new Intent(getContext(), PersonalDictionaryActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String word = (_pending_word != null) ? _pending_word : _current_word;
            if (word != null && !word.isEmpty())
              i.putExtra(PersonalDictionaryActivity.EXTRA_WORD, word);
            if (_pending_replacement != null)
              i.putExtra(PersonalDictionaryActivity.EXTRA_REPLACEMENT, _pending_replacement);
            _pending_word = null;
            _pending_replacement = null;
            set_add_word_highlight(false);
            getContext().startActivity(i);
          }
        });
  }

  public void set_candidates(Suggestions s)
  {
    _all_count = s.count;
    for (int i = 0; i < Suggestions.MAX_COUNT; i++)
      _all[i] = (i < s.count) ? s.suggestions[i] : null;
    _page = 0;
    _items[3] = s.emoji_suggestion;
    // Hide the status message when showing candidates.
    if (s.count != 0 && _status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    show_page();
    int dict_vis =
      (should_show_dictionary_switch && s.count == 0) ? View.VISIBLE : View.GONE;
    _dictionary_switch_button.setVisibility(dict_vis);
    _lang_name_view.setVisibility(dict_vis);
  }

  int page_count()
  {
    return (_all_count + Suggestions.PAGE_SIZE - 1) / Suggestions.PAGE_SIZE;
  }

  /** Show the suggestions of page [_page]. */
  void show_page()
  {
    int first = _page * Suggestions.PAGE_SIZE;
    for (int i = 0; i < Suggestions.PAGE_SIZE; i++)
      _items[i] = (first + i < _all_count) ? _all[first + i] : null;
    for (int i = 0; i < _item_views.length; i++)
    {
      TextView v = _item_views[i];
      if (_items[i] != null)
      {
        v.setText(_items[i]);
        v.setVisibility(View.VISIBLE);
      }
      else
      {
        v.setVisibility(View.GONE);
      }
    }
    int pages = page_count();
    if (pages > 1)
    {
      _page_view.setText((_page + 1) + "/" + pages);
      _page_view.setVisibility(View.VISIBLE);
    }
    else
      _page_view.setVisibility(View.GONE);
  }

  /** Go to the next ([delta] = 1) or previous ([delta] = -1) page, wrapping
      around. */
  void turn_page(int delta)
  {
    int pages = page_count();
    if (pages <= 1)
      return;
    _page = (_page + delta + pages) % pages;
    show_page();
  }

  /** Swiping horizontally on the bar turns the page. The swipe is taken from
      the suggestion it started on so it doesn't count as a tap. */
  @Override
  public boolean onInterceptTouchEvent(MotionEvent ev)
  {
    switch (ev.getActionMasked())
    {
      case MotionEvent.ACTION_DOWN:
        _touch_x = ev.getX();
        _touch_y = ev.getY();
        return false;
      case MotionEvent.ACTION_MOVE:
        float dx = ev.getX() - _touch_x, dy = ev.getY() - _touch_y;
        return page_count() > 1 && Math.abs(dx) > swipe_threshold()
          && Math.abs(dx) > Math.abs(dy);
      default:
        return false;
    }
  }

  @Override
  public boolean onTouchEvent(MotionEvent ev)
  {
    switch (ev.getActionMasked())
    {
      case MotionEvent.ACTION_DOWN:
        _touch_x = ev.getX();
        _touch_y = ev.getY();
        return true;
      case MotionEvent.ACTION_UP:
        float dx = ev.getX() - _touch_x;
        if (Math.abs(dx) > swipe_threshold())
          turn_page(dx < 0 ? 1 : -1);
        return true;
      default:
        return true;
    }
  }

  float swipe_threshold()
  {
    return 24 * getResources().getDisplayMetrics().density;
  }

  void clear_candidates()
  {
    _all_count = 0;
    _page_view.setVisibility(View.GONE);
    for (int i = 0; i < _item_views.length; i++)
    {
      _items[i] = null;
      _item_views[i].setVisibility(View.GONE);
    }
  }

  public void refresh_config(Config config)
  {
    clear_candidates();
    // The status message indicates whether the dictionaries should be
    // installed.
    if (config.current_dictionary == null)
      inflate_status_no_dict(config);
    else if (_status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    should_show_dictionary_switch = config.should_show_dictionary_switch;
    set_sizes(config);
    SupportedDictionaries sd = SupportedDictionaries.get(getResources());
    if (config.current_dictionary_name == null)
      _lang_name_view.setText(R.string.dictionary_switcher_title);
    else
      _lang_name_view.setText(
          sd.get_display_name(config.current_dictionary_name));
  }

  /** Set the height of the suggestion row and the text size. */
  void set_sizes(Config config)
  {
    // Make the candidates view about as high as a keyboard row.
    float row_height = config.keyboard_rows_height_pixels * (1 - config.key_vertical_margin);
    ViewGroup.MarginLayoutParams p =
      (ViewGroup.MarginLayoutParams)getLayoutParams();
    p.height = (int)row_height;
    setLayoutParams(p);
    // Match the size of labels on the keyboard.
    float text_size = row_height * config.characterSize * config.labelTextSize;
    for (int i = 0; i < NUM_CANDIDATES; i++)
    {
      TextView v = _item_views[i];
      // Set text size and enable auto size if supported.
      if (VERSION.SDK_INT < 26)
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, text_size);
      else
        v.setAutoSizeTextTypeUniformWithConfiguration(
            (int)(text_size / 2.), (int)text_size, 1, TypedValue.COMPLEX_UNIT_PX);
    }
  }

  void inflate_status_no_dict(Config config)
  {
    if (_status_no_dict == null)
    {
      _status_no_dict = View.inflate(getContext(),
          R.layout.candidates_status_no_dict, null);
      addView(_status_no_dict);
    }
    Locale current_locale = (config.device_locales.default_ != null) ?
      Locale.forLanguageTag(config.device_locales.default_.lang_tag) : null;
    TextView tv = _status_no_dict.findViewById(android.R.id.text1);
    if (tv != null && current_locale != null)
      tv.setText(getResources().getString(
            R.string.candidates_status_click_to_install,
            current_locale.getDisplayName()));
    _status_no_dict.setVisibility(View.VISIBLE);
  }

  private void setup_item_view(final int item_index, int item_id)
  {
    TextView v = (TextView)findViewById(item_id);
    v.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            String it = _items[item_index];
            if (it != null)
              Config.globalConfig().handler.suggestion_entered(it);
          }
        });
    v.setVisibility(View.GONE);
    _item_views[item_index] = v;
  }

  void setup_dictionary_switch_button()
  {
    _dictionary_switch_button = findViewById(R.id.dictionary_switch);
    _dictionary_switch_button.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            Config.globalConfig().handler.key_up(
                KeyValue.getKeyByName("change_dictionary"),
                Pointers.Modifiers.EMPTY);
          }
        });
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
