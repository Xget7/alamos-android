package app.alamos.functions;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Args {
    private static final String UNKNOWN = "The function has no parameter ";
    private static final String MISSING = "The parameter is necessary: ";

    private final Spec spec;
    private final Map<String, String> values;

    private Args(Spec spec, Map<String, String> values) {
        this.spec = spec;
        this.values = values;
    }

    static Args check(Spec spec, Map<String, String> written) throws Failure {
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : written.entrySet()) {
            Param param = spec.param(entry.getKey());
            if (param == null) throw Failure.invalid(UNKNOWN + entry.getKey());
            if (entry.getValue() == null) continue;
            values.put(param.name, param.format.clean(param, entry.getValue()));
        }
        for (Param param : spec.params) {
            if (param.required && !values.containsKey(param.name)) throw Failure.invalid(MISSING + param.name);
        }
        return new Args(spec, values);
    }

    public boolean has(String name) {
        return values.containsKey(declared(name));
    }

    public String text(String name) {
        return values.get(declared(name));
    }

    public String text(String name, String fallback) {
        return has(name) ? text(name) : fallback;
    }

    public int whole(String name, int fallback) {
        return has(name) ? Integer.parseInt(text(name)) : fallback;
    }

    public boolean flag(String name, boolean fallback) {
        return has(name) ? Format.TRUE.equals(text(name)) : fallback;
    }

    public LocalTime time(String name) {
        return has(name) ? LocalTime.parse(text(name)) : null;
    }

    public LocalDate date(String name) {
        return has(name) ? LocalDate.parse(text(name)) : null;
    }

    public LocalDateTime dateTime(String name) {
        return has(name) ? LocalDateTime.parse(text(name), Format.DATE_TIME) : null;
    }

    public List<String> list(String name) {
        return has(name) ? Arrays.asList(text(name).split(Format.LIST_SEPARATOR)) : List.of();
    }

    private String declared(String name) {
        if (spec.param(name) == null) throw new IllegalArgumentException(name);
        return name;
    }
}
