package app.alamos.functions;

import java.util.List;

public final class Spec {
    public final String id;
    public final List<Param> params;

    public Spec(String id, List<Param> params) {
        this.id = id;
        this.params = List.copyOf(params);
    }

    Param param(String name) {
        for (Param param : params) {
            if (param.name.equals(name)) return param;
        }
        return null;
    }
}
