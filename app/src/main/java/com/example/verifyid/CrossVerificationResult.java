package com.example.verifyid;

import java.util.ArrayList;
import java.util.List;

public class CrossVerificationResult {
    public enum Mode {
        SINGLE_DOCUMENT("Single Document Analysis"),
        CROSS_DOCUMENT("Cross-Document Verification");

        private final String displayName;

        Mode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private Mode mode = Mode.SINGLE_DOCUMENT;
    private int documentCount = 1;
    private final List<String> analysisFindings = new ArrayList<>();
    private final List<String> crossDocumentDiscrepancies = new ArrayList<>();
    private boolean hasDiscrepancies = false;

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode != null ? mode : Mode.SINGLE_DOCUMENT;
    }

    public int getDocumentCount() {
        return documentCount;
    }

    public void setDocumentCount(int documentCount) {
        this.documentCount = Math.max(0, documentCount);
    }

    public List<String> getAnalysisFindings() {
        return analysisFindings;
    }

    public void addFinding(String finding) {
        if (finding == null) {
            return;
        }
        String trimmed = finding.trim();
        if (!trimmed.isEmpty()) {
            this.analysisFindings.add(trimmed);
        }
    }

    public List<String> getCrossDocumentDiscrepancies() {
        return crossDocumentDiscrepancies;
    }

    public void addDiscrepancy(String discrepancy) {
        if (discrepancy == null) {
            return;
        }
        String trimmed = discrepancy.trim();
        if (!trimmed.isEmpty()) {
            this.crossDocumentDiscrepancies.add(trimmed);
            this.hasDiscrepancies = true;
        }
    }

    public boolean isHasDiscrepancies() {
        return hasDiscrepancies;
    }
}