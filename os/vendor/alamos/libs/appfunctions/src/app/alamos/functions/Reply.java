package app.alamos.functions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Reply {
    public static final int MAX_TEXT = 2000;
    public static final String ITEMS = "items";
    public static final String MORE = "more";

    private final Map<String, String> fields = new LinkedHashMap<>();

    public static Reply of() {
        return new Reply();
    }

    public static Reply items(List<Reply> all) {
        List<String> kept = new ArrayList<>();
        for (Reply item : all) {
            kept.add(item.text());
            if (listed(kept, true).text().length() > MAX_TEXT) {
                kept.remove(kept.size() - 1);
                return listed(kept, true);
            }
        }
        return listed(kept, false);
    }

    public Reply put(String key, String value) {
        if (value != null) fields.put(key, quoted(value));
        return this;
    }

    public Reply put(String key, long value) {
        fields.put(key, Long.toString(value));
        return this;
    }

    public Reply put(String key, boolean value) {
        fields.put(key, Boolean.toString(value));
        return this;
    }

    public Reply put(String key, Reply value) {
        if (value != null) fields.put(key, value.text());
        return this;
    }

    public Reply put(String key, List<String> values) {
        List<String> parts = new ArrayList<>();
        for (String value : values) parts.add(quoted(value));
        fields.put(key, array(parts));
        return this;
    }

    public String text() {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            parts.add(quoted(field.getKey()) + ":" + field.getValue());
        }
        return "{" + String.join(",", parts) + "}";
    }

    private static Reply listed(List<String> items, boolean more) {
        Reply reply = new Reply();
        reply.fields.put(ITEMS, array(items));
        reply.fields.put(MORE, Boolean.toString(more));
        return reply;
    }

    private static String array(List<String> parts) {
        return "[" + String.join(",", parts) + "]";
    }

    private static String quoted(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int index = 0; index < value.length(); index++) {
            char letter = value.charAt(index);
            switch (letter) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (letter < 0x20) out.append(String.format("\\u%04x", (int) letter));
                    else out.append(letter);
            }
        }
        return out.append('"').toString();
    }
}
