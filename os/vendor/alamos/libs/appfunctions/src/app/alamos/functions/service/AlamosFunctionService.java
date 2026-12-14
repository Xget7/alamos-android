package app.alamos.functions.service;

import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionService;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.content.pm.SigningInfo;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import app.alamos.functions.Failure;
import app.alamos.functions.Functions;
import java.lang.reflect.Array;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public abstract class AlamosFunctionService extends AppFunctionService {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Functions functions;
    private Set<String> onMain;

    protected abstract void register(Registry registry);

    @Override
    public void onCreate() {
        super.onCreate();
        Registry registry = new Registry();
        register(registry);
        functions = new Functions(SpecLoader.read(getAssets()), registry.handlers);
        onMain = registry.onMain;
    }

    @Override
    public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public final void onExecuteFunction(
            ExecuteAppFunctionRequest request,
            String callingPackage,
            SigningInfo callingPackageSigningInfo,
            CancellationSignal cancellationSignal,
            OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        String id = request.getFunctionIdentifier();
        Map<String, String> written = written(request.getParameters());
        if (onMain.contains(id)) {
            run(id, written, callback);
            return;
        }
        Future<?> job = worker.submit(() -> run(id, written, callback));
        cancellationSignal.setOnCancelListener(() -> job.cancel(true));
    }

    private void run(String id, Map<String, String> written, OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        try {
            String text = functions.call(id, written);
            callback.onResult(new ExecuteAppFunctionResponse(
                new GenericDocument.Builder<>("", "", "")
                    .setPropertyString(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE, text)
                    .build()));
        } catch (Failure failure) {
            callback.onError(new AppFunctionException(failure.code(), failure.getMessage()));
        }
    }

    private static Map<String, String> written(GenericDocument parameters) {
        Map<String, String> written = new LinkedHashMap<>();
        for (String name : parameters.getPropertyNames()) {
            Object values = parameters.getProperty(name);
            if (values == null || !values.getClass().isArray() || Array.getLength(values) == 0) continue;
            written.put(name, String.valueOf(Array.get(values, 0)));
        }
        return written;
    }
}
