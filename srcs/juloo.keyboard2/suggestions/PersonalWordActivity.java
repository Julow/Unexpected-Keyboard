package juloo.keyboard2.suggestions;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import juloo.keyboard2.R;

/** A focusable dialog so the keyboard can edit the spelling without sending
    any keystrokes to the original application. */
public final class PersonalWordActivity extends Activity
{
  public static void show(Context ctx, String word)
  {
    Intent intent = new Intent(ctx, PersonalWordActivity.class);
    if (word != null)
      intent.putExtra("word", word).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    ctx.startActivity(intent);
  }

  @Override
  public void onCreate(Bundle state)
  {
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    setContentView(R.layout.personal_word);
    String original = getIntent().getStringExtra("word");
    TextView display = findViewById(R.id.learned_word);
    EditText input = findViewById(R.id.corrected_word);
    Button save = findViewById(R.id.change_word);
    View remove = findViewById(R.id.delete_word);
    if (original == null)
    {
      display.setVisibility(View.GONE);
      remove.setVisibility(View.GONE);
      ((TextView)findViewById(R.id.word_label)).setText(R.string.pref_add_vocabulary);
      save.setText(R.string.add_word);
    }
    else
    {
      display.setText(getString(R.string.learned_word, original));
      input.setText(original);
      input.setSelection(original.length());
      remove.setOnClickListener(v -> {
        if (PersonalDictionary.change(this, original, null))
          finish();
      });
    }
    findViewById(R.id.cancel_word).setOnClickListener(v -> finish());
    save.setOnClickListener(v -> {
      String word = input.getText().toString().trim();
      if (PersonalDictionary.change(this, original, word))
        finish();
      else
        input.setError(getString(R.string.invalid_word));
    });
  }
}
