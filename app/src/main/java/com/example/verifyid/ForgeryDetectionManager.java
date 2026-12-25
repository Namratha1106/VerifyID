package com.example.verifyid;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.Log;

public class ForgeryDetectionManager {
    private static final String TAG = "VeriShieldForensics";

    public static ForgeryAnalysisResult analyzeDocument(Context context, Uri imageUri, Bitmap originalBitmap, String docName, String extractedDocNumber, String rawOcrText, String qrData) {
        Log.d(TAG, "ForgeryDetectionManager - Original image URI: " + imageUri);
        Log.d(TAG, "ForgeryDetectionManager - Bitmap null status: " + (originalBitmap == null));

        ForgeryAnalysisResult result = new ForgeryAnalysisResult();

        if (originalBitmap == null) {
            Log.e(TAG, "ForgeryDetectionManager - Document bitmap is null/unavailable. Returning UNABLE_TO_ANALYZE.");
            result.setRiskCategory(ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE);
            result.setImageCorrupted(true);
            result.addForensicsFinding("Unable to Analyze: Document bitmap / image file unavailable.");
            result.addLimitation("Forensic analysis cannot run without a valid image bitmap.");
            return result;
        }

        Log.d(TAG, "ForgeryDetectionManager - Image width: " + originalBitmap.getWidth() + ", height: " + originalBitmap.getHeight());

        // Preserve original uploaded image bytes; perform analysis on a temporary in-memory copy
        Bitmap tempBitmap = originalBitmap.copy(originalBitmap.getConfig() != null ? originalBitmap.getConfig() : Bitmap.Config.ARGB_8888, false);

        // 1. Metadata Analysis
        MetadataAnalyzer.analyze(context, imageUri, result);

        // 2. Image Forensics (Resolution, Blank, Quality, Sharpness, Noise)
        Log.d(TAG, "ForgeryDetectionManager - Executing ImageForensicsAnalyzer execution");
        ImageForensicsAnalyzer.analyze(tempBitmap, result);

        // 3. Text & Layout Consistency
        TextConsistencyAnalyzer.analyze(rawOcrText, result);

        // 4. Document-Specific & QR Consistency Checks
        DocumentConsistencyChecker.check(docName, extractedDocNumber, qrData, result);

        // Cleanup temporary bitmap copy
        if (tempBitmap != originalBitmap && !tempBitmap.isRecycled()) {
            tempBitmap.recycle();
        }

        if (result.getRiskCategory() == ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE && !result.isImageCorrupted() && !result.isBlank()) {
            result.setRiskCategory(ForgeryAnalysisResult.RiskCategory.NO_SUSPICIOUS_INDICATORS);
        }

        Log.d(TAG, "ForgeryDetectionManager - Forensic result returned: RiskCategory = " + result.getRiskCategory());
        return result;
    }
}
