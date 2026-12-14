package app.alamos.functions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public final class FunctionsTest {
    private static final Spec SET_ALARM = new Spec("setAlarm", List.of(
        new Param("time", Format.TIME, true, List.of(), false),
        new Param("label", Format.TEXT, false, List.of(), false),
        new Param("days", Format.CHOICE, false, List.of("mon", "tue", "wed"), true),
        new Param("on", Format.BOOL, false, List.of(), false),
        new Param("number", Format.PHONE, false, List.of(), false),
        new Param("day", Format.DATE, false, List.of(), false),
        new Param("at", Format.DATETIME, false, List.of(), false),
        new Param("minutes", Format.INT, false, List.of(), false)));

    private static Functions functions(AlamosFunction handler) {
        return new Functions(List.of(SET_ALARM), Map.of("setAlarm", handler));
    }

    private static Map<String, String> written(String... pairs) {
        Map<String, String> written = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) written.put(pairs[index], pairs[index + 1]);
        return written;
    }

    private static Failure failure(Functions functions, String id, Map<String, String> written) {
        try {
            functions.call(id, written);
        } catch (Failure failure) {
            return failure;
        }
        fail("The call gave no failure");
        return null;
    }

    @Test
    public void aCallGivesTheReplyOfTheHandlerAsJson() throws Failure {
        Functions functions = functions(args -> Reply.of()
            .put("time", args.text("time"))
            .put("hour", args.time("time").getHour())
            .put("label", args.text("label", "Alarm"))
            .put("on", args.flag("on", true)));
        assertEquals(
            "{\"time\":\"07:30\",\"hour\":7,\"label\":\"Alarm\",\"on\":true}",
            functions.call("setAlarm", written("time", " 07:30 ")));
    }

    @Test
    public void anUnknownFunctionFailsWithTheCodeOfThePlatform() {
        Failure failure = failure(functions(args -> Reply.of()), "ringBell", written());
        assertEquals(Failure.Reason.UNKNOWN_FUNCTION, failure.reason);
        assertEquals(1003, failure.code());
        assertEquals("unknown_function: The app has no function ringBell", failure.getMessage());
    }

    @Test
    public void aMissingNecessaryParameterIsInvalid() {
        Failure failure = failure(functions(args -> Reply.of()), "setAlarm", written("label", "Gym"));
        assertEquals(1001, failure.code());
        assertEquals("invalid: The parameter is necessary: time", failure.getMessage());
    }

    @Test
    public void aParameterThatTheFunctionDoesNotDefineIsInvalid() {
        Failure failure = failure(functions(args -> Reply.of()), "setAlarm", written("time", "07:30", "colour", "red"));
        assertEquals("invalid: The function has no parameter colour", failure.getMessage());
    }

    @Test
    public void aValueThatDoesNotFitItsFormatIsInvalidAndNamesTheShape() {
        Functions functions = functions(args -> Reply.of());
        assertEquals("invalid: time is not HH:MM on the 24-hour clock", failure(functions, "setAlarm", written("time", "7:30 am")).getMessage());
        assertEquals("invalid: on is not true or false", failure(functions, "setAlarm", written("time", "07:30", "on", "yes")).getMessage());
        assertEquals("invalid: day is not YYYY-MM-DD", failure(functions, "setAlarm", written("time", "07:30", "day", "2026-02-30")).getMessage());
        assertEquals("invalid: minutes is not a whole number", failure(functions, "setAlarm", written("time", "07:30", "minutes", "5.5")).getMessage());
        assertEquals(
            "invalid: days is not one or more of the listed values, with a comma between them (mon,tue,wed)",
            failure(functions, "setAlarm", written("time", "07:30", "days", "mon,sun")).getMessage());
    }

    @Test
    public void theHandlerGetsCleanTypedValues() throws Failure {
        List<Object> seen = new ArrayList<>();
        Functions functions = functions(args -> {
            seen.add(args.text("number"));
            seen.add(args.list("days"));
            seen.add(args.date("day").getDayOfMonth());
            seen.add(args.dateTime("at").getHour());
            seen.add(args.whole("minutes", 0));
            seen.add(args.has("label"));
            return Reply.of();
        });
        functions.call("setAlarm", written(
            "time", "07:30", "number", "+54 (11) 5555-0100", "days", "tue, mon", "day", "2026-12-05", "at", "2026-12-05T18:45", "minutes", "15"));
        assertEquals(List.of("+541155550100", List.of("tue", "mon"), 5, 18, 15, false), seen);
    }

    @Test
    public void aHandlerFailureKeepsItsReason() {
        Failure failure = failure(functions(args -> {
            throw Failure.ambiguous("Two contacts have the name Ana: Ana Diaz, Ana Ruiz");
        }), "setAlarm", written("time", "07:30"));
        assertEquals(Failure.Reason.AMBIGUOUS, failure.reason);
        assertEquals(3000, failure.code());
    }

    @Test
    public void aMissingPermissionIsDeniedAndAnotherErrorIsFailed() {
        assertEquals(Failure.Reason.DENIED, failure(functions(args -> {
            throw new SecurityException("no");
        }), "setAlarm", written("time", "07:30")).reason);
        assertEquals("failed: The function stopped with IllegalStateException", failure(functions(args -> {
            throw new IllegalStateException("secret detail");
        }), "setAlarm", written("time", "07:30")).getMessage());
    }

    @Test
    public void aReplyEscapesTextAndNestsObjectsAndLists() {
        assertEquals(
            "{\"label\":\"a \\\"b\\\"\\n\\\\\",\"alarm\":{\"id\":\"3\"},\"days\":[\"mon\",\"tue\"]}",
            Reply.of().put("label", "a \"b\"\n\\").put("alarm", Reply.of().put("id", "3")).put("days", List.of("mon", "tue")).text());
    }

    @Test
    public void aListReplyKeepsTheItemsThatFitAndSaysThatThereAreMore() {
        List<Reply> few = List.of(Reply.of().put("id", "1"), Reply.of().put("id", "2"));
        assertEquals("{\"items\":[{\"id\":\"1\"},{\"id\":\"2\"}],\"more\":false}", Reply.items(few).text());
        List<Reply> many = new ArrayList<>();
        for (int index = 0; index < 400; index++) many.add(Reply.of().put("name", "Contact number " + index));
        String text = Reply.items(many).text();
        assertTrue(text.length() <= Reply.MAX_TEXT);
        assertTrue(text.endsWith(",\"more\":true}"));
        assertFalse(text.contains("Contact number 399"));
    }

    @Test
    public void aResultThatIsTooLongFails() {
        Failure failure = failure(functions(args -> Reply.of().put("text", "x".repeat(Reply.MAX_TEXT))), "setAlarm", written("time", "07:30"));
        assertEquals("failed: The result is longer than 2000 characters.", failure.getMessage());
    }

    @Test
    public void eachDefinitionNeedsAHandlerAndEachHandlerADefinition() {
        try {
            new Functions(List.of(SET_ALARM), Map.of());
            fail("A definition with no handler was accepted");
        } catch (IllegalStateException expected) {
            assertEquals("A defined function has no handler: setAlarm", expected.getMessage());
        }
        try {
            new Functions(List.of(), Map.of("setAlarm", args -> Reply.of()));
            fail("A handler with no definition was accepted");
        } catch (IllegalStateException expected) {
            assertEquals("A handler has no definition: setAlarm", expected.getMessage());
        }
    }
}
