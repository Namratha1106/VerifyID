package com.example.verifyid;

import android.net.Uri;
import android.text.TextUtils;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DocumentConsistencyChecker {

    private static final Pattern PAN_PATTERN = Pattern.compile("^[A-Z]{3}[PCHFATBLJG][A-Z][0-9]{4}[A-Z]$");
    private static final Pattern PASSPORT_PATTERN = Pattern.compile("^[A-Z][1-9][0-9]{6}$");
    private static final Pattern DL_PATTERN = Pattern.compile("^[A-Z]{2}[0-9]{2}(19|20)[0-9]{2}[0-9]{7}$");
    private static final Pattern VOTER_ID_PATTERN = Pattern.compile("^[A-Z]{3}[0-9]{7}$");
    private static final Pattern AADHAAR_12_PATTERN = Pattern.compile("^[2-9][0-9]{11}$");
    private static final Pattern MASKED_AADHAAR_PATTERN = Pattern.compile("^[X*]{8}[0-9]{4}$");
    private static final Pattern GENERIC_ID_PATTERN = Pattern.compile("^[A-Z0-9]{6,20}$");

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

    public static void check(String docName, String extractedDocNumber, String qrData, ForgeryAnalysisResult result) {
        if (result == null) {
            return;
        }

        String safeDocName = docName != null ? docName.trim() : "";
        String normalizedId = normalizeId(extractedDocNumber);
        boolean hasUsableId = isUsableId(extractedDocNumber, normalizedId);
        String maskedDisplayId = hasUsableId ? maskForDisplay(safeDocName, normalizedId) : "Not Detected";

        // 1. QR / Barcode consistency check
        checkQrConsistency(safeDocName, normalizedId, hasUsableId, maskedDisplayId, qrData, result);

        // 2. Document-type structural validation (no fabricated "passed" messages)
        if (!hasUsableId) {
            result.addFinding("Document number not detected; structural format validation could not be completed.");
            return;
        }

        switch (safeDocName) {
            case "Aadhaar Card":
                if (MASKED_AADHAAR_PATTERN.matcher(normalizedId).matches()) {
                    result.addFinding("Aadhaar masked ID format detected (" + maskedDisplayId
                            + "); checksum cannot be evaluated on masked digits.");
                } else if (AADHAAR_12_PATTERN.matcher(normalizedId).matches()) {
                    if (isValidVerhoeff(normalizedId)) {
                        result.addFinding("Aadhaar format and Verhoeff checksum passed (" + maskedDisplayId + ").");
                    } else {
                        result.addFinding("Aadhaar Verhoeff checksum failed (" + maskedDisplayId
                                + "); manual review or re-scan required.");
                    }
                } else {
                    result.addFinding("Aadhaar number format check failed; expected 12-digit or masked format.");
                }
                break;

            case "PAN Card":
                if (PAN_PATTERN.matcher(normalizedId).matches()) {
                    result.addFinding("PAN format structure passed (" + maskedDisplayId + ").");
                } else {
                    result.addFinding("PAN format check failed (" + maskedDisplayId + "); manual review required.");
                }
                break;

            case "Passport":
                if (PASSPORT_PATTERN.matcher(normalizedId).matches()) {
                    result.addFinding("Indian Passport number format passed (" + maskedDisplayId + ").");
                } else {
                    result.addFinding("Passport number format check failed (" + maskedDisplayId
                            + "); verify MRZ and issuing country manually.");
                }
                break;

            case "Driving Licence":
                if (DL_PATTERN.matcher(normalizedId).matches()) {
                    result.addFinding("Driving Licence format structure passed (" + maskedDisplayId + ").");
                } else {
                    result.addFinding("Driving Licence format check failed (" + maskedDisplayId
                            + "); manual review required.");
                }
                break;

            case "Voter ID":
                if (VOTER_ID_PATTERN.matcher(normalizedId).matches()) {
                    result.addFinding("Voter ID (EPIC) format structure passed (" + maskedDisplayId + ").");
                } else {
                    result.addFinding("Voter ID (EPIC) format check failed (" + maskedDisplayId
                            + "); manual review required.");
                }
                break;

            default:
                if (GENERIC_ID_PATTERN.matcher(normalizedId).matches()) {
                    result.addFinding("Basic alphanumeric ID sanity check passed (" + maskedDisplayId
                            + "); document-specific issuing schema not configured.");
                } else {
                    result.addFinding("Document ID failed basic alphanumeric length check; manual review required.");
                }
                break;
        }
    }

    private static void checkQrConsistency(String docName, String normalizedId, boolean hasUsableId,
                                           String maskedDisplayId, String qrData, ForgeryAnalysisResult result) {
        if (TextUtils.isEmpty(qrData) || "QR_CODE_SCAN".equalsIgnoreCase(qrData.trim())) {
            result.addFinding("No digital QR/Barcode payload detected in this document view.");
            return;
        }

        String trimmedQr = qrData.trim();
        String upperQr = trimmedQr.toUpperCase(Locale.ROOT);
        result.addFinding("QR Code / Barcode payload detected.");

        if (!hasUsableId) {
            result.addFinding("QR payload present, but document number was not extracted for cross-check; manual review required.");
            return;
        }

        if ("Aadhaar Card".equals(docName) && MASKED_AADHAAR_PATTERN.matcher(normalizedId).matches()) {
            if (trimmedQr.matches("[0-9]{100,}")) {
                result.addFinding("e-Aadhaar numeric Secure QR detected; direct text match skipped (requires Secure QR decoding and RSA verification).");
            } else {
                result.addFinding("Masked Aadhaar ID cannot be matched against raw QR text without decoded reference ID; manual review required.");
            }
            return;
        }

        if (trimmedQr.matches("[0-9]{100,}")) {
            result.addFinding("Compressed numeric Secure QR detected; raw substring match unavailable (verify via decoded QR pipeline).");
            return;
        }

        // Check Sarathi Parivahan URL QR (Base64-encoded query parameter)
        if (upperQr.contains("PARIVAHAN.GOV.IN") || upperQr.contains("SARATHI") || upperQr.contains("DLQRESULT")) {
            String qrDl = extractSarathiDlNumber(trimmedQr);
            if (!TextUtils.isEmpty(qrDl)) {
                if (normalizeId(qrDl).equals(normalizedId)) {
                    result.addFinding("Sarathi Parivahan QR licence number matches extracted document number (" + maskedDisplayId + ").");
                } else {
                    result.addFinding("MISMATCH: Sarathi Parivahan QR licence number does not match extracted document number; manual review required.");
                }
            } else {
                result.addFinding("Sarathi Parivahan QR detected, but licence parameter could not be decoded for comparison.");
            }
            return;
        }

        // Check DigiLocker JWT payload segment
        String searchableText = trimmedQr;
        if (trimmedQr.startsWith("eyJ") && trimmedQr.split("\\.").length >= 2) {
            String jwtJson = decodeJwtPayload(trimmedQr);
            if (!TextUtils.isEmpty(jwtJson)) {
                searchableText = jwtJson;
                result.addFinding("DigiLocker JWT payload decoded for ID comparison (signature not verified in this check).");
            }
        }

        if (containsBoundedNormalizedId(searchableText, normalizedId)) {
            result.addFinding("QR/Barcode payload matches document number (" + maskedDisplayId + ").");
        } else {
            result.addFinding("QR/Barcode payload present, but document number match was not confirmed; manual review required.");
        }
    }

    private static boolean containsBoundedNormalizedId(String text, String normalizedId) {
        if (TextUtils.isEmpty(text) || TextUtils.isEmpty(normalizedId)) {
            return false;
        }
        // Collapse intra-token spaces/hyphens/slashes while preserving clear delimiters
        String compact = text.toUpperCase(Locale.ROOT)
                .replaceAll("([A-Z0-9])[\\s/-]+(?=[A-Z0-9])", "$1");
        Pattern tokenPattern = Pattern.compile("(?<![A-Z0-9])" + Pattern.quote(normalizedId) + "(?![A-Z0-9])");
        if (tokenPattern.matcher(compact).find()) {
            return true;
        }
        String rawUpper = text.toUpperCase(Locale.ROOT);
        return tokenPattern.matcher(rawUpper).find();
    }

    private static String extractSarathiDlNumber(String urlStr) {
        List<String> keys = Arrays.asList("dlnum", "dlno", "dl_no", "licno", "dlNumber");
        try {
            Uri uri = Uri.parse(urlStr);
            for (String key : keys) {
                String raw = uri.getQueryParameter(key);
                if (!TextUtils.isEmpty(raw)) {
                    return decodeBase64OrPlain(raw.replace(' ', '+'));
                }
            }
        } catch (Exception ignored) {
        }
        Matcher m = Pattern.compile("(?i)(?:dlnum|dlno|dl_no|licno|dlNumber)=([^&\\s]+)").matcher(urlStr);
        if (m.find()) {
            return decodeBase64OrPlain(Uri.decode(m.group(1)).replace(' ', '+'));
        }
        return "";
    }

    private static String decodeBase64OrPlain(String value) {
        if (TextUtils.isEmpty(value)) {
            return "";
        }
        String trimmed = value.trim();
        int[] flags = {Base64.DEFAULT, Base64.URL_SAFE | Base64.NO_WRAP};
        for (int flag : flags) {
            try {
                byte[] decoded = Base64.decode(trimmed, flag);
                String str = new String(decoded, StandardCharsets.UTF_8).trim();
                if (!str.isEmpty() && str.matches("[\\x20-\\x7E]+")) {
                    return str;
                }
            } catch (Exception ignored) {
            }
        }
        return trimmed;
    }

    private static String decodeJwtPayload(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) {
                return "";
            }
            byte[] decoded = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String normalizeId(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        return raw.replaceAll("[^A-Za-z0-9*]", "").toUpperCase(Locale.ROOT);
    }

    private static boolean isUsableId(String raw, String normalized) {
        if (TextUtils.isEmpty(raw) || TextUtils.isEmpty(normalized)) {
            return false;
        }
        String upperRaw = raw.trim().toUpperCase(Locale.ROOT);
        return !"NOT DETECTED".equals(upperRaw)
                && !"N/A".equals(upperRaw)
                && !"NA".equals(upperRaw)
                && !"UNKNOWN".equals(upperRaw);
    }

    private static String maskForDisplay(String docName, String normalizedId) {
        if ("Aadhaar Card".equals(docName) || normalizedId.matches("^[0-9]{12}$")) {
            if (normalizedId.length() >= 4) {
                return "XXXX XXXX " + normalizedId.substring(normalizedId.length() - 4);
            }
            return "[REDACTED]";
        }
        return normalizedId;
    }

    private static boolean isValidVerhoeff(String digits) {
        int c = 0;
        int len = digits.length();
        for (int i = 0; i < len; i++) {
            int digit = digits.charAt(len - 1 - i) - '0';
            if (digit < 0 || digit > 9) {
                return false;
            }
            c = VERHOEFF_D[c][VERHOEFF_P[i % 8][digit]];
        }
        return c == 0;
    }
}