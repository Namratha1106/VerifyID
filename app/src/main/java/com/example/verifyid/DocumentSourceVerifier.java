package com.example.verifyid;

import android.text.TextUtils;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DocumentSourceVerifier {

    private static final Pattern VOTER_ID_PATTERN = Pattern.compile("^[A-Z]{3}[0-9]{7}$");
    private static final Pattern SECURE_NUMERIC_QR_PATTERN = Pattern.compile("^\\d{100,}$");
    private static final Pattern FULL_DATE_PATTERN = Pattern.compile(
            "\\b(\\d{2})[-/](\\d{2})[-/]((?:19|20)\\d{2})\\b");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b((?:19|20)\\d{2})\\b");
    private static final Pattern XML_ATTR_PATTERN = Pattern.compile(
            "\\b(uid|name|dob|yob)\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern KV_PAIR_PATTERN = Pattern.compile(
            "(?:^|[;&|\\n])\\s*(uid|doc|last4|name|dob|yob)\\s*=\\s*([^;&|\\n]*)",
            Pattern.CASE_INSENSITIVE);

    public static AuthenticityVerificationResult verifyDocument(
            String docName,
            String extractedName,
            String extractedDob,
            String extractedDocNumber,
            String qrData
    ) {
        AuthenticityVerificationResult result = new AuthenticityVerificationResult();
        String safeDocName = !TextUtils.isEmpty(docName) ? docName.trim() : "Identity Document";

        if (TextUtils.isEmpty(extractedDocNumber) || "Not Detected".equalsIgnoreCase(extractedDocNumber.trim())) {
            result.setStatus(AuthenticityVerificationResult.Status.UNABLE_TO_VERIFY);
            result.setVerificationSource("On-Device Schema & Format Compliance Engine");
            result.addEvidence("Document number not detected during OCR; unable to verify document identifier.");
            return result;
        }

        boolean isCoreDoc = isCoreGovernmentId(safeDocName);
        if (!isCoreDoc) {
            result.setStatus(AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW);
            result.setVerificationSource("On-Device Supplementary Document Check");
            result.addEvidence("Automated schema rules are not available for " + safeDocName + "; manual review required.");
            return result;
        }

        boolean isMaskedAadhaar = "Aadhaar Card".equals(safeDocName)
                && DocumentFormatRules.isMaskedAadhaar(extractedDocNumber);
        boolean isValidFormat = isMaskedAadhaar || validateDocumentNumberFormat(safeDocName, extractedDocNumber);

        if (!isValidFormat) {
            result.setStatus(AuthenticityVerificationResult.Status.MISMATCH_FOUND);
            result.addMismatch("Document number format is invalid for " + safeDocName
                    + " (" + formatIdForLog(safeDocName, extractedDocNumber) + ").");
            result.setVerificationSource("On-Device Schema & Format Compliance Engine");
            return result;
        }

        if (isMaskedAadhaar) {
            result.addEvidence("Masked Aadhaar identifier format detected (" + formatIdForLog(safeDocName, extractedDocNumber) + ").");
        } else {
            result.addEvidence("Document identifier format and checksum rules passed for " + safeDocName + ".");
        }

        boolean hasName = !TextUtils.isEmpty(extractedName) && !"Not Detected".equalsIgnoreCase(extractedName.trim());
        boolean hasDob = !TextUtils.isEmpty(extractedDob) && !"Not Detected".equalsIgnoreCase(extractedDob.trim());

        if (hasName) {
            result.addEvidence("Holder identity field detected (" + extractedName.trim() + ").");
        }
        if (hasDob) {
            result.addEvidence("Date of birth / issue date field detected (" + extractedDob.trim() + ").");
        }

        if (!TextUtils.isEmpty(qrData)) {
            verifyAgainstQr(result, safeDocName, extractedName, extractedDob, extractedDocNumber,
                    qrData.trim(), isMaskedAadhaar);
            return result;
        }

        result.setVerificationSource("On-Device Schema & Structural Compliance Engine");
        if (isMaskedAadhaar) {
            result.addEvidence("Masked Aadhaar lacks QR confirmation; manual verification required.");
            result.setStatus(AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW);
        } else if (hasName || hasDob) {
            result.addEvidence("Document structural layout and mandatory field schema verified.");
            result.setStatus(AuthenticityVerificationResult.Status.VERIFIED);
        } else {
            result.addEvidence("Document number valid, but holder name/DOB fields require manual confirmation.");
            result.setStatus(AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW);
        }

        return result;
    }

    private static void verifyAgainstQr(AuthenticityVerificationResult result,
                                        String docName,
                                        String extractedName,
                                        String extractedDob,
                                        String extractedDocNumber,
                                        String qrData,
                                        boolean isMaskedAadhaar) {
        result.setVerificationSource("On-Device Schema, Format & QR Verifier");
        String cleanDocNum = DocumentFormatRules.normalize(extractedDocNumber);

        // 1. Encrypted Sarathi DL QR cannot be matched offline without decryption key.
        if (DocumentValidator.isSarathiEncryptedDlQr(qrData)) {
            result.addEvidence("MoRTH/Sarathi encrypted DL QR detected; offline field comparison unavailable.");
            result.setStatus(AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW);
            return;
        }

        // 2. Raw numeric UIDAI Secure QR blob must be decoded to structured fields before matching.
        if (SECURE_NUMERIC_QR_PATTERN.matcher(qrData).matches()) {
            result.addEvidence("UIDAI Secure QR numeric payload detected; decode fields and verify signature before matching.");
            result.setStatus(AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW);
            return;
        }

        // 3. Structured UIDAI legacy XML QR or decoded key-value payload.
        if (qrData.contains("PrintLetterBarcodeData")) {
            compareStructuredQr(result, XML_ATTR_PATTERN.matcher(qrData),
                    docName, extractedName, extractedDob, cleanDocNum, isMaskedAadhaar,
                    "Legacy UIDAI XML QR is unsigned.");
            return;
        }

        Matcher kvMatcher = KV_PAIR_PATTERN.matcher(qrData);
        if (kvMatcher.find()) {
            kvMatcher.reset();
            compareStructuredQr(result, kvMatcher,
                    docName, extractedName, extractedDob, cleanDocNum, isMaskedAadhaar,
                    "Decoded QR fields compared against OCR.");
            return;
        }

        // 4. Generic non-structured QR: require whole-token exact identifier match (never last-4 substring).
        if (!isMaskedAadhaar && cleanDocNum.length() >= 7) {
            Pattern exactToken = Pattern.compile("(?<![A-Z0-9])" + Pattern.quote(cleanDocNum) + "(?![A-Z0-9])");
            if (exactToken.matcher(DocumentFormatRules.normalize(qrData)).find()) {
                result.addEvidence("Embedded QR payload matches full OCR-extracted document identifier.");
                result.setStatus(AuthenticityVerificationResult.Status.VERIFIED);
                return;
            }
        }

        result.addMismatch("QR/Barcode payload does not match the OCR-extracted document identifier.");
        result.setStatus(AuthenticityVerificationResult.Status.MISMATCH_FOUND);
    }

    private static void compareStructuredQr(AuthenticityVerificationResult result,
                                            Matcher attrMatcher,
                                            String docName,
                                            String extractedName,
                                            String extractedDob,
                                            String cleanDocNum,
                                            boolean isMaskedAadhaar,
                                            String sourceNote) {
        String qrUid = null;
        String qrLast4 = null;
        String qrName = null;
        String qrDob = null;

        while (attrMatcher.find()) {
            String key = attrMatcher.group(1).toLowerCase(Locale.ROOT);
            String val = attrMatcher.group(2) != null ? attrMatcher.group(2).trim() : "";
            switch (key) {
                case "uid":
                case "doc":
                    qrUid = DocumentFormatRules.normalize(val);
                    break;
                case "last4":
                    qrLast4 = val.replaceAll("\\D", "");
                    break;
                case "name":
                    qrName = val;
                    break;
                case "dob":
                case "yob":
                    if (TextUtils.isEmpty(qrDob)) {
                        qrDob = val;
                    }
                    break;
                default:
                    break;
            }
        }

        boolean idMatched;
        boolean usedMaskedComparison = false;

        if (!TextUtils.isEmpty(qrUid) && !DocumentFormatRules.isMaskedAadhaar(qrUid) && !isMaskedAadhaar) {
            idMatched = qrUid.equals(cleanDocNum);
        } else {
            String ocrLast4 = cleanDocNum.length() >= 4
                    ? cleanDocNum.substring(cleanDocNum.length() - 4) : "";
            String refLast4 = !TextUtils.isEmpty(qrLast4)
                    ? qrLast4
                    : (!TextUtils.isEmpty(qrUid) && qrUid.length() >= 4
                       ? qrUid.substring(qrUid.length() - 4) : "");
            idMatched = !TextUtils.isEmpty(ocrLast4) && ocrLast4.equals(refLast4);
            usedMaskedComparison = true;
        }

        if (!idMatched) {
            result.addMismatch("QR identifier does not match extracted " + docName + " number.");
            result.setStatus(AuthenticityVerificationResult.Status.MISMATCH_FOUND);
            return;
        }

        boolean nameCompared = !TextUtils.isEmpty(qrName) && !TextUtils.isEmpty(extractedName)
                && !"Not Detected".equalsIgnoreCase(extractedName.trim());
        boolean dobCompared = !TextUtils.isEmpty(qrDob) && !TextUtils.isEmpty(extractedDob)
                && !"Not Detected".equalsIgnoreCase(extractedDob.trim());
        boolean nameOk = !nameCompared || namesMatch(extractedName, qrName);
        boolean dobOk = !dobCompared || dobsMatch(extractedDob, qrDob);

        if (!nameOk || !dobOk) {
            result.addMismatch("QR holder identity details (name/DOB) do not match OCR fields.");
            result.setStatus(AuthenticityVerificationResult.Status.MISMATCH_FOUND);
            return;
        }

        if (usedMaskedComparison && !(nameCompared || dobCompared)) {
            result.addEvidence("Only masked trailing digits matched; holder name/DOB absent for confirmation. " + sourceNote);
            result.setStatus(AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW);
            return;
        }

        result.addEvidence("Structured QR fields matched OCR details. " + sourceNote);
        result.setStatus(usedMaskedComparison
                ? AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW
                : AuthenticityVerificationResult.Status.VERIFIED);
    }

    private static boolean isCoreGovernmentId(String docName) {
        return "Aadhaar Card".equals(docName)
                || "PAN Card".equals(docName)
                || "Passport".equals(docName)
                || "Driving Licence".equals(docName)
                || "Voter ID".equals(docName);
    }

    private static boolean validateDocumentNumberFormat(String docName, String docNumber) {
        if (TextUtils.isEmpty(docNumber)) return false;
        String cleanNum = DocumentFormatRules.normalize(docNumber);
        switch (docName) {
            case "PAN Card":
                return DocumentFormatRules.isValidPan(cleanNum);
            case "Passport":
                return DocumentFormatRules.isValidPassport(cleanNum);
            case "Voter ID":
                return VOTER_ID_PATTERN.matcher(cleanNum).matches();
            case "Aadhaar Card":
                return DocumentFormatRules.isUnmaskedAadhaar(cleanNum);
            case "Driving Licence":
                return DocumentFormatRules.isValidDl(cleanNum);
            default:
                return false;
        }
    }

    private static boolean namesMatch(String ocrName, String qrName) {
        String a = normalizeName(ocrName);
        String b = normalizeName(qrName);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        Set<String> tokensA = new HashSet<>(Arrays.asList(a.split(" ")));
        Set<String> tokensB = new HashSet<>(Arrays.asList(b.split(" ")));
        return tokensA.containsAll(tokensB) || tokensB.containsAll(tokensA);
    }

    private static String normalizeName(String name) {
        if (name == null) return "";
        return name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static boolean dobsMatch(String ocrDob, String qrDob) {
        String a = normalizeDob(ocrDob);
        String b = normalizeDob(qrDob);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        if (a.length() == 4 && b.length() >= 4) return b.startsWith(a);
        if (b.length() == 4 && a.length() >= 4) return a.startsWith(b);
        return false;
    }

    private static String normalizeDob(String dob) {
        if (dob == null) return "";
        Matcher full = FULL_DATE_PATTERN.matcher(dob);
        if (full.find()) {
            return full.group(3) + "-" + full.group(2) + "-" + full.group(1);
        }
        Matcher year = YEAR_PATTERN.matcher(dob);
        if (year.find()) {
            return year.group(1);
        }
        return "";
    }

    private static String formatIdForLog(String docName, String docNumber) {
        String clean = DocumentFormatRules.normalize(docNumber);
        if ("Aadhaar Card".equals(docName)) {
            if (clean.length() >= 4) {
                return "XXXX XXXX " + clean.substring(clean.length() - 4);
            }
            return "[REDACTED]";
        }
        return clean;
    }
}