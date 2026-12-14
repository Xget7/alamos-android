package app.alamos.functions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Functions {
    private static final String NO_FUNCTION = "The app has no function ";
    private static final String NO_HANDLER = "A defined function has no handler: ";
    private static final String NO_DEFINITION = "A handler has no definition: ";
    private static final String TOO_LONG = "The result is longer than " + Reply.MAX_TEXT + " characters.";
    private static final String NO_PERMISSION = "The app does not have the permission for this function.";
    private static final String STOPPED = "The function stopped with ";

    private final Map<String, Spec> specs = new LinkedHashMap<>();
    private final Map<String, AlamosFunction> handlers;

    public Functions(List<Spec> defined, Map<String, AlamosFunction> handlers) {
        for (Spec spec : defined) {
            if (!handlers.containsKey(spec.id)) throw new IllegalStateException(NO_HANDLER + spec.id);
            specs.put(spec.id, spec);
        }
        for (String id : handlers.keySet()) {
            if (!specs.containsKey(id)) throw new IllegalStateException(NO_DEFINITION + id);
        }
        this.handlers = Map.copyOf(handlers);
    }

    public Set<String> ids() {
        return specs.keySet();
    }

    public String call(String id, Map<String, String> written) throws Failure {
        Spec spec = specs.get(id);
        if (spec == null) throw new Failure(Failure.Reason.UNKNOWN_FUNCTION, NO_FUNCTION + id);
        Args args = Args.check(spec, written);
        String text;
        try {
            text = handlers.get(id).run(args).text();
        } catch (SecurityException error) {
            throw Failure.denied(NO_PERMISSION);
        } catch (RuntimeException error) {
            throw Failure.failed(STOPPED + error.getClass().getSimpleName());
        }
        if (text.length() > Reply.MAX_TEXT) throw Failure.failed(TOO_LONG);
        return text;
    }
}
