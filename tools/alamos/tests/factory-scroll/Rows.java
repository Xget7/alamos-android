package app.alamos.scrollfixture;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.view.*;
public class Rows extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        ListView list = new ListView(this);
        setContentView(list);
        list.post(() -> list.setAdapter(new BaseAdapter() {
            public int getCount() { return 8; }
            public Object getItem(int n) { return n; }
            public long getItemId(int n) { return n; }
            public View getView(int n, View old, ViewGroup parent) {
                TextView row = new TextView(Rows.this);
                row.setLayoutParams(new AbsListView.LayoutParams(-1, list.getHeight()));
                row.setText("Receipt " + (n + 1));
                row.setGravity(Gravity.CENTER);
                return row;
            }
        }));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v,int state) {}
            public void onScroll(AbsListView v,int first,int count,int total) {
                if (total > 0) android.util.Log.i("AlamosScrollFixture","display=" + getDisplay().getDisplayId() + " first=" + (first+1) + " visible=" + count);
            }
        });
    }
}
