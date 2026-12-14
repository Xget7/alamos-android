package app.alamos.fixture.note;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class Notes extends Activity {
    private static final String HINT = "Note";
    private static final String SAVE = "Save";
    private static final String READY = "Ready";
    private static final String STORED = "Stored";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        EditText field = new EditText(this);
        field.setHint(HINT);
        field.setSingleLine(true);
        TextView saved = new TextView(this);
        saved.setText(NoteStore.text(this));
        TextView status = new TextView(this);
        status.setText(READY);
        Button save = new Button(this);
        save.setAllCaps(false);
        save.setText(SAVE);
        save.setOnClickListener(view -> {
            String text = field.getText().toString();
            NoteStore.save(this, text, NoteStore.SOURCE_SCREEN);
            saved.setText(text);
            status.setText(STORED);
        });
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        column.addView(field);
        column.addView(save);
        column.addView(saved);
        column.addView(status);
        setContentView(column);
    }
}
