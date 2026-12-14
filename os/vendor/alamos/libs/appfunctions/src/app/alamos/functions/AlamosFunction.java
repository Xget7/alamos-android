package app.alamos.functions;

public interface AlamosFunction {
    Reply run(Args args) throws Failure;
}
