package app.alamos.functions.service;

import android.content.res.AssetManager;
import app.alamos.functions.Format;
import app.alamos.functions.Param;
import app.alamos.functions.Spec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class SpecLoader {
    static final String ASSET = "alamos_functions.json";

    private static final String FUNCTIONS = "functions";
    private static final String ID = "id";
    private static final String PARAMS = "params";
    private static final String NAME = "name";
    private static final String FORMAT = "format";
    private static final String REQUIRED = "required";
    private static final String CHOICES = "choices";
    private static final String MANY = "many";
    private static final String UNREADABLE = "The asset " + ASSET + " is not readable.";

    private SpecLoader() {}

    static List<Spec> read(AssetManager assets) {
        try (InputStream in = assets.open(ASSET)) {
            JSONArray functions = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getJSONArray(FUNCTIONS);
            List<Spec> specs = new ArrayList<>();
            for (int index = 0; index < functions.length(); index++) specs.add(spec(functions.getJSONObject(index)));
            return specs;
        } catch (IOException | JSONException error) {
            throw new IllegalStateException(UNREADABLE, error);
        }
    }

    private static Spec spec(JSONObject function) throws JSONException {
        List<Param> params = new ArrayList<>();
        JSONArray written = function.optJSONArray(PARAMS);
        for (int index = 0; written != null && index < written.length(); index++) {
            JSONObject param = written.getJSONObject(index);
            List<String> choices = new ArrayList<>();
            JSONArray listed = param.optJSONArray(CHOICES);
            for (int choice = 0; listed != null && choice < listed.length(); choice++) choices.add(listed.getString(choice));
            params.add(new Param(
                param.getString(NAME),
                Format.of(param.getString(FORMAT)),
                param.optBoolean(REQUIRED),
                choices,
                param.optBoolean(MANY)));
        }
        return new Spec(function.getString(ID), params);
    }
}
