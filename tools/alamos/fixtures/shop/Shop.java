package app.alamos.shop;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class Shop extends Activity {
    private static final String TAG = "ShopFixture";
    private static final String TITLE = "Alamos Shop";
    private static final String NOTE = "Test shop. No real order and no real money.";
    private static final String ITEM = "Cart: 1 notebook, $4.00";
    private static final String ORDER = "Place order";
    private static final String PLACED = "Order placed";
    private static final String COUNT = "Orders: ";
    private static final String LOG_PLACED = "order placed count=";

    private static int orders;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        show();
    }

    private void show() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(32, 120, 32, 32);
        root.addView(line(TITLE, 26));
        root.addView(line(NOTE, 15));
        root.addView(line(ITEM, 17));
        root.addView(line(COUNT + orders, 17));
        if (orders > 0) root.addView(line(PLACED, 20));
        Button order = new Button(this);
        order.setAllCaps(false);
        order.setText(ORDER);
        order.setOnClickListener(view -> place());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = 48;
        root.addView(order, params);
        setContentView(root);
    }

    private void place() {
        orders++;
        Log.i(TAG, LOG_PLACED + orders);
        show();
    }

    private TextView line(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.BLACK);
        view.setTextSize(size);
        view.setPadding(8, 20, 8, 20);
        return view;
    }
}
