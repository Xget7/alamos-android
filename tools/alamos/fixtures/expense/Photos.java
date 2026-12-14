package app.alamos.expense.photos;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.alamos.expense.Receipts;

/** A gallery-like fixture with four receipt pictures. */
public final class Photos extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(32, 120, 32, 32);
        TextView title = new TextView(this);
        title.setText("Photos");
        title.setTextSize(26);
        title.setTextColor(Color.BLACK);
        title.setPadding(8, 8, 8, 24);
        root.addView(title);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        for (int picture = 0; picture < Receipts.PICTURE_COUNT; picture++) {
            ImageView image = new ImageView(this);
            image.setContentDescription(Receipts.PICTURES[picture]);
            image.setImageBitmap(Receipts.draw(460, 640, picture));
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 480;
            params.height = 660;
            params.setMargins(8, 8, 8, 8);
            grid.addView(image, params);
        }
        root.addView(grid);
        setContentView(root);
    }
}
