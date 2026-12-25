package com.example.verifyid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RiskScoringManager {

    public static final int BASE_SCORE = 50;

    public static final int OCR_PASS_POINTS = -10;
    public static final int FORENSICS_PASS_POINTS = -10;
    public static final int FORENSICS_REVIEW_POINTS = 25;
    public static final int FORENSICS_SUSPICIOUS_POINTS = 55;
    public static final int SOURCE_VERIFIED_POINTS = -15;
    public static final int SOURCE_MISMATCH_POINTS = 55;
    public static final int FACE_MATCH_POINTS = -10;
    public static final int FACE_REVIEW_POINTS = 20;
    public static final int FACE_NO_MATCH_POINTS = 55;
    public static final int CROSS_DOC_PASS_POINTS = -5;
    public static final int CROSS_DOC_DISCREPANCY_POINTS = 35;

    public static final int MEDIUM_RISK_THRESHOLD = 30;
    public static final int HIGH_RISK_THRESHOLD = 60;
    public static final int INSUFFICIENT_EVIDENCE_FLOOR = 50;

    public enum RiskClassification {
        LOW_RISK("Low Risk"),
        MEDIUM_RISK("Medium Risk"),
        HIGH_RISK("High Risk"),
        INSUFFICIENT_EVIDENCE("Insufficient Evidence");

        private final String displayName;

        RiskClassification(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public static class FactorContribution {
        public final String featureName;
        public final String impact;
        public final int weightPoints;
        public final String explanation;

        public FactorContribution(String featureName, String impact, int weightPoints, String explanation) {
            this.featureName = featureName;
            this.impact = impact;
            this.weightPoints = weightPoints;
            this.explanation = explanation;
        }
    }

    public static class RiskScoreResult {
        private int riskScore = INSUFFICIENT_EVIDENCE_FLOOR;
        private int baseScore = BASE_SCORE;
        private int computedScore = INSUFFICIENT_EVIDENCE_FLOOR;
        private RiskClassification classification = RiskClassification.INSUFFICIENT_EVIDENCE;
        private String explanation = "";
        private List<FactorContribution> factorContributions = Collections.emptyList();

        public int getRiskScore() {
            return riskScore;
        }

        public void setRiskScore(int riskScore) {
            this.riskScore = clamp(riskScore);
        }

        public int getBaseScore() {
            return baseScore;
        }

        public int getComputedScore() {
            return computedScore;
        }

        public RiskClassification getClassification() {
            return classification;
        }

        public void setClassification(RiskClassification classification) {
            this.classification = classification != null ? classification : RiskClassification.INSUFFICIENT_EVIDENCE;
        }

        public String getExplanation() {
            return explanation;
        }

        public void setExplanation(String explanation) {
            this.explanation = explanation != null ? explanation : "";
        }

        public List<FactorContribution> getFactorContributions() {
            return factorContributions;
        }

        void setInternalEvaluation(int baseScore, int computedScore, List<FactorContribution> factors) {
            this.baseScore = baseScore;
            this.computedScore = clamp(computedScore);
            this.factorContributions = Collections.unmodifiableList(new ArrayList<>(factors));
        }
    }

    /**
     * Backward-compatible 4-argument overload (single-document / no cross-document input).
     */
    public static RiskScoreResult computeRiskScore(
            ForgeryAnalysisResult forgeryResult,
            AuthenticityVerificationResult authResult,
            FaceMatchingManager.FaceVerificationResult faceResult,
            boolean hasOcrData
    ) {
        return computeRiskScore(forgeryResult, authResult, faceResult, hasOcrData, null);
    }

    /**
     * Full 5-module additive risk evaluation shared with XAIExplanationManager.
     */
    public static RiskScoreResult computeRiskScore(
            ForgeryAnalysisResult forgeryResult,
            AuthenticityVerificationResult authResult,
            FaceMatchingManager.FaceVerificationResult faceResult,
            boolean hasOcrData,
            CrossVerificationResult crossResult
    ) {
        RiskScoreResult result = new RiskScoreResult();
        List<FactorContribution> factors = new ArrayList<>();

        int score = BASE_SCORE;
        int unavailableCoreModules = 0;
        boolean hasHardFailure = false;
        boolean hasWarning = false;

        // 1. OCR & Field Extraction
        if (hasOcrData) {
            score += OCR_PASS_POINTS;
            factors.add(new FactorContribution(
                    "OCR & Field Extraction",
                    "Passed",
                    OCR_PASS_POINTS,
                    "OCR successfully recognized document text and extracted available fields."
            ));
        } else {
            factors.add(new FactorContribution(
                    "OCR & Field Extraction",
                    "Unavailable / Failed",
                    0,
                    "OCR text could not be extracted or document data was missing."
            ));
        }

        // 2. Image Forensics & Artifact Analysis
        if (forgeryResult != null) {
            ForgeryAnalysisResult.RiskCategory category = forgeryResult.getRiskCategory();
            if (category == ForgeryAnalysisResult.RiskCategory.NO_SUSPICIOUS_INDICATORS) {
                score += FORENSICS_PASS_POINTS;
                factors.add(new FactorContribution(
                        "Image Forensics & Artifact Analysis",
                        "Passed",
                        FORENSICS_PASS_POINTS,
                        "Forensic analysis completed with no active manipulation indicators detected."
                ));
            } else if (category == ForgeryAnalysisResult.RiskCategory.REQUIRES_MANUAL_REVIEW) {
                score += FORENSICS_REVIEW_POINTS;
                hasWarning = true;
                factors.add(new FactorContribution(
                        "Image Forensics & Artifact Analysis",
                        "Needs Review",
                        FORENSICS_REVIEW_POINTS,
                        "Forensic inspection surfaced anomalies requiring manual visual review."
                ));
            } else if (category == ForgeryAnalysisResult.RiskCategory.POTENTIALLY_SUSPICIOUS) {
                score += FORENSICS_SUSPICIOUS_POINTS;
                hasHardFailure = true;
                factors.add(new FactorContribution(
                        "Image Forensics & Artifact Analysis",
                        "Suspicious",
                        FORENSICS_SUSPICIOUS_POINTS,
                        "Forensic inspection flagged potential manipulation indicators or editing artifacts."
                ));
            } else {
                unavailableCoreModules++;
                factors.add(new FactorContribution(
                        "Image Forensics & Artifact Analysis",
                        "Unavailable",
                        0,
                        "Image forensics could not be completed for this document image."
                ));
            }
        } else {
            unavailableCoreModules++;
            factors.add(new FactorContribution(
                    "Image Forensics & Artifact Analysis",
                    "Unavailable",
                    0,
                    "Image forensics result was not available."
            ));
        }

        // 3. Source & Authenticity Verification
        if (authResult != null) {
            AuthenticityVerificationResult.Status authStatus = authResult.getStatus();
            if (authStatus == AuthenticityVerificationResult.Status.VERIFIED) {
                score += SOURCE_VERIFIED_POINTS;
                factors.add(new FactorContribution(
                        "Source & Authenticity Verification",
                        "Passed",
                        SOURCE_VERIFIED_POINTS,
                        "Document structure verified against authorized issuing source checks."
                ));
            } else if (authStatus == AuthenticityVerificationResult.Status.MISMATCH_FOUND) {
                score += SOURCE_MISMATCH_POINTS;
                hasHardFailure = true;
                factors.add(new FactorContribution(
                        "Source & Authenticity Verification",
                        "Failed / Mismatch",
                        SOURCE_MISMATCH_POINTS,
                        "Document number format or source authenticity mismatch found."
                ));
            } else {
                unavailableCoreModules++;
                factors.add(new FactorContribution(
                        "Source & Authenticity Verification",
                        "Unavailable",
                        0,
                        "Authoritative source verification was unavailable; manual review advised."
                ));
            }
        } else {
            unavailableCoreModules++;
            factors.add(new FactorContribution(
                    "Source & Authenticity Verification",
                    "Unavailable",
                    0,
                    "Source verification result was not available."
            ));
        }

        // 4. Biometric Face Matching & Liveness
        if (faceResult != null) {
            FaceMatchingManager.FaceMatchStatus faceStatus = faceResult.getStatus();
            if (faceStatus == FaceMatchingManager.FaceMatchStatus.MATCH) {
                score += FACE_MATCH_POINTS;
                factors.add(new FactorContribution(
                        "Biometric Face Matching & Liveness",
                        "Passed",
                        FACE_MATCH_POINTS,
                        "Facial features matched document photo (" + faceResult.getSimilarityScore() + "%); liveness passed."
                ));
            } else if (faceStatus == FaceMatchingManager.FaceMatchStatus.NO_MATCH) {
                score += FACE_NO_MATCH_POINTS;
                hasHardFailure = true;
                factors.add(new FactorContribution(
                        "Biometric Face Matching & Liveness",
                        "Failed / Mismatch",
                        FACE_NO_MATCH_POINTS,
                        "Biometric face mismatch detected between live capture and document."
                ));
            } else if (faceStatus == FaceMatchingManager.FaceMatchStatus.NEEDS_MANUAL_REVIEW) {
                score += FACE_REVIEW_POINTS;
                hasWarning = true;
                factors.add(new FactorContribution(
                        "Biometric Face Matching & Liveness",
                        "Needs Review",
                        FACE_REVIEW_POINTS,
                        "Face comparison or liveness was inconclusive. Manual review required."
                ));
            } else {
                unavailableCoreModules++;
                factors.add(new FactorContribution(
                        "Biometric Face Matching & Liveness",
                        "Unavailable",
                        0,
                        "Biometric face verification status was unavailable."
                ));
            }
        } else {
            unavailableCoreModules++;
            factors.add(new FactorContribution(
                    "Biometric Face Matching & Liveness",
                    "Unavailable",
                    0,
                    "Biometric face verification was not completed."
            ));
        }

        // 5. Cross-Document Consistency
        if (crossResult != null && crossResult.getMode() == CrossVerificationResult.Mode.CROSS_DOCUMENT) {
            if (crossResult.isHasDiscrepancies()) {
                score += CROSS_DOC_DISCREPANCY_POINTS;
                hasWarning = true;
                factors.add(new FactorContribution(
                        "Cross-Document Consistency",
                        "Failed / Mismatch",
                        CROSS_DOC_DISCREPANCY_POINTS,
                        "Discrepancies detected across " + crossResult.getDocumentCount() + " session documents."
                ));
            } else {
                score += CROSS_DOC_PASS_POINTS;
                factors.add(new FactorContribution(
                        "Cross-Document Consistency",
                        "Passed",
                        CROSS_DOC_PASS_POINTS,
                        "Comparable fields checked across " + crossResult.getDocumentCount() + " session documents with no mismatches."
                ));
            }
        } else {
            factors.add(new FactorContribution(
                    "Cross-Document Consistency",
                    "Not Applicable",
                    0,
                    "Single document or no comparable session peers; cross-document comparison not applicable."
            ));
        }

        boolean isInsufficient = !hasHardFailure && (!hasOcrData || unavailableCoreModules >= 2);
        int finalScore = clamp(score);

        // Fail-closed coverage guards: never emit LOW_RISK when evidence is incomplete.
        if (isInsufficient && finalScore < INSUFFICIENT_EVIDENCE_FLOOR) {
            int adjustment = INSUFFICIENT_EVIDENCE_FLOOR - finalScore;
            factors.add(new FactorContribution(
                    "Verification Coverage Guard",
                    "Insufficient Evidence",
                    adjustment,
                    "Core checks were missing or unavailable; score floored at neutral " + INSUFFICIENT_EVIDENCE_FLOOR + "."
            ));
            finalScore = INSUFFICIENT_EVIDENCE_FLOOR;
        } else if (!isInsufficient && !hasHardFailure && unavailableCoreModules == 1 && finalScore < MEDIUM_RISK_THRESHOLD) {
            int adjustment = MEDIUM_RISK_THRESHOLD - finalScore;
            factors.add(new FactorContribution(
                    "Verification Coverage Guard",
                    "Incomplete Coverage",
                    adjustment,
                    "One core verification module was unavailable; minimum review threshold (" + MEDIUM_RISK_THRESHOLD + ") applied."
            ));
            finalScore = MEDIUM_RISK_THRESHOLD;
        }

        result.setRiskScore(finalScore);
        result.setInternalEvaluation(BASE_SCORE, finalScore, factors);

        if (finalScore >= HIGH_RISK_THRESHOLD) {
            result.setClassification(RiskClassification.HIGH_RISK);
            result.setExplanation("High risk factors detected across forensic, source verification, biometric, or cross-document checks.");
        } else if (isInsufficient) {
            result.setClassification(RiskClassification.INSUFFICIENT_EVIDENCE);
            result.setExplanation("Insufficient verification evidence available from OCR and core checks to determine a low-risk score.");
        } else if (finalScore >= MEDIUM_RISK_THRESHOLD || hasWarning) {
            result.setClassification(RiskClassification.MEDIUM_RISK);
            result.setExplanation("Medium risk indicators or incomplete module coverage identified; manual review required.");
        } else {
            result.setClassification(RiskClassification.LOW_RISK);
            result.setExplanation("Low risk profile. All core structural, forensic, and biometric checks passed.");
        }

        return result;
    }

    private static int clamp(int value) {
        return Math.min(100, Math.max(0, value));
    }
}