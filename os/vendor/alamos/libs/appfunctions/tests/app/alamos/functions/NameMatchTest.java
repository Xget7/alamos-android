package app.alamos.functions;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class NameMatchTest {
    @Test
    public void theSameNameWithoutRegardToCaseAccentsAndPunctuationIsExact() {
        assertEquals(NameMatch.EXACT, NameMatch.of("José  Pérez", "jose perez"));
        assertEquals(NameMatch.EXACT, NameMatch.of("Ana-María", "ANA MARIA"));
    }

    @Test
    public void wordsThatStartWordsOfTheNameInAnyOrderArePartial() {
        assertEquals(NameMatch.PARTIAL, NameMatch.of("Juani Pérez", "juani"));
        assertEquals(NameMatch.PARTIAL, NameMatch.of("Juan Ignacio Pérez", "perez juan"));
    }

    @Test
    public void aWordThatStartsNoFreeWordOfTheNameIsNoMatch() {
        assertEquals(NameMatch.NONE, NameMatch.of("Juan Pérez", "uan"));
        assertEquals(NameMatch.NONE, NameMatch.of("Juan Ignacio Pérez", "juani"));
        assertEquals(NameMatch.NONE, NameMatch.of("Juan Pérez", "juan juan"));
        assertEquals(NameMatch.NONE, NameMatch.of("Juan Pérez", "juan lopez"));
    }

    @Test
    public void aNameWithNoLettersOrDigitsIsNoMatch() {
        assertEquals(NameMatch.NONE, NameMatch.of("Juan", " - "));
        assertEquals(NameMatch.NONE, NameMatch.of("", ""));
    }
}
