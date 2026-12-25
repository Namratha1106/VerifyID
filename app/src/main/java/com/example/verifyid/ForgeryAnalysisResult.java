package com.example.verifyid;

import java.util.ArrayList;
import java.util.List;

public class ForgeryAnalysisResult {
    public enum RiskCategory {
        NO_SUSPICIOUS_INDICATORS("No Suspicious Indicators Detected"),
        POTENTIALLY_SUSPICIOUS("Potentially Suspicious"),
        REQUIRES_MANUAL_REVIEW("Requires Manual Review"),
        UNABLE_TO_ANALYZE("Unable to Analyze");

        private final String displayName;

        RiskCategory(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private RiskCategory riskCategory = RiskCategory.UNABLE_TO_ANALYZE;
    private final List<String> forensicsFindings = new ArrayList<>();
    private final List<String> metadataFindings = new ArrayList<>();
    private final List<String> textConsistencyFindings = new ArrayList<>();
    private final List<String> findings = new ArrayList<>();
    private final List<String> limitations = new ArrayList<>();

    private boolean isImageCorrupted = false;
    private boolean isLowQuality = false;
    private boolean isBlank = false;
    private int resolutionWidth = 0;
    private int resolutionHeight = 0;
    private double sharpnessScore = 0.0;
    private double noiseScore = 0.0;

    // Extension flags for advanced forensic phases (ELA, JPEG grid, Copy-Move, LiteRT)
    private boolean elaCompleted = false;
    private boolean jpegGridAnalysisCompleted = false;
    private boolean copyMoveDetectionCompleted = false;
    private boolean liteRtModelInferenceCompleted = false;

    public RiskCategory getRiskCategory() {
        return riskCategory;
    }

    public void setRiskCategory(RiskCategory riskCategory) {
        this.riskCategory = riskCategory != null ? riskCategory : RiskCategory.UNABLE_TO_ANALYZE;
    }

    /**
     * Raises riskCategory only if the candidate represents a higher severity level.
     */
    public void escalateRiskCategory(RiskCategory candidate) {
        if (candidate == null) {
            return;
        }
        if (severityRank(candidate) > severityRank(this.riskCategory)) {
            this.riskCategory = candidate;
        }
    }

    private static int severityRank(RiskCategory category) {
        if (category == null) {
            return 1;
        }
        switch (category) {
            case NO_SUSPICIOUS_INDICATORS:
                return 0;
            case UNABLE_TO_ANALYZE:
                return 1;
            case REQUIRES_MANUAL_REVIEW:
                return 2;
            case POTENTIALLY_SUSPICIOUS:
                return 3;
            default:
                return 1;
        }
    }

    public List<String> getForensicsFindings() {
        return forensicsFindings;
    }

    public void addForensicsFinding(String finding) {
        addNonBlank(this.forensicsFindings, finding);
    }

    public List<String> getMetadataFindings() {
        return metadataFindings;
    }

    public void addMetadataFinding(String finding) {
        addNonBlank(this.metadataFindings, finding);
    }

    public List<String> getTextConsistencyFindings() {
        return textConsistencyFindings;
    }

    public void addTextConsistencyFinding(String finding) {
        addNonBlank(this.textConsistencyFindings, finding);
    }

    public List<String> getFindings() {
        return findings;
    }

    public void addFinding(String finding) {
        addNonBlank(this.findings, finding);
    }

    public List<String> getLimitations() {
        return limitations;
    }

    public void addLimitation(String limitation) {
        addNonBlank(this.limitations, limitation);
    }

    public boolean isImageCorrupted() {
        return isImageCorrupted;
    }

    public void setImageCorrupted(boolean imageCorrupted) {
        isImageCorrupted = imageCorrupted;
    }

    public boolean isLowQuality() {
        return isLowQuality;
    }

    public void setLowQuality(boolean lowQuality) {
        isLowQuality = lowQuality;
    }

    public boolean isBlank() {
        return isBlank;
    }

    public void setBlank(boolean blank) {
        isBlank = blank;
    }

    public int getResolutionWidth() {
        return resolutionWidth;
    }

    public void setResolutionWidth(int resolutionWidth) {
        this.resolutionWidth = Math.max(0, resolutionWidth);
    }

    public int getResolutionHeight() {
        return resolutionHeight;
    }

    public void setResolutionHeight(int resolutionHeight) {
        this.resolutionHeight = Math.max(0, resolutionHeight);
    }

    public double getSharpnessScore() {
        return sharpnessScore;
    }

    public void setSharpnessScore(double sharpnessScore) {
        this.sharpnessScore = (Double.isFinite(sharpnessScore) && sharpnessScore >= 0.0) ? sharpnessScore : 0.0;
    }

    public double getNoiseScore() {
        return noiseScore;
    }

    public void setNoiseScore(double noiseScore) {
        this.noiseScore = (Double.isFinite(noiseScore) && noiseScore >= 0.0) ? noiseScore : 0.0;
    }

    public boolean isElaCompleted() {
        return elaCompleted;
    }

    public void setElaCompleted(boolean elaCompleted) {
        this.elaCompleted = elaCompleted;
    }

    public boolean isJpegGridAnalysisCompleted() {
        return jpegGridAnalysisCompleted;
    }

    public void setJpegGridAnalysisCompleted(boolean jpegGridAnalysisCompleted) {
        this.jpegGridAnalysisCompleted = jpegGridAnalysisCompleted;
    }

    public boolean isCopyMoveDetectionCompleted() {
        return copyMoveDetectionCompleted;
    }

    public void setCopyMoveDetectionCompleted(boolean copyMoveDetectionCompleted) {
        this.copyMoveDetectionCompleted = copyMoveDetectionCompleted;
    }

    public boolean isLiteRtModelInferenceCompleted() {
        return liteRtModelInferenceCompleted;
    }

    public void setLiteRtModelInferenceCompleted(boolean liteRtModelInferenceCompleted) {
        this.liteRtModelInferenceCompleted = liteRtModelInferenceCompleted;
    }

    private static void addNonBlank(List<String> target, String value) {
        if (value == null) {
            return;
        }
        String trimmed = value.trim();
        if (!trimmed.isEmpty()) {
            target.add(trimmed);
        }
    }
}