package app.alamos.functions.service;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import app.alamos.functions.Failure;
import app.alamos.functions.NameMatch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ContactNumbers {
    public static final class Match {
        public final String name;
        public final String number;

        Match(String name, String number) {
            this.name = name;
            this.number = number;
        }
    }

    private static final class Candidate {
        final String name;
        final List<Numbered> numbers = new ArrayList<>();

        Candidate(String name) {
            this.name = name;
        }
    }

    private static final class Numbered {
        final String number;
        final int type;
        final String label;
        final boolean primary;

        Numbered(String number, int type, String label, boolean primary) {
            this.number = number;
            this.type = type;
            this.label = label;
            this.primary = primary;
        }
    }

    private static final String[] PROJECTION = {
        Phone.CONTACT_ID,
        Phone.DISPLAY_NAME,
        Phone.NUMBER,
        Phone.TYPE,
        Phone.LABEL,
        Phone.IS_SUPER_PRIMARY,
    };
    private static final int CONTACT_ID = 0;
    private static final int DISPLAY_NAME = 1;
    private static final int NUMBER = 2;
    private static final int TYPE = 3;
    private static final int LABEL = 4;
    private static final int IS_SUPER_PRIMARY = 5;

    private static final String NO_PERMISSION = "The app does not have the READ_CONTACTS permission.";
    private static final String NO_ANSWER = "The contacts provider did not answer the query.";
    private static final String NO_CONTACT = "No contact with a phone number has the name %s.";
    private static final String MORE_THAN_ONE_CONTACT = "More than one contact has the name %s: %s.";
    private static final String MORE_THAN_ONE_NUMBER = "The contact %s has more than one number: %s.";
    private static final String LIST_SEPARATOR = ", ";
    private static final String TYPED_NUMBER = "%s %s";
    private static final int MAX_CANDIDATES = 5;

    private ContactNumbers() {}

    public static Match find(Context context, String name) throws Failure {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            throw Failure.denied(NO_PERMISSION);
        }
        Map<Long, Candidate> exact = new LinkedHashMap<>();
        Map<Long, Candidate> partial = new LinkedHashMap<>();
        Uri uri = Phone.CONTENT_FILTER_URI.buildUpon().appendPath(name).build();
        try (Cursor cursor = context.getContentResolver().query(uri, PROJECTION, null, null, null)) {
            if (cursor == null) throw Failure.unavailable(NO_ANSWER);
            while (cursor.moveToNext()) {
                String foundName = cursor.getString(DISPLAY_NAME);
                String foundNumber = cursor.getString(NUMBER);
                if (foundName == null || foundNumber == null || foundNumber.isEmpty()) continue;
                NameMatch match = NameMatch.of(foundName, name);
                if (match == NameMatch.NONE) continue;
                (match == NameMatch.EXACT ? exact : partial)
                    .computeIfAbsent(cursor.getLong(CONTACT_ID), id -> new Candidate(foundName))
                    .numbers.add(new Numbered(
                        foundNumber,
                        cursor.getInt(TYPE),
                        cursor.getString(LABEL),
                        cursor.getInt(IS_SUPER_PRIMARY) != 0));
            }
        }
        Map<Long, Candidate> matches = exact.isEmpty() ? partial : exact;
        if (matches.isEmpty()) throw Failure.notFound(String.format(NO_CONTACT, name));
        if (matches.size() > 1) {
            throw Failure.ambiguous(String.format(MORE_THAN_ONE_CONTACT, name, names(matches)));
        }
        Candidate candidate = matches.values().iterator().next();
        return new Match(candidate.name, number(context, candidate));
    }

    private static String number(Context context, Candidate candidate) throws Failure {
        for (Numbered numbered : candidate.numbers) {
            if (numbered.primary) return numbered.number;
        }
        String first = candidate.numbers.get(0).number;
        String country = country(context);
        for (Numbered numbered : candidate.numbers) {
            if (!PhoneNumberUtils.areSamePhoneNumber(first, numbered.number, country)) {
                throw Failure.ambiguous(
                    String.format(MORE_THAN_ONE_NUMBER, candidate.name, typed(context, candidate.numbers)));
            }
        }
        return first;
    }

    private static String country(Context context) {
        String network = context.getSystemService(TelephonyManager.class).getNetworkCountryIso();
        return (network.isEmpty() ? Locale.getDefault().getCountry() : network).toUpperCase(Locale.ROOT);
    }

    private static String names(Map<Long, Candidate> matches) {
        List<String> names = new ArrayList<>();
        for (Candidate candidate : matches.values()) {
            if (names.size() == MAX_CANDIDATES) break;
            names.add(candidate.name);
        }
        return String.join(LIST_SEPARATOR, names);
    }

    private static String typed(Context context, List<Numbered> numbers) {
        List<String> typed = new ArrayList<>();
        for (Numbered numbered : numbers) {
            CharSequence label = Phone.getTypeLabel(context.getResources(), numbered.type, numbered.label);
            typed.add(String.format(TYPED_NUMBER, label, numbered.number));
        }
        return String.join(LIST_SEPARATOR, typed);
    }
}
