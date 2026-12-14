package app.alamos.functions;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public enum Format {
    TEXT("text", "text of 1 to 2000 characters"),
    INT("int", "a whole number"),
    BOOL("bool", "true or false"),
    TIME("time", "HH:MM on the 24-hour clock"),
    DATE("date", "YYYY-MM-DD"),
    DATETIME("datetime", "YYYY-MM-DDTHH:MM in the time zone of the phone"),
    PHONE("phone", "a phone number"),
    ID("id", "an id that a function of this app returned"),
    CHOICE("choice", "one of the listed values");

    public static final int MAX_TEXT = 2000;
    public static final int MAX_ID = 200;
    public static final String LIST_SEPARATOR = ",";
    public static final String TRUE = "true";
    public static final String FALSE = "false";
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm");

    private static final Pattern WHOLE = Pattern.compile("-?\\d{1,9}");
    private static final Pattern CLOCK = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final Pattern NUMBER = Pattern.compile("\\+?[\\d*#]{2,20}");
    private static final Pattern NUMBER_FILL = Pattern.compile("[\\s().-]");
    private static final String NOT = " is not ";

    public final String word;
    public final String shape;

    Format(String word, String shape) {
        this.word = word;
        this.shape = shape;
    }

    public static Format of(String word) {
        for (Format format : values()) {
            if (format.word.equals(word)) return format;
        }
        throw new IllegalArgumentException(word);
    }

    String clean(Param param, String written) throws Failure {
        String value = written.trim();
        switch (this) {
            case TEXT:
                if (value.isEmpty() || value.length() > MAX_TEXT) throw wrong(param);
                return value;
            case INT:
                if (!WHOLE.matcher(value).matches()) throw wrong(param);
                return value;
            case BOOL:
                if (!TRUE.equals(value) && !FALSE.equals(value)) throw wrong(param);
                return value;
            case TIME:
                if (!CLOCK.matcher(value).matches()) throw wrong(param);
                return value;
            case DATE:
                try {
                    return LocalDate.parse(value).toString();
                } catch (DateTimeParseException error) {
                    throw wrong(param);
                }
            case DATETIME:
                try {
                    return LocalDateTime.parse(value, DATE_TIME).format(DATE_TIME);
                } catch (DateTimeParseException error) {
                    throw wrong(param);
                }
            case PHONE:
                String number = NUMBER_FILL.matcher(value).replaceAll("");
                if (!NUMBER.matcher(number).matches()) throw wrong(param);
                return number;
            case ID:
                if (value.isEmpty() || value.length() > MAX_ID) throw wrong(param);
                return value;
            default:
                return choice(param, value);
        }
    }

    private static String choice(Param param, String value) throws Failure {
        if (!param.many) {
            if (!param.choices.contains(value)) throw wrong(param);
            return value;
        }
        Set<String> chosen = new LinkedHashSet<>();
        for (String part : value.split(LIST_SEPARATOR)) {
            String one = part.trim();
            if (!param.choices.contains(one) || !chosen.add(one)) throw wrong(param);
        }
        List<String> ordered = new ArrayList<>(chosen);
        return String.join(LIST_SEPARATOR, ordered);
    }

    private static Failure wrong(Param param) {
        return Failure.invalid(param.name + NOT + param.shape());
    }
}
