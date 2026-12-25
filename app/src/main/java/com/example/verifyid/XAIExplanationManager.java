package com.example.verifyid;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class XAIExplanationManager {

    public static class FeatureContribution {
        public String featureName;
        public String impact;
        public int weightPoints;
        public String explanation;

        public FeatureContribution(String featureName, String impact, int weightPoints, String explanation) {
            this.featureName = featureName;
            this.impact = impact;
            this.weightPoints = weightPoints;
            this.explanation = explanation;
        }
    }

    public static class XAIReport {
        public String modelVersion = "VeriShield-XAI-v1.3";
        public String timestamp = DateFormat
                .getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
                .format(new Date());
        public String scoringConfig = "Additive Risk Fusion (Base: " + RiskScoringManager.BASE_SCORE
                + " | OCR: -10/0, Forensics: -10/+25/+55, Source: -15/+55, Biometrics: -10/+20/+55, Consistency: -5/+35"
                + " | Coverage floor applies when core checks are unavailable)";
        public int baseRiskScore = RiskScoringManager.BASE_SCORE;
        public int computedRiskScore = RiskScoringManager.INSUFFICIENT_EVIDENCE_FLOOR;
        public final List<FeatureContribution> contributions = new ArrayList<>();
        public final List<String> recommendations = new ArrayList<>();
    }

    public static XAIReport generateExplanation(
            ForgeryAnalysisResult forgeryResult,
            AuthenticityVerificationResult authResult,
            FaceMatchingManager.FaceVerificationResult faceResult,
            CrossVerificationResult crossResult,
            boolean hasOcrData,
            int finalRiskScore
    ) {
        RiskScoringManager.RiskScoreResult scoreResult = RiskScoringManager.computeRiskScore(
                forgeryResult, authResult, faceResult, hasOcrData, crossResult
        );

        XAIReport report = new XAIReport();
        report.baseRiskScore = scoreResult.getBaseScore();
        report.computedRiskScore = scoreResult.getComputedScore();

        for (RiskScoringManager.FactorContribution factor : scoreResult.getFactorContributions()) {
            report.contributions.add(new FeatureContribution(
                    factor.featureName,
                    factor.impact,
                    factor.weightPoints,
                    factor.explanation
            ));
        }

        int clampedPassedScore = Math.min(100, Math.max(0, finalRiskScore));
        int effectiveScore = scoreResult.getRiskScore();
        if (clampedPassedScore != effectiveScore) {
            report.recommendations.add(
                    "Note: Provided score (" + clampedPassedScore + ") differs from 5-module fused score ("
                            + effectiveScore + "). Review cross-document and coverage factors before final approval."
            );
            effectiveScore = Math.max(clampedPassedScore, effectiveScore);
        }

        RiskScoringManager.RiskClassification classification = scoreResult.getClassification();
        if (effectiveScore >= RiskScoringManager.HIGH_RISK_THRESHOLD
                || classification == RiskScoringManager.RiskClassification.HIGH_RISK) {
            report.recommendations.add("Escalate document to Compliance Officer for manual visual inspection.");
            report.recommendations.add("Request physical verification or supplementary proof of identity.");
        } else if (classification == RiskScoringManager.RiskClassification.INSUFFICIENT_EVIDENCE) {
            report.recommendations.add("Re-capture a clearer image and complete missing forensic, source, or biometric checks.");
            report.recommendations.add("Hold automated approval until sufficient verification evidence is collected.");
        } else if (effectiveScore >= RiskScoringManager.MEDIUM_RISK_THRESHOLD
                || classification == RiskScoringManager.RiskClassification.MEDIUM_RISK) {
            report.recommendations.add("Proceed with manual review. Verify secondary identity proof before high-value actions.");
        } else {
            report.recommendations.add("Document profile exhibits low risk. Standard automated processing authorized.");
        }

        if (authResult == null || authResult.getStatus() == AuthenticityVerificationResult.Status.UNABLE_TO_VERIFY) {
            report.recommendations.add("Issuing authority lookup was unavailable; verify via official portal or signed QR if required.");
        }

        return report;
    }
}