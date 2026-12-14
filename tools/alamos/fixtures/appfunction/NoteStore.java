package app.alamos.fixture.note;

import android.content.Context;
import android.content.SharedPreferences;

final class NoteStore {
    static final String FUNCTION_SAVE_NOTE = "saveNote";
    static final String FUNCTION_GET_NOTE = "getNote";
    static final String PARAMETER_TEXT = "text";
    static final String COLUMN_TEXT = "text";
    static final String COLUMN_SAVED_AT = "saved_at";
    static final String COLUMN_SOURCE = "source";
    static final String SOURCE_FUNCTION = "function";
    static final String SOURCE_SCREEN = "screen";
    private static final String FILE = "note";

    private NoteStore() {}

    static void save(Context context, String text, String source) {
        preferences(context).edit()
            .putString(COLUMN_TEXT, text)
            .putString(COLUMN_SOURCE, source)
            .putLong(COLUMN_SAVED_AT, System.currentTimeMillis())
            .commit();
    }

    static String text(Context context) {
        return preferences(context).getString(COLUMN_TEXT, "");
    }

    static String source(Context context) {
        return preferences(context).getString(COLUMN_SOURCE, "");
    }

    static long savedAt(Context context) {
        return preferences(context).getLong(COLUMN_SAVED_AT, 0L);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
