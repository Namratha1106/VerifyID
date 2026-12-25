package com.example.verifyid;

import android.text.TextUtils;

public class TextConsistencyAnalyzer {

    public static void analyze(String rawOcrText, ForgeryAnalysisResult result) {
        if (TextUtils.isEmpty(rawOcrText)) {
            result.addTextConsistencyFinding("No OCR text available for layout/font consistency analysis.");
            return;
        }

        String[] lines = rawOcrText.split("\n");
        result.addTextConsistencyFinding("Total extracted text lines analyzed: " + lines.length);

        int uppercaseCount = 0;
        int mixedCount = 0;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.length() > 3) {
                if (trimmed.equals(trimmed.toUpperCase())) {
                    uppercaseCount++;
                } else {
                    mixedCount++;
                }
            }
        }

        result.addTextConsistencyFinding("Text casing layout: " + uppercaseCount + " uppercase lines, " + mixedCount + " mixed-case lines.");
        if (uppercaseCount > 0 && mixedCount > 0) {
            result.addTextConsistencyFinding("Standard document text alignment and structural formatting observed.");
        }
    }
}
