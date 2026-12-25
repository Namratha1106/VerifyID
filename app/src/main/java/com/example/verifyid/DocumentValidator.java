package com.example.verifyid;

import android.text.TextUtils;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DocumentValidator {

    public static class ValidationResult {
        public final boolean isAuthentic;
        public final String detectedDocType;
        public final int score;
        public final String status; // "ACCEPTED", "NEEDS_MANUAL_REVIEW", or "REJECTED"
        public final String reason;

        public ValidationResult(boolean isAuthentic, String detectedDocType, int score,
                                String status, String reason) {
            this.isAuthentic = isAuthentic;
            this.detectedDocType = detectedDocType;
            this.score = score;
            this.status = status;
            this.reason = reason;
        }
    }

    // Valid Indian State & UT RTO Codes (Driving Licence)
    private static final Set<String> VALID_RTO_STATES = new HashSet<>(Arrays.asList(
            "AN", "AP", "AR", "AS", "BR", "CG", "CH", "DD", "DL", "DN",
            "GA", "GJ", "HP", "HR", "JH", "JK", "KA", "KL", "LA", "LD",
            "MH", "ML", "MN", "MP", "MZ", "NL", "OD", "OR", "PB", "PY",
            "RJ", "SK", "TN", "TR", "TS", "UK", "UA", "UP", "WB"
    ));

    // Precompiled patterns
    private static final Pattern SARATHI_ENCRYPTED_DL_QR = Pattern.compile(
            "\\[\\s*\"5005\"\\s*,\\s*\"\\d+\"\\s*,\\s*\"Y\"\\s*,\\s*\"[A-Za-z0-9+/=\\\\]{40,}\""
    );
    private static final Pattern DATE_PATTERN = Pattern.compile("\\b\\d{2}[-/]\\d{2}[-/]\\d{4}\\b");
    private static final Pattern STRICT_DOB_PATTERN = Pattern.compile(
            "\\b(0[1-9]|[12][0-9]|3[01])/(0[1-9]|1[0-2])/(19|20)\\d{2}\\b");
    private static final Pattern GENDER_PATTERN = Pattern.compile(
            "\\b(MALE|FEMALE|TRANSGENDER)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern AADHAAR_FINDER_PATTERN = Pattern.compile(
            "\\b[2-9]\\d{3}\\s*\\d{4}\\s*\\d{4}\\b");
    private static final Pattern AADHAAR_MASKED_FINDER_PATTERN = Pattern.compile(
            "\\b[X*]{4}\\s*[X*]{4}\\s*\\d{4}\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECURE_NUMERIC_QR_PATTERN = Pattern.compile("^\\d{100,}$");
    private static final Pattern XML_UID_ATTR_PATTERN = Pattern.compile(
            "\\buid\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAN_FINDER_PATTERN = Pattern.compile(
            "\\b[A-Z]{3}[PCHFATBLJG][A-Z][0-9]{4}[A-Z]\\b");
    private static final Pattern PASSPORT_FINDER_PATTERN = Pattern.compile(
            "\\b[A-Z][1-9][0-9]{6}\\b");
    private static final Pattern DL_FINDER_PATTERN = Pattern.compile(
            "\\b([A-Z]{2})[\\s/-]?([0-9]{2})[\\s/-]?((19|20)[0-9]{2})[\\s/-]?([0-9]{7})\\b");
    private static final Pattern EPIC_PATTERN = Pattern.compile("^[A-Z]{3}[0-9]{7}$");
    private static final Pattern EPIC_FINDER_PATTERN = Pattern.compile("\\b[A-Z]{3}[0-9]{7}\\b");
    private static final Pattern MEANINGFUL_TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9]{2,}");

    public static ValidationResult validateDocument(String selectedDocType, String rawOcrText,
                                                    String extractedDocNumber, String decodedQrPayload) {
        return validateDocument(selectedDocType, rawOcrText, extractedDocNumber,
                decodedQrPayload, false, false);
    }

    public static ValidationResult validateDocument(String selectedDocType, String rawOcrText,
                                                    String extractedDocNumber, String decodedQrPayload,
                                                    boolean isQrValidated, boolean isCryptoVerified) {
        if (TextUtils.isEmpty(rawOcrText) || rawOcrText.trim().length() < 12) {
            return new ValidationResult(false, fallbackDocName(selectedDocType), 10,
                    "REJECTED", "Document text unreadable or blank");
        }

        String resolvedType = resolveDocumentType(selectedDocType, rawOcrText, decodedQrPayload);

        switch (resolvedType) {
            case "Aadhaar Card":
                return validateAadhaar(rawOcrText, extractedDocNumber, decodedQrPayload,
                        isQrValidated, isCryptoVerified);
            case "PAN Card":
                return validatePanCard(rawOcrText, extractedDocNumber);
            case "Passport":
                return validatePassport(rawOcrText, extractedDocNumber);
            case "Driving Licence":
                return validateDrivingLicence(rawOcrText, extractedDocNumber, decodedQrPayload);
            case "Voter ID":
                return validateVoterId(rawOcrText, extractedDocNumber);
            case "School Marksheet":
            case "Student ID":
            case "Degree Certificate":
            case "Experience Certificate":
            case "Ration Card":
            case "Birth Certificate":
            case "Custom Document":
                return validateSupplementaryDocument(resolvedType, rawOcrText);
            default:
                if (!TextUtils.isEmpty(selectedDocType)
                        && !"Unknown Document".equalsIgnoreCase(selectedDocType.trim())) {
                    return validateSupplementaryDocument(selectedDocType.trim(), rawOcrText);
                }
                return new ValidationResult(false, "Unknown Document", 15,
                        "REJECTED", "Unrecognized government ID format");
        }
    }

    public static boolean isSarathiEncryptedDlQr(String payload) {
        return !TextUtils.isEmpty(payload) && SARATHI_ENCRYPTED_DL_QR.matcher(payload.trim()).find();
    }

    public static String resolveDocumentType(String selectedDocType, String rawOcrText,
                                             String decodedQrPayload) {
        String upperOcr = rawOcrText != null ? rawOcrText.toUpperCase(Locale.ROOT) : "";
        String upperQr = decodedQrPayload != null ? decodedQrPayload.toUpperCase(Locale.ROOT) : "";
        String upperSelected = selectedDocType != null ? selectedDocType.toUpperCase(Locale.ROOT) : "";

        // Trust Sarathi QR signature only from scanned QR payload, never from printed OCR text.
        if (isSarathiEncryptedDlQr(decodedQrPayload)
                || upperOcr.contains("PARIVAHAN.GOV.IN") || upperOcr.contains("SARATHI")
                || upperQr.contains("PARIVAHAN.GOV.IN") || upperQr.contains("SARATHI")) {
            return "Driving Licence";
        }
        if (upperOcr.contains("INCOME TAX DEPARTMENT") || upperOcr.contains("PERMANENT ACCOUNT NUMBER")) {
            return "PAN Card";
        }
        if (upperOcr.contains("PASSPORT") || upperOcr.contains("REPUBLIC OF INDIA") || upperOcr.contains("P<IND")) {
            return "Passport";
        }
        if (upperOcr.contains("DRIVING LICENCE") || upperOcr.contains("DRIVING LICENSE")
                || upperOcr.contains("MOTOR VEHICLES")) {
            return "Driving Licence";
        }
        if (upperOcr.contains("ELECTION COMMISSION OF INDIA") || upperOcr.contains("ELECTOR PHOTO IDENTITY")) {
            return "Voter ID";
        }
        if (upperOcr.contains("AADHAAR") || upperOcr.contains("UIDAI") || upperOcr.contains("UNIQUE IDENTIFICATION")
                || (rawOcrText != null && (rawOcrText.contains("आधार")
                || rawOcrText.contains("भारत सरकार")
                || rawOcrText.contains("भारतन")))) {
            return "Aadhaar Card";
        }
        if (upperOcr.contains("RATION CARD") || upperOcr.contains("FOOD AND CIVIL SUPPLIES")) {
            return "Ration Card";
        }

        if (upperSelected.contains("PAN")) return "PAN Card";
        if (upperSelected.contains("PASSPORT")) return "Passport";
        if (upperSelected.contains("DRIVING") || upperSelected.contains("DL")) return "Driving Licence";
        if (upperSelected.contains("VOTER") || upperSelected.contains("EPIC")) return "Voter ID";
        if (upperSelected.contains("AADHAAR") || upperSelected.contains("AADHAR")) return "Aadhaar Card";
        if (upperSelected.contains("MARKSHEET") || upperSelected.contains("SCHOOL")) return "School Marksheet";
        if (upperSelected.contains("STUDENT")) return "Student ID";
        if (upperSelected.contains("DEGREE") || upperSelected.contains("DIPLOMA")) return "Degree Certificate";
        if (upperSelected.contains("EXPERIENCE")) return "Experience Certificate";
        if (upperSelected.contains("RATION")) return "Ration Card";
        if (upperSelected.contains("BIRTH")) return "Birth Certificate";
        if (upperSelected.contains("CUSTOM") || upperSelected.contains("OTHER")) return "Custom Document";

        return "Unknown Document";
    }

    // -------------------------------------------------------------------------
    // 1. AADHAAR VALIDATION
    // -------------------------------------------------------------------------
    private static ValidationResult validateAadhaar(String rawOcrText, String extractedDocNumber,
                                                    String decodedQrPayload, boolean isQrValidated,
                                                    boolean isCryptoVerified) {
        String upperOcr = rawOcrText.toUpperCase(Locale.ROOT);

        if (rawOcrText.contains("भारतन")) {
            return new ValidationResult(false, "Aadhaar Card", 15,
                    "REJECTED", "Tampered or AI-generated Hindi header detected");
        }

        // Validated QR path (e.g., decoded e-Aadhaar / mAadhaar Secure QR with masked display ID)
        if (isQrValidated) {
            boolean hasMaskedId = DocumentFormatRules.isMaskedAadhaar(extractedDocNumber);
            boolean hasUnmaskedId = DocumentFormatRules.isUnmaskedAadhaar(extractedDocNumber);
            if (!hasMaskedId && !hasUnmaskedId) {
                return new ValidationResult(false, "Aadhaar Card", 25,
                        "REJECTED", "QR payload decoded without a valid Aadhaar identifier reference");
            }
            if (isCryptoVerified) {
                return new ValidationResult(true, "Aadhaar Card", 96,
                        "ACCEPTED", "Verified: UIDAI QR cryptographic signature and fields matched");
            }
            return new ValidationResult(false, "Aadhaar Card", 78,
                    "NEEDS_MANUAL_REVIEW",
                    "UIDAI QR structure parsed (digital signature not verified offline)");
        }

        String cleanNumber = extractCleanDigits(extractedDocNumber, rawOcrText, 12);
        boolean isMaskedPrinted = DocumentFormatRules.isMaskedAadhaar(extractedDocNumber)
                || AADHAAR_MASKED_FINDER_PATTERN.matcher(rawOcrText).find();

        boolean hasOfficialAuthority = upperOcr.contains("GOVERNMENT OF INDIA")
                || upperOcr.contains("UNIQUE IDENTIFICATION AUTHORITY")
                || upperOcr.contains("UIDAI")
                || rawOcrText.contains("भारत सरकार");

        boolean hasDobOrDate = upperOcr.contains("DOB")
                || upperOcr.contains("YEAR OF BIRTH")
                || upperOcr.contains("YOB")
                || rawOcrText.contains("जन्म")
                || DATE_PATTERN.matcher(rawOcrText).find();

        boolean hasGenderOrEnrolment = GENDER_PATTERN.matcher(rawOcrText).find()
                || upperOcr.contains("ENROLMENT");

        if (cleanNumber == null || cleanNumber.length() != 12) {
            if (isMaskedPrinted && hasOfficialAuthority) {
                return new ValidationResult(false, "Aadhaar Card", 65,
                        "NEEDS_MANUAL_REVIEW",
                        "Masked Aadhaar detected without QR verification; manual review required");
            }
            return new ValidationResult(false, "Aadhaar Card", 20,
                    "REJECTED", "Missing valid 12-digit Aadhaar number");
        }
        if (cleanNumber.charAt(0) == '0' || cleanNumber.charAt(0) == '1') {
            return new ValidationResult(false, "Aadhaar Card", 20,
                    "REJECTED", "Invalid leading digit in Aadhaar number");
        }
        if (!DocumentFormatRules.isUnmaskedAadhaar(cleanNumber)) {
            return new ValidationResult(false, "Aadhaar Card", 25,
                    "REJECTED", "Failed Verhoeff checksum (Fake ID number)");
        }
        if (!hasOfficialAuthority) {
            return new ValidationResult(false, "Aadhaar Card", 35,
                    "REJECTED", "Missing official UIDAI / Government of India authority text");
        }
        if (!hasDobOrDate && !hasGenderOrEnrolment) {
            return new ValidationResult(false, "Aadhaar Card", 45,
                    "REJECTED", "Missing demographic birth date or gender details");
        }

        if (!TextUtils.isEmpty(decodedQrPayload)) {
            String trimmedQr = decodedQrPayload.trim();
            boolean isUidaiXml = trimmedQr.contains("PrintLetterBarcodeData");
            boolean isSecureNumericQr = SECURE_NUMERIC_QR_PATTERN.matcher(trimmedQr).matches();

            if (isUidaiXml) {
                Matcher uidMatcher = XML_UID_ATTR_PATTERN.matcher(trimmedQr);
                if (!uidMatcher.find()) {
                    return new ValidationResult(false, "Aadhaar Card", 35,
                            "REJECTED", "UIDAI XML QR missing uid attribute");
                }
                String qrUid = DocumentFormatRules.normalize(uidMatcher.group(1));
                if (DocumentFormatRules.isMaskedAadhaar(qrUid)) {
                    String qrLast4 = qrUid.substring(qrUid.length() - 4);
                    if (!cleanNumber.endsWith(qrLast4)) {
                        return new ValidationResult(false, "Aadhaar Card", 30,
                                "REJECTED", "QR code masked ID does not match printed ID");
                    }
                    return new ValidationResult(false, "Aadhaar Card", 80,
                            "NEEDS_MANUAL_REVIEW",
                            "Masked UIDAI XML QR last 4 matched (unsigned XML; manual review advised)");
                }
                if (!qrUid.equals(cleanNumber)) {
                    return new ValidationResult(false, "Aadhaar Card", 30,
                            "REJECTED", "QR code ID does not match printed ID");
                }
                return new ValidationResult(false, "Aadhaar Card", 84,
                        "NEEDS_MANUAL_REVIEW",
                        "Verhoeff checksum & UIDAI XML QR matched (legacy XML QR is unsigned)");
            }

            if (isSecureNumericQr) {
                return new ValidationResult(false, "Aadhaar Card", 82,
                        "NEEDS_MANUAL_REVIEW",
                        "Secure numeric QR format detected (RSA signature verification required)");
            }

            return new ValidationResult(false, "Aadhaar Card", 35,
                    "REJECTED", "Invalid or non-UIDAI QR code payload");
        }

        return new ValidationResult(true, "Aadhaar Card", 91,
                "ACCEPTED", "Verified: Valid Verhoeff checksum & official UIDAI layout");
    }

    // -------------------------------------------------------------------------
    // 2. PAN CARD VALIDATION
    // -------------------------------------------------------------------------
    private static ValidationResult validatePanCard(String rawOcrText, String extractedDocNumber) {
        String upperOcr = rawOcrText.toUpperCase(Locale.ROOT);

        boolean hasTaxHeader = upperOcr.contains("INCOME TAX DEPARTMENT");
        boolean hasGovtHeader = upperOcr.contains("GOVT. OF INDIA")
                || upperOcr.contains("GOVERNMENT OF INDIA");
        if (!hasTaxHeader || !hasGovtHeader) {
            return new ValidationResult(false, "PAN Card", 30,
                    "REJECTED", "Missing official Income Tax Department header");
        }

        String panNumber = null;
        if (!TextUtils.isEmpty(extractedDocNumber)) {
            String cleaned = DocumentFormatRules.normalize(extractedDocNumber);
            if (DocumentFormatRules.isValidPan(cleaned)) {
                panNumber = cleaned;
            }
        }
        if (panNumber == null) {
            Matcher m = PAN_FINDER_PATTERN.matcher(upperOcr);
            if (m.find()) {
                panNumber = m.group();
            }
        }

        if (panNumber == null) {
            return new ValidationResult(false, "PAN Card", 25,
                    "REJECTED", "Invalid PAN number structure or holder category code");
        }

        if (!STRICT_DOB_PATTERN.matcher(upperOcr).find()) {
            return new ValidationResult(false, "PAN Card", 50,
                    "REJECTED", "Missing valid DD/MM/YYYY date of birth on PAN card");
        }

        return new ValidationResult(true, "PAN Card", 94,
                "ACCEPTED", "Verified: Valid PAN structure & Income Tax Department layout");
    }

    // -------------------------------------------------------------------------
    // 3. PASSPORT VALIDATION
    // -------------------------------------------------------------------------
    private static ValidationResult validatePassport(String rawOcrText, String extractedDocNumber) {
        String upperOcr = rawOcrText.toUpperCase(Locale.ROOT);

        boolean hasPassportHeader = upperOcr.contains("PASSPORT")
                && (upperOcr.contains("REPUBLIC OF INDIA") || upperOcr.contains("IND"));
        if (!hasPassportHeader) {
            return new ValidationResult(false, "Passport", 30,
                    "REJECTED", "Missing official Republic of India Passport markers");
        }

        String passportNo = null;
        if (!TextUtils.isEmpty(extractedDocNumber)) {
            String cleaned = DocumentFormatRules.normalize(extractedDocNumber);
            if (DocumentFormatRules.isValidPassport(cleaned)) {
                passportNo = cleaned;
            }
        }
        if (passportNo == null) {
            Matcher m = PASSPORT_FINDER_PATTERN.matcher(upperOcr);
            if (m.find()) {
                passportNo = m.group();
            }
        }

        if (passportNo == null) {
            return new ValidationResult(false, "Passport", 25,
                    "REJECTED", "Invalid Indian Passport number format");
        }

        String[] lines = upperOcr.split("\\r?\\n");
        for (String line : lines) {
            String compact = line.replace(" ", "").trim();
            if (compact.length() >= 42 && compact.startsWith(passportNo)) {
                char expectedPassportCheck = computeMrzCheckDigit(compact.substring(0, 9));
                char actualPassportCheck = compact.charAt(9);
                if (expectedPassportCheck != actualPassportCheck) {
                    return new ValidationResult(false, "Passport", 20,
                            "REJECTED", "Failed ICAO MRZ check digit verification");
                }
                return new ValidationResult(true, "Passport", 97,
                        "ACCEPTED", "Verified: Passport number & ICAO MRZ checksum valid");
            }
        }

        return new ValidationResult(true, "Passport", 86,
                "ACCEPTED", "Verified: Valid Indian Passport number & official layout");
    }

    // -------------------------------------------------------------------------
    // 4. DRIVING LICENCE VALIDATION
    // -------------------------------------------------------------------------
    private static ValidationResult validateDrivingLicence(String rawOcrText, String extractedDocNumber,
                                                           String decodedQrPayload) {
        boolean hasVerifiedSarathiQr = isSarathiEncryptedDlQr(decodedQrPayload);
        String upperOcr = rawOcrText.toUpperCase(Locale.ROOT);
        String upperQr = decodedQrPayload != null ? decodedQrPayload.toUpperCase(Locale.ROOT) : "";

        boolean hasDlHeader = upperOcr.contains("DRIVING LICENCE") || upperOcr.contains("DRIVING LICENSE")
                || upperOcr.contains("UNION OF INDIA") || upperOcr.contains("TRANSPORT")
                || upperOcr.contains("MOTOR VEHICLES") || upperOcr.contains("PARIVAHAN")
                || upperOcr.contains("SARATHI") || upperQr.contains("PARIVAHAN")
                || upperQr.contains("SARATHI");

        String stateCode = null;
        boolean validDlFormat = false;
        String searchTarget = !TextUtils.isEmpty(extractedDocNumber)
                ? extractedDocNumber.toUpperCase(Locale.ROOT)
                : upperOcr;

        Matcher m = DL_FINDER_PATTERN.matcher(searchTarget);
        if (!m.find()) {
            m = DL_FINDER_PATTERN.matcher(upperOcr);
        }
        if (m.find()) {
            String candidateState = m.group(1);
            String compactDl = m.group(1) + m.group(2) + m.group(3) + m.group(5);
            if (VALID_RTO_STATES.contains(candidateState) && DocumentFormatRules.isValidDl(compactDl)) {
                stateCode = candidateState;
                validDlFormat = true;
            }
        }

        boolean hasDobOrValidity = upperOcr.contains("DOB") || upperOcr.contains("BIRTH")
                || upperOcr.contains("VALID") || upperOcr.contains("COV")
                || DATE_PATTERN.matcher(upperOcr).find();

        if (hasVerifiedSarathiQr) {
            if (hasDlHeader && validDlFormat && hasDobOrValidity) {
                return new ValidationResult(true, "Driving Licence", 95,
                        "ACCEPTED",
                        "Verified: Official Sarathi QR format, RTO code (" + stateCode + ") & DL structure");
            }
            return new ValidationResult(false, "Driving Licence", 70,
                    "NEEDS_MANUAL_REVIEW",
                    "Sarathi encrypted DL QR detected (encrypted payload cannot be verified offline)");
        }

        if (!hasDlHeader) {
            return new ValidationResult(false, "Driving Licence", 30,
                    "REJECTED", "Missing official Transport / Driving Licence header");
        }
        if (!validDlFormat) {
            return new ValidationResult(false, "Driving Licence", 25,
                    "REJECTED", "Invalid Indian RTO state code or Driving Licence format");
        }
        if (!hasDobOrValidity) {
            return new ValidationResult(false, "Driving Licence", 50,
                    "REJECTED", "Missing DOB, vehicle class (COV), or validity fields");
        }

        return new ValidationResult(true, "Driving Licence", 93,
                "ACCEPTED", "Verified: Official Sarathi/RTO code (" + stateCode + ") & DL structure");
    }

    // -------------------------------------------------------------------------
    // 5. VOTER ID (EPIC) VALIDATION
    // -------------------------------------------------------------------------
    private static ValidationResult validateVoterId(String rawOcrText, String extractedDocNumber) {
        String upperOcr = rawOcrText.toUpperCase(Locale.ROOT);

        boolean hasEciHeader = upperOcr.contains("ELECTION COMMISSION OF INDIA")
                || upperOcr.contains("ELECTOR PHOTO IDENTITY") || upperOcr.contains("EPIC");
        if (!hasEciHeader) {
            return new ValidationResult(false, "Voter ID", 30,
                    "REJECTED", "Missing Election Commission of India header");
        }

        boolean foundValidEpic = false;
        if (!TextUtils.isEmpty(extractedDocNumber)) {
            String cleaned = DocumentFormatRules.normalize(extractedDocNumber);
            foundValidEpic = EPIC_PATTERN.matcher(cleaned).matches();
        }
        if (!foundValidEpic) {
            foundValidEpic = EPIC_FINDER_PATTERN.matcher(upperOcr).find();
        }

        if (!foundValidEpic) {
            return new ValidationResult(false, "Voter ID", 25,
                    "REJECTED", "Invalid 10-character EPIC Voter ID format");
        }

        return new ValidationResult(true, "Voter ID", 91,
                "ACCEPTED", "Verified: Valid EPIC format & Election Commission layout");
    }

    // -------------------------------------------------------------------------
    // 6. SUPPLEMENTARY / NON-CORE DOCUMENT TYPES
    // -------------------------------------------------------------------------
    private static ValidationResult validateSupplementaryDocument(String docType, String rawOcrText) {
        String trimmed = rawOcrText.trim();
        int tokenCount = 0;
        Matcher m = MEANINGFUL_TOKEN_PATTERN.matcher(trimmed);
        while (m.find()) {
            tokenCount++;
            if (tokenCount >= 3) break;
        }
        if (trimmed.length() < 20 || tokenCount < 3) {
            return new ValidationResult(false, docType, 20,
                    "REJECTED", "Insufficient readable text on " + docType);
        }
        return new ValidationResult(false, docType, 60,
                "NEEDS_MANUAL_REVIEW",
                "Manual verification required for " + docType + " (automated template check unavailable)");
    }

    // -------------------------------------------------------------------------
    // HELPER ALGORITHMS
    // -------------------------------------------------------------------------
    private static String extractCleanDigits(String docNumber, String fallbackOcr, int exactLen) {
        if (!TextUtils.isEmpty(docNumber)) {
            String digits = docNumber.replaceAll("\\D", "");
            if (digits.length() == exactLen) return digits;
        }
        Matcher matcher = AADHAAR_FINDER_PATTERN.matcher(fallbackOcr);
        if (matcher.find()) {
            return matcher.group().replaceAll("\\D", "");
        }
        return null;
    }

    public static boolean isValidVerhoeff(String num) {
        return DocumentFormatRules.passesVerhoeffChecksum(num);
    }

    private static char computeMrzCheckDigit(String field) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < field.length(); i++) {
            char ch = field.charAt(i);
            int val;
            if (ch >= '0' && ch <= '9') {
                val = ch - '0';
            } else if (ch >= 'A' && ch <= 'Z') {
                val = ch - 'A' + 10;
            } else {
                val = 0;
            }
            sum += val * weights[i % 3];
        }
        return (char) ('0' + (sum % 10));
    }

    private static String fallbackDocName(String selectedDocType) {
        return !TextUtils.isEmpty(selectedDocType) ? selectedDocType : "Identity Document";
    }
}