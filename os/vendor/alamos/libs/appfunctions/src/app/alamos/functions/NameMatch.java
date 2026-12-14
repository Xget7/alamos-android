package app.alamos.functions;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public enum NameMatch {
    EXACT,
    PARTIAL,
    NONE;

    private static final String SPACE = " ";
    private static final String NOTHING = "";
    private static final Pattern NOT_A_LETTER_OR_DIGIT = Pattern.compile("[^\\p{L}\\p{Nd}]+");
    private static final Pattern MARK = Pattern.compile("\\p{M}+");

    public static NameMatch of(String name, String wanted) {
        String foldedName = fold(name);
        String foldedWanted = fold(wanted);
        if (foldedWanted.isEmpty()) return NONE;
        if (foldedName.equals(foldedWanted)) return EXACT;
        return eachWordStartsAFreeWord(foldedName.split(SPACE), foldedWanted.split(SPACE)) ? PARTIAL : NONE;
    }

    private static boolean eachWordStartsAFreeWord(String[] words, String[] wantedWords) {
        boolean[] used = new boolean[words.length];
        for (String wantedWord : wantedWords) {
            int free = -1;
            for (int index = 0; index < words.length && free < 0; index++) {
                if (!used[index] && words[index].startsWith(wantedWord)) free = index;
            }
            if (free < 0) return false;
            used[free] = true;
        }
        return true;
    }

    private static String fold(String text) {
        String plain = MARK.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll(NOTHING);
        return NOT_A_LETTER_OR_DIGIT.matcher(plain.toLowerCase(Locale.ROOT)).replaceAll(SPACE).trim();
    }
}
