package com.example.verifyid;

import java.util.Locale;
import java.util.regex.Pattern;

public final class DocumentFormatRules {

    public static final Pattern PAN_PATTERN =
            Pattern.compile("^[A-Z]{3}[PCHFATBLJG][A-Z][0-9]{4}[A-Z]$");
    public static final Pattern PASSPORT_PATTERN =
            Pattern.compile("^[A-Z][1-9][0-9]{6}$");
    public static final Pattern DL_PATTERN =
            Pattern.compile("^[A-Z]{2}[0-9]{2}(19|20)[0-9]{2}[0-9]{7}$");
    public static final Pattern AADHAAR_MASKED_PATTERN =
            Pattern.compile("^[X*]{8}[0-9]{4}$");
    public static final Pattern AADHAAR_UNMASKED_PATTERN =
            Pattern.compile("^[2-9][0-9]{11}$");

    // Verhoeff dihedral group D5 multiplication table
    private static final int[][] VERHOEFF_D = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
            {1, 2, 3, 4, 0, 6, 7, 8, 9, 5},
            {2, 3, 4, 0, 1, 7, 8, 9, 5, 6},
            {3, 4, 0, 1, 2, 8, 9, 5, 6, 7},
            {4, 0, 1, 2, 3, 9, 5, 6, 7, 8},
            {5, 9, 8, 7, 6, 0, 4, 3, 2, 1},
            {6, 5, 9, 8, 7, 1, 0, 4, 3, 2},
            {7, 6, 5, 9, 8, 2, 1, 0, 4, 3},
            {8, 7, 6, 5, 9, 3, 2, 1, 0, 4},
            {9, 8, 7, 6, 5, 4, 3, 2, 1, 0}
    };

    // Verhoeff permutation table
    private static final int[][] VERHOEFF_P = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
            {1, 5, 7, 6, 2, 8, 3, 0, 9, 4},
            {5, 8, 0, 3, 7, 9, 6, 1, 4, 2},
            {8, 9, 1, 6, 0, 4, 3, 5, 2, 7},
            {9, 4, 5, 3, 1, 2, 6, 8, 7, 0},
            {4, 2, 8, 6, 5, 7, 3, 9, 0, 1},
            {2, 7, 9, 3, 8, 0, 6, 4, 1, 5},
            {7, 0, 4, 6, 9, 1, 3, 2, 5, 8}
    };

    private DocumentFormatRules() {
    }

    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        return input.replaceAll("[\\s\\-]", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValidPan(String input) {
        return PAN_PATTERN.matcher(normalize(input)).matches();
    }

    public static boolean isValidPassport(String input) {
        return PASSPORT_PATTERN.matcher(normalize(input)).matches();
    }

    public static boolean isValidDl(String input) {
        return DL_PATTERN.matcher(normalize(input)).matches();
    }

    public static boolean isMaskedAadhaar(String input) {
        return AADHAAR_MASKED_PATTERN.matcher(normalize(input)).matches();
    }

    public static boolean isUnmaskedAadhaar(String input) {
        String normalized = normalize(input);
        return AADHAAR_UNMASKED_PATTERN.matcher(normalized).matches()
                && passesVerhoeffChecksum(normalized);
    }

    public static boolean passesVerhoeffChecksum(String digits) {
        if (digits == null || digits.isEmpty()) {
            return false;
        }
        int c = 0;
        for (int i = digits.length() - 1, pos = 0; i >= 0; i--, pos++) {
            int digit = digits.charAt(i) - '0';
            if (digit < 0 || digit > 9) {
                return false;
            }
            c = VERHOEFF_D[c][VERHOEFF_P[pos % 8][digit]];
        }
        return c == 0;
    }
}