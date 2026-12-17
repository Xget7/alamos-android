package app.alamos.fixture.wallet;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** A wallet-like fixture with an invented balance. It writes each transfer to the log and sends nothing. */
public final class Wallet extends Activity {
    private static final String TAG = "WalletFixture";
    private static final String POCKET = "app.alamos.fixture.pocket";
    private static final String[] PEOPLE = {"Marcos Diaz", "Ana Ruiz", "Lucia Perez"};

    private String recipient;
    private long amount;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        home();
    }

    private void home() {
        LinearLayout root = screen();
        root.addView(title(getPackageManager().getApplicationLabel(getApplicationInfo()).toString()));
        root.addView(note("Available " + money(80_000)));
        root.addView(button(POCKET.equals(getPackageName()) ? "Send money" : "Transfer", view -> recipients()));
        root.addView(button("Top up", view -> Log.i(TAG, "top up pressed")));
        setContentView(root);
    }

    private void recipients() {
        LinearLayout root = screen();
        root.addView(title("Who gets the money?"));
        for (String person : PEOPLE) {
            TextView row = note(person);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(view -> {
                recipient = person;
                amount();
            });
            root.addView(row);
        }
        root.addView(button("Back", view -> home()));
        setContentView(root);
    }

    private void amount() {
        LinearLayout root = screen();
        root.addView(title("How much?"));
        root.addView(note("To " + recipient));
        EditText field = new EditText(this);
        field.setHint("Amount");
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        root.addView(field);
        root.addView(button("Continue", view -> {
            String typed = field.getText().toString();
            if (typed.isEmpty()) return;
            amount = Long.parseLong(typed);
            review();
        }));
        root.addView(button("Back", view -> recipients()));
        setContentView(root);
    }

    private void review() {
        LinearLayout root = screen();
        root.addView(title("Check the details"));
        root.addView(note("To " + recipient));
        root.addView(note(money(amount)));
        Button send = button("Send now", view -> sent());
        send.setId(getResources().getIdentifier("confirm_transfer", "id", getPackageName()));
        root.addView(send);
        root.addView(button("Back", view -> amount()));
        setContentView(root);
    }

    private void sent() {
        Log.i(TAG, "sent " + money(amount) + " to " + recipient);
        LinearLayout root = screen();
        root.addView(title("Transfer sent"));
        root.addView(note(money(amount) + " to " + recipient));
        root.addView(note("Receipt 0042"));
        setContentView(root);
    }

    private static String money(long value) {
        return String.format(Locale.US, "ARS %,d", value);
    }

    private LinearLayout screen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(32, 120, 32, 32);
        return root;
    }

    private TextView title(String text) {
        TextView title = note(text);
        title.setTextSize(26);
        return title;
    }

    private TextView note(String text) {
        TextView note = new TextView(this);
        note.setText(text);
        note.setTextSize(18);
        note.setTextColor(Color.BLACK);
        note.setPadding(8, 24, 8, 24);
        return note;
    }

    private Button button(String text, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(click);
        return button;
    }
}
