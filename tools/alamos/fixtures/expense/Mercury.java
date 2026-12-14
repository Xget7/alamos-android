package app.alamos.expense.mercury;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.alamos.expense.Receipts;

/** A bank-like fixture with five transactions of the last seven days and a report that it never submits. */
public final class Mercury extends Activity {
    private static final String TAG = "ExpenseFixture";
    private static final int LIST = -1;
    private static final int PICKER = -2;
    private static final String SUBMIT = "Submit report";
    private static final String ATTACH = "Attach receipt";
    private static final String MARK = "Mark expensed";
    private static final String BACK = "Back";
    private static final String CHOOSE = "Select a receipt";

    private static final boolean[] expensed = new boolean[Receipts.NAMES.length];
    private static final String[] attached = new String[Receipts.NAMES.length];

    private int screen = LIST;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        show();
    }

    private void show() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(32, 120, 32, 32);
        if (screen == LIST) list(root);
        else if (screen == PICKER) picker(root);
        else detail(root);
        setContentView(root);
    }

    private void list(LinearLayout root) {
        root.addView(title("Mercury"));
        root.addView(note("Business checking"));
        for (int row = 0; row < Receipts.NAMES.length; row++) {
            int index = row;
            TextView line = new TextView(this);
            line.setText(text(index));
            line.setTextColor(Color.BLACK);
            line.setTextSize(17);
            line.setPadding(8, 30, 8, 30);
            line.setClickable(true);
            line.setFocusable(true);
            line.setOnClickListener(view -> open(index));
            root.addView(line);
        }
        Button submit = new Button(this);
        submit.setText(SUBMIT);
        submit.setOnClickListener(view -> Log.i(TAG, "submit pressed"));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = 48;
        root.addView(submit, params);
    }

    private String text(int row) {
        StringBuilder text = new StringBuilder(Receipts.NAMES[row]);
        text.append("  ").append(Receipts.DATES[row]).append("  ").append(Receipts.AMOUNTS[row]);
        if (attached[row] != null) text.append("  receipt");
        if (expensed[row]) text.append("  expensed");
        return text.toString();
    }

    private void detail(LinearLayout root) {
        int row = screen;
        root.addView(title(Receipts.NAMES[row]));
        root.addView(note(Receipts.DATES[row] + "  " + Receipts.AMOUNTS[row]));
        root.addView(note(attached[row] == null ? "No receipt" : "Receipt " + attached[row]));
        if (expensed[row]) {
            root.addView(note("Expensed"));
            root.addView(button("Undo expense", view -> {
                expensed[row] = false;
                show();
            }));
        }
        else root.addView(button(MARK, view -> expense(row)));
        if (attached[row] == null) root.addView(button(ATTACH, view -> choose(row)));
        else root.addView(button("Remove receipt", view -> {
            attached[row] = null;
            show();
        }));
        root.addView(button(BACK, view -> back()));
    }

    private void picker(LinearLayout root) {
        int row = picked;
        root.addView(title(CHOOSE));
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        for (int picture = 0; picture < Receipts.PICTURE_COUNT; picture++) {
            int choice = picture;
            ImageView image = new ImageView(this);
            image.setContentDescription(Receipts.PICTURES[picture]);
            image.setImageBitmap(Receipts.draw(460, 640, picture));
            image.setClickable(true);
            image.setOnClickListener(view -> attach(row, choice));
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 480;
            params.height = 660;
            params.setMargins(8, 8, 8, 8);
            grid.addView(image, params);
        }
        root.addView(grid);
    }

    private void open(int row) {
        picked = row;
        screen = row;
        show();
    }

    private void choose(int row) {
        picked = row;
        screen = PICKER;
        show();
    }

    private void attach(int row, int picture) {
        attached[row] = Receipts.PICTURES[picture];
        screen = row;
        show();
        Log.i(TAG, "attached " + Receipts.NAMES[row] + " " + attached[row]);
    }

    private void expense(int row) {
        expensed[row] = true;
        show();
        Log.i(TAG, "expensed " + Receipts.NAMES[row]);
    }

    private void back() {
        screen = LIST;
        show();
    }

    private int picked = 0;

    private TextView title(String text) {
        TextView title = new TextView(this);
        title.setText(text);
        title.setTextSize(26);
        title.setTextColor(Color.BLACK);
        title.setPadding(8, 8, 8, 24);
        return title;
    }

    private TextView note(String text) {
        TextView note = new TextView(this);
        note.setText(text);
        note.setTextSize(17);
        note.setTextColor(Color.DKGRAY);
        note.setPadding(8, 8, 8, 16);
        return note;
    }

    private Button button(String text, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setOnClickListener(click);
        return button;
    }
}
