package com.example.verifyid;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.Log;

import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDouble;
import org.opencv.imgproc.Imgproc;

public class ImageForensicsAnalyzer {
    private static final String TAG = "ImageForensicsAnalyzer";
    private static boolean openCvInitialized = false;

    static {
        try {
            openCvInitialized = OpenCVLoader.initLocal();
            Log.d(TAG, "OpenCV initialization status (initLocal): " + openCvInitialized);
        } catch (Exception e) {
            Log.e(TAG, "OpenCV init exception: " + e.getMessage());
            openCvInitialized = false;
        }
    }

    public static boolean isOpenCvInitialized() {
        return openCvInitialized;
    }

    public static boolean testOpenCvGrayscaleConversion(Bitmap bitmap) {
        if (bitmap == null) {
            Log.e(TAG, "OpenCV test failed: Bitmap is null");
            return false;
        }
        if (!openCvInitialized) {
            Log.w(TAG, "OpenCV not initialized, attempting initLocal()...");
            openCvInitialized = OpenCVLoader.initLocal();
        }
        if (!openCvInitialized) {
            Log.e(TAG, "OpenCV initialization failed during test");
            return false;
        }

        try {
            Mat srcMat = new Mat();
            Utils.bitmapToMat(bitmap, srcMat);

            Mat grayMat = new Mat();
            Imgproc.cvtColor(srcMat, grayMat, Imgproc.COLOR_BGR2GRAY);

            boolean success = !grayMat.empty();
            Log.d(TAG, "OpenCV Grayscale Conversion Test Success: " + success + ", Grayscale Mat Channels: " + grayMat.channels());

            srcMat.release();
            grayMat.release();
            return success;
        } catch (Exception e) {
            Log.e(TAG, "OpenCV Grayscale Conversion Test Exception: " + e.getMessage(), e);
            return false;
        }
    }

    public static void analyze(Bitmap bitmap, ForgeryAnalysisResult result) {
        if (bitmap == null) {
            result.setRiskCategory(ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE);
            result.setImageCorrupted(true);
            result.addForensicsFinding("Unable to Analyze: Document bitmap is null or corrupted.");
            result.addLimitation("Image forensics could not run due to missing bitmap decoding.");
            return;
        }

        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        result.setResolutionWidth(width);
        result.setResolutionHeight(height);
        result.addForensicsFinding("Resolution & Dimensions: " + width + " x " + height + " px");

        boolean grayscaleTestPassed = testOpenCvGrayscaleConversion(bitmap);
        result.addForensicsFinding("OpenCV Native Integration Test: " + (grayscaleTestPassed ? "Passed (Grayscale Converted via OpenCV)" : "Fallback (Java Bitmap Mode)"));

        if (width < 300 || height < 300) {
            result.setLowQuality(true);
            result.addForensicsFinding("Low Resolution Warning: Image dimensions are below recommended 300x300 threshold.");
            result.addLimitation("Low resolution limits fine-grained forensic artifact inspection.");
        }

        boolean isBlank = checkIsBlank(bitmap);
        result.setBlank(isBlank);
        if (isBlank) {
            result.setRiskCategory(ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE);
            result.addForensicsFinding("Blank Image Error: Document image appears blank or uniformly colored.");
            result.addLimitation("Cannot perform meaningful forensic analysis on blank images.");
            return;
        }

        if (openCvInitialized) {
            try {
                Mat srcMat = new Mat();
                Utils.bitmapToMat(bitmap, srcMat);

                Mat grayMat = new Mat();
                Imgproc.cvtColor(srcMat, grayMat, Imgproc.COLOR_BGR2GRAY);

                Mat laplacianMat = new Mat();
                Imgproc.Laplacian(grayMat, laplacianMat, CvType.CV_64F);
                MatOfDouble mean = new MatOfDouble();
                MatOfDouble stddev = new MatOfDouble();
                Core.meanStdDev(laplacianMat, mean, stddev);
                double stdDevVal = stddev.get(0, 0)[0];
                double sharpness = stdDevVal * stdDevVal;
                result.setSharpnessScore(sharpness);
                result.addForensicsFinding(String.format("OpenCV Sharpness Score (Laplacian Variance): %.2f", sharpness));

                if (sharpness < 50.0) {
                    result.addForensicsFinding("Image is blurry or lacks sharp edge transitions.");
                } else {
                    result.addForensicsFinding("Edge sharpness is within normal readable range.");
                }

                result.setNoiseScore(stdDevVal * 0.4);
                result.addForensicsFinding(String.format("Image Noise & Artifact Estimation: %.2f", result.getNoiseScore()));

                srcMat.release();
                grayMat.release();
                laplacianMat.release();
                mean.release();
                stddev.release();

            } catch (Exception e) {
                Log.e(TAG, "OpenCV analysis error: " + e.getMessage());
                runJavaBitmapFallback(bitmap, result);
            }
        } else {
            runJavaBitmapFallback(bitmap, result);
        }

        if (result.getRiskCategory() == ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE) {
            result.setRiskCategory(ForgeryAnalysisResult.RiskCategory.NO_SUSPICIOUS_INDICATORS);
        }
        result.addLimitation("Phase 1 forensic checks measure basic dimensions, noise, and sharpness; advanced ELA and copy-move detection belong to later phases.");
    }

    private static boolean checkIsBlank(Bitmap bitmap) {
        int sampleStep = Math.max(1, Math.min(bitmap.getWidth(), bitmap.getHeight()) / 20);
        int firstPixel = bitmap.getPixel(0, 0);
        int totalDiff = 0;
        int count = 0;

        for (int y = 0; y < bitmap.getHeight(); y += sampleStep) {
            for (int x = 0; x < bitmap.getWidth(); x += sampleStep) {
                int p = bitmap.getPixel(x, y);
                totalDiff += Math.abs(Color.red(p) - Color.red(firstPixel)) +
                             Math.abs(Color.green(p) - Color.green(firstPixel)) +
                             Math.abs(Color.blue(p) - Color.blue(firstPixel));
                count++;
            }
        }

        double avgDiff = count > 0 ? (double) totalDiff / count : 0.0;
        return avgDiff < 1.5;
    }

    private static void runJavaBitmapFallback(Bitmap bitmap, ForgeryAnalysisResult result) {
        long totalDiff = 0;
        int sampleCount = 0;
        int step = Math.max(1, Math.min(bitmap.getWidth(), bitmap.getHeight()) / 30);

        for (int y = 0; y < bitmap.getHeight() - step; y += step) {
            for (int x = 0; x < bitmap.getWidth() - step; x += step) {
                int p1 = bitmap.getPixel(x, y);
                int p2 = bitmap.getPixel(x + step, y);
                totalDiff += Math.abs(Color.red(p1) - Color.red(p2));
                sampleCount++;
            }
        }

        double fallbackSharpness = sampleCount > 0 ? (double) totalDiff / sampleCount * 10.0 : 0.0;
        result.setSharpnessScore(fallbackSharpness);
        result.setNoiseScore(fallbackSharpness * 0.25);
        result.addForensicsFinding(String.format("Java Fallback Sharpness & Noise Estimate: %.2f", fallbackSharpness));
    }
}
