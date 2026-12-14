package app.alamos.functions.service;

import app.alamos.functions.AlamosFunction;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class Registry {
    private static final String TWICE = "A function is registered two times: ";

    final Map<String, AlamosFunction> handlers = new LinkedHashMap<>();
    final Set<String> onMain = new LinkedHashSet<>();

    public Registry add(String id, AlamosFunction function) {
        if (handlers.put(id, function) != null) throw new IllegalStateException(TWICE + id);
        return this;
    }

    public Registry addOnMain(String id, AlamosFunction function) {
        add(id, function);
        onMain.add(id);
        return this;
    }
}
