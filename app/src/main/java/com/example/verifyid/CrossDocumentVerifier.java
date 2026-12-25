package com.example.verifyid;

import android.content.Context;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CrossDocumentVerifier {

    private static final Pattern DMY_PATTERN = Pattern.compile("^(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})$");
    private static final Pattern YMD_PATTERN = Pattern.compile("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})$");
    private static final Pattern YEAR_ONLY_PATTERN = Pattern.compile("^(19|20)\\d{2}$");

    private enum MatchOutcome {
        EXACT_MATCH,
        PARTIAL_MATCH,
        MISMATCH,
        NOT_COMPARABLE
    }

    private static class ParsedDob {
        final int year;
        final int month;
        final int day;
        final boolean yearOnly;

        ParsedDob(int year, int month, int day, boolean yearOnly) {
            this.year = year;
            this.month = month;
            this.day = day;
            this.yearOnly = yearOnly;
        }
    }

    public static CrossVerificationResult verifyDocuments(Context context, String sessionId, long currentDocumentId) {
        if (context == null) {
            CrossVerificationResult empty = new CrossVerificationResult();
            empty.setDocumentCount(0);
            empty.setMode(CrossVerificationResult.Mode.SINGLE_DOCUMENT);
            empty.addFinding("Cross-document verification skipped: application context unavailable.");
            return empty;
        }
        long activeUserId = new SessionManager(context).getUserId();
        return verifyDocuments(context, sessionId, currentDocumentId, activeUserId);
    }

    public static CrossVerificationResult verifyDocuments(Context context, String sessionId,
                                                          long currentDocumentId, long activeUserId) {
        CrossVerificationResult result = new CrossVerificationResult();

        if (context == null || activeUserId <= 0) {
            result.setDocumentCount(0);
            result.setMode(CrossVerificationResult.Mode.SINGLE_DOCUMENT);
            result.addFinding("Cross-document verification skipped: no active user session.");
            return result;
        }

        if (isPlaceholderSessionId(sessionId)) {
            result.setDocumentCount(currentDocumentId > 0 ? 1 : 0);
            result.setMode(CrossVerificationResult.Mode.SINGLE_DOCUMENT);
            result.addFinding("Not Applicable – Unique verification session ID not available.");
            return result;
        }

        DatabaseHelper db = DatabaseHelper.getInstance(context);
        List<DatabaseHelper.DocumentRecordModel> rawDocs = db.getDocumentsForSession(sessionId);

        // Filter strictly to records owned by activeUserId
        List<DatabaseHelper.DocumentRecordModel> userSessionDocs = new ArrayList<>();
        if (rawDocs != null) {
            for (DatabaseHelper.DocumentRecordModel doc : rawDocs) {
                if (doc != null && db.getDocumentById(doc.documentId, activeUserId) != null) {
                    userSessionDocs.add(doc);
                }
            }
        }

        int count = userSessionDocs.size();
        result.setDocumentCount(count);

        if (count <= 1) {
            result.setMode(CrossVerificationResult.Mode.SINGLE_DOCUMENT);
            result.addFinding("Not Applicable – Only one document available in current verification session.");
            return result;
        }

        if (db.getDocumentById(currentDocumentId, activeUserId) == null) {
            result.setMode(CrossVerificationResult.Mode.SINGLE_DOCUMENT);
            result.addFinding("Cross-document comparison skipped: active document not found for current user.");
            return result;
        }

        result.setMode(CrossVerificationResult.Mode.CROSS_DOCUMENT);
        result.addFinding("Comparing common fields (Name, DOB) across " + count + " documents in current session.");

        DatabaseHelper.OcrRecordModel currentOcr = db.getOcrResultForDocument(currentDocumentId, activeUserId);
        if (currentOcr == null) {
            result.addFinding("Cross-document comparison inconclusive: OCR fields unavailable for the active document.");
            return result;
        }

        String currentName = currentOcr.extractedName != null ? currentOcr.extractedName.trim() : "";
        String currentDob = currentOcr.extractedDob != null ? currentOcr.extractedDob.trim() : "";

        int comparedNamePairs = 0;
        int matchedNamePairs = 0;
        int partialNamePairs = 0;
        int nameMismatches = 0;

        int comparedDobPairs = 0;
        int matchedDobPairs = 0;
        int partialDobPairs = 0;
        int dobMismatches = 0;

        for (DatabaseHelper.DocumentRecordModel doc : userSessionDocs) {
            if (doc.documentId == currentDocumentId) {
                continue;
            }
            DatabaseHelper.OcrRecordModel otherOcr = db.getOcrResultForDocument(doc.documentId, activeUserId);
            if (otherOcr == null) {
                result.addFinding("Skipped peer document (" + safeLabel(doc.documentType) + "): OCR data unavailable.");
                continue;
            }

            String peerType = safeLabel(doc.documentType);
            String otherName = otherOcr.extractedName != null ? otherOcr.extractedName.trim() : "";
            String otherDob = otherOcr.extractedDob != null ? otherOcr.extractedDob.trim() : "";

            // 1. Name comparison
            MatchOutcome nameOutcome = evaluateNameMatch(currentName, otherName);
            if (nameOutcome != MatchOutcome.NOT_COMPARABLE) {
                comparedNamePairs++;
                if (nameOutcome == MatchOutcome.EXACT_MATCH) {
                    matchedNamePairs++;
                } else if (nameOutcome == MatchOutcome.PARTIAL_MATCH) {
                    partialNamePairs++;
                    result.addFinding("Partial Name match with " + peerType + ": '" + currentName
                            + "' vs '" + otherName + "' (confirm initials/OCR characters manually).");
                } else {
                    nameMismatches++;
                    result.addDiscrepancy("Name mismatch between documents: '" + currentName
                            + "' vs '" + otherName + "' (" + peerType + ").");
                }
            }

            // 2. DOB comparison
            MatchOutcome dobOutcome = evaluateDobMatch(currentDob, otherDob);
            if (dobOutcome != MatchOutcome.NOT_COMPARABLE) {
                comparedDobPairs++;
                if (dobOutcome == MatchOutcome.EXACT_MATCH) {
                    matchedDobPairs++;
                } else if (dobOutcome == MatchOutcome.PARTIAL_MATCH) {
                    partialDobPairs++;
                    result.addFinding("Partial DOB match (year only) with " + peerType + ": '" + currentDob
                            + "' vs '" + otherDob + "'.");
                } else {
                    dobMismatches++;
                    result.addDiscrepancy("DOB mismatch between documents: '" + currentDob
                            + "' vs '" + otherDob + "' (" + peerType + ").");
                }
            }
        }

        // Honest summary findings (never claim "verified" when zero fields were comparable)
        if (comparedNamePairs == 0 && comparedDobPairs == 0) {
            result.addFinding("Cross-document comparison inconclusive: comparable Name/DOB fields were not detected across session documents.");
            return result;
        }

        if (comparedNamePairs > 0 && nameMismatches == 0) {
            if (partialNamePairs == 0) {
                result.addFinding("Name Consistency: Matched across " + matchedNamePairs + " peer comparison(s).");
            } else {
                result.addFinding("Name Consistency: " + matchedNamePairs + " exact match(es), "
                        + partialNamePairs + " partial match(es) needing manual confirmation.");
            }
        } else if (comparedNamePairs == 0) {
            result.addFinding("Name Consistency: Not comparable (missing Name in one or more documents).");
        }

        if (comparedDobPairs > 0 && dobMismatches == 0) {
            if (partialDobPairs == 0) {
                result.addFinding("DOB Consistency: Matched across " + matchedDobPairs + " peer comparison(s).");
            } else {
                result.addFinding("DOB Consistency: " + matchedDobPairs + " exact match(es), "
                        + partialDobPairs + " year-only match(es).");
            }
        } else if (comparedDobPairs == 0) {
            result.addFinding("DOB Consistency: Not comparable (missing or unparseable DOB in one or more documents).");
        }

        return result;
    }

    private static boolean isPlaceholderSessionId(String sessionId) {
        if (TextUtils.isEmpty(sessionId)) {
            return true;
        }
        String upper = sessionId.trim().toUpperCase(Locale.ROOT);
        return "OCR_SESSION".equals(upper)
                || "DEFAULT".equals(upper)
                || "UNKNOWN".equals(upper)
                || "NONE".equals(upper);
    }

    private static String safeLabel(String docType) {
        return TextUtils.isEmpty(docType) ? "Document" : docType.trim();
    }

    private static MatchOutcome evaluateNameMatch(String rawA, String rawB) {
        String a = normalizeName(rawA);
        String b = normalizeName(rawB);
        if (TextUtils.isEmpty(a) || TextUtils.isEmpty(b)) {
            return MatchOutcome.NOT_COMPARABLE;
        }
        if (a.equals(b)) {
            return MatchOutcome.EXACT_MATCH;
        }

        String[] tokensA = a.split(" ");
        String[] tokensB = b.split(" ");

        // Reordered full name tokens (e.g., Passport "SURNAME GIVEN" vs Aadhaar "GIVEN SURNAME")
        if (tokensA.length == tokensB.length && tokensA.length > 1) {
            String[] sortedA = tokensA.clone();
            String[] sortedB = tokensB.clone();
            Arrays.sort(sortedA);
            Arrays.sort(sortedB);
            if (Arrays.equals(sortedA, sortedB)) {
                return MatchOutcome.EXACT_MATCH;
            }
        }

        // Initial/middle-name subset tolerance (flagged as partial for human confirmation)
        if (hasInitialOrSubsetMatch(tokensA, tokensB) || hasInitialOrSubsetMatch(tokensB, tokensA)) {
            return MatchOutcome.PARTIAL_MATCH;
        }

        // Minor OCR character confusion check
        int maxLen = Math.max(a.length(), b.length());
        if (maxLen >= 6) {
            double similarity = 1.0 - ((double) levenshteinDistance(a, b) / maxLen);
            if (similarity >= 0.85) {
                return MatchOutcome.PARTIAL_MATCH;
            }
        }

        return MatchOutcome.MISMATCH;
    }

    private static boolean hasInitialOrSubsetMatch(String[] shorter, String[] longer) {
        if (shorter.length < 2 || longer.length < shorter.length) {
            return false;
        }
        boolean[] used = new boolean[longer.length];
        int fullMatches = 0;
        for (String sTok : shorter) {
            boolean matched = false;
            for (int j = 0; j < longer.length; j++) {
                if (used[j]) continue;
                String lTok = longer[j];
                if (sTok.equals(lTok)) {
                    used[j] = true;
                    matched = true;
                    if (sTok.length() >= 3) fullMatches++;
                    break;
                } else if (sTok.length() == 1 && lTok.startsWith(sTok)) {
                    used[j] = true;
                    matched = true;
                    break;
                } else if (lTok.length() == 1 && sTok.startsWith(lTok)) {
                    used[j] = true;
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        // Require at least one full token match (length >= 3) so pure initials cannot collide
        return fullMatches >= 1;
    }

    private static String normalizeName(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("NOT DETECTED".equals(upper) || "N/A".equals(upper) || "NA".equals(upper) || "UNKNOWN".equals(upper)) {
            return "";
        }
        String cleaned = upper.replaceAll("[^A-Z\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned.length() >= 2 ? cleaned : "";
    }

    private static MatchOutcome evaluateDobMatch(String rawA, String rawB) {
        ParsedDob a = parseDob(rawA);
        ParsedDob b = parseDob(rawB);
        if (a == null || b == null) {
            return MatchOutcome.NOT_COMPARABLE;
        }
        if (a.year != b.year) {
            return MatchOutcome.MISMATCH;
        }
        if (a.yearOnly || b.yearOnly) {
            return MatchOutcome.PARTIAL_MATCH;
        }
        return (a.month == b.month && a.day == b.day) ? MatchOutcome.EXACT_MATCH : MatchOutcome.MISMATCH;
    }

    private static ParsedDob parseDob(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return null;
        }
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        if ("NOT DETECTED".equals(trimmed) || "N/A".equals(trimmed) || "NA".equals(trimmed) || "UNKNOWN".equals(trimmed)) {
            return null;
        }
        trimmed = trimmed.replaceAll("^(DOB|YOB|YEAR OF BIRTH|DATE OF BIRTH)\\s*:?\\s*", "").trim();

        Matcher ymd = YMD_PATTERN.matcher(trimmed);
        if (ymd.matches()) {
            int year = Integer.parseInt(ymd.group(1));
            int month = Integer.parseInt(ymd.group(2));
            int day = Integer.parseInt(ymd.group(3));
            return isValidDate(year, month, day) ? new ParsedDob(year, month, day, false) : null;
        }

        Matcher dmy = DMY_PATTERN.matcher(trimmed);
        if (dmy.matches()) {
            int day = Integer.parseInt(dmy.group(1));
            int month = Integer.parseInt(dmy.group(2));
            int year = Integer.parseInt(dmy.group(3));
            return isValidDate(year, month, day) ? new ParsedDob(year, month, day, false) : null;
        }

        Matcher yearOnly = YEAR_ONLY_PATTERN.matcher(trimmed);
        if (yearOnly.matches()) {
            int year = Integer.parseInt(trimmed);
            return (year >= 1900 && year <= 2100) ? new ParsedDob(year, 0, 0, true) : null;
        }

        return null;
    }

    private static boolean isValidDate(int year, int month, int day) {
        if (year < 1900 || year > 2100 || month < 1 || month > 12 || day < 1) {
            return false;
        }
        int maxDay;
        switch (month) {
            case 2:
                boolean leap = (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0);
                maxDay = leap ? 29 : 28;
                break;
            case 4:
            case 6:
            case 9:
            case 11:
                maxDay = 30;
                break;
            default:
                maxDay = 31;
                break;
        }
        return day <= maxDay;
    }

    private static int levenshteinDistance(String s1, String s2) {
        int len1 = s1.length();
        int len2 = s2.length();
        int[] prev = new int[len2 + 1];
        int[] curr = new int[len2 + 1];

        for (int j = 0; j <= len2; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= len1; i++) {
            curr[0] = i;
            for (int j = 1; j <= len2; j++) {
                int cost = (s1.charAt(i - 1) == s2.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[len2];
    }
}