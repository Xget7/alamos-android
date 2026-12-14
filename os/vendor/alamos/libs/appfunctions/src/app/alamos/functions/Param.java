package app.alamos.functions;

import java.util.List;

public final class Param {
    private static final String OPEN = " (";
    private static final String CLOSE = ")";
    private static final String MANY = "one or more of the listed values, with a comma between them";

    public final String name;
    public final Format format;
    public final boolean required;
    public final List<String> choices;
    public final boolean many;

    public Param(String name, Format format, boolean required, List<String> choices, boolean many) {
        this.name = name;
        this.format = format;
        this.required = required;
        this.choices = List.copyOf(choices);
        this.many = many;
    }

    public String shape() {
        if (format != Format.CHOICE) return format.shape;
        return (many ? MANY : format.shape) + OPEN + String.join(Format.LIST_SEPARATOR, choices) + CLOSE;
    }
}
