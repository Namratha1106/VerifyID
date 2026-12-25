package com.example.verifyid;

import java.util.Locale;

public final class VerificationStatusHelper {

    public enum UiStatus {
        ACCEPTED,
        PENDING,
        MANUAL_REVIEW,
        REJECTED
    }

    private VerificationStatusHelper() {
    }

    public static UiStatus parse(String rawStatus) {
        if (rawStatus == null || rawStatus.trim().isEmpty()) {
            return UiStatus.PENDING;
        }
        String s = rawStatus.trim().toUpperCase(Locale.ROOT);
        if (s.startsWith("ACCEPTED")) {
            return UiStatus.ACCEPTED;
        }
        if (s.startsWith("PENDING")) {
            return UiStatus.PENDING;
        }
        if (s.startsWith("NEEDS_MANUAL_REVIEW") || s.startsWith("MANUAL_REVIEW")) {
            return UiStatus.MANUAL_REVIEW;
        }
        return UiStatus.REJECTED; // fail closed
    }

    public static boolean isAccepted(String rawStatus) {
        return parse(rawStatus) == UiStatus.ACCEPTED;
    }
}
