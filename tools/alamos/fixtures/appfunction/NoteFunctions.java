package app.alamos.fixture.note;

import app.alamos.functions.Reply;
import app.alamos.functions.service.AlamosFunctionService;
import app.alamos.functions.service.Registry;

public final class NoteFunctions extends AlamosFunctionService {
    @Override
    protected void register(Registry registry) {
        registry.add(NoteStore.FUNCTION_SAVE_NOTE, args -> {
            NoteStore.save(this, args.text(NoteStore.PARAMETER_TEXT), NoteStore.SOURCE_FUNCTION);
            return note();
        });
        registry.add(NoteStore.FUNCTION_GET_NOTE, args -> note());
    }

    private Reply note() {
        return Reply.of()
            .put(NoteStore.COLUMN_TEXT, NoteStore.text(this))
            .put(NoteStore.COLUMN_SOURCE, NoteStore.source(this))
            .put(NoteStore.COLUMN_SAVED_AT, NoteStore.savedAt(this));
    }
}
