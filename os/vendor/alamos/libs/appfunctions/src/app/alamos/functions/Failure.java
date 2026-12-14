package app.alamos.functions;

public final class Failure extends Exception {
    public enum Reason {
        INVALID("invalid", 1001),
        UNKNOWN_FUNCTION("unknown_function", 1003),
        NOT_FOUND("not_found", 3000),
        AMBIGUOUS("ambiguous", 3000),
        DENIED("denied", 3000),
        UNAVAILABLE("unavailable", 3000),
        FAILED("failed", 3000);

        public final String word;
        public final int code;

        Reason(String word, int code) {
            this.word = word;
            this.code = code;
        }
    }

    private static final long serialVersionUID = 1L;
    private static final String SEPARATOR = ": ";

    public final Reason reason;

    public Failure(Reason reason, String detail) {
        super(reason.word + SEPARATOR + detail);
        this.reason = reason;
    }

    public static Failure invalid(String detail) {
        return new Failure(Reason.INVALID, detail);
    }

    public static Failure notFound(String detail) {
        return new Failure(Reason.NOT_FOUND, detail);
    }

    public static Failure ambiguous(String detail) {
        return new Failure(Reason.AMBIGUOUS, detail);
    }

    public static Failure denied(String detail) {
        return new Failure(Reason.DENIED, detail);
    }

    public static Failure unavailable(String detail) {
        return new Failure(Reason.UNAVAILABLE, detail);
    }

    public static Failure failed(String detail) {
        return new Failure(Reason.FAILED, detail);
    }

    public int code() {
        return reason.code;
    }
}
