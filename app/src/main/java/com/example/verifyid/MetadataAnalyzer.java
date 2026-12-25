package com.example.verifyid;

import android.content.Context;
import android.net.Uri;
import androidx.exifinterface.media.ExifInterface;
import java.io.InputStream;

public class MetadataAnalyzer {

    public static void analyze(Context context, Uri imageUri, ForgeryAnalysisResult result) {
        if (imageUri == null) {
            result.addMetadataFinding("EXIF Metadata: Not available (Image URI is null).");
            result.addLimitation("EXIF analysis unavailable due to missing image URI.");
            return;
        }

        try (InputStream inputStream = context.getContentResolver().openInputStream(imageUri)) {
            if (inputStream != null) {
                ExifInterface exif = new ExifInterface(inputStream);
                String make = exif.getAttribute(ExifInterface.TAG_MAKE);
                String model = exif.getAttribute(ExifInterface.TAG_MODEL);
                String software = exif.getAttribute(ExifInterface.TAG_SOFTWARE);
                String dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME);
                String orientation = exif.getAttribute(ExifInterface.TAG_ORIENTATION);

                if (make != null || model != null) {
                    result.addMetadataFinding("Camera Make/Model: " + (make != null ? make : "") + " " + (model != null ? model : ""));
                } else {
                    result.addMetadataFinding("EXIF camera device tags not present (common in screenshots, web downloads, or flatbed scans).");
                }

                if (software != null) {
                    result.addMetadataFinding("Editing Software Tag: " + software);
                    if (software.toLowerCase().contains("photoshop") || software.toLowerCase().contains("gimp") || software.toLowerCase().contains("editor")) {
                        result.setRiskCategory(ForgeryAnalysisResult.RiskCategory.REQUIRES_MANUAL_REVIEW);
                        result.addForensicsFinding("Image metadata contains editing software signature (" + software + ").");
                    }
                } else {
                    result.addMetadataFinding("No suspicious image editing software tags found in EXIF.");
                }

                if (dateTime != null) {
                    result.addMetadataFinding("Capture Timestamp: " + dateTime);
                } else {
                    result.addMetadataFinding("Capture timestamp not present in EXIF metadata.");
                }

                if (orientation != null) {
                    result.addMetadataFinding("EXIF Orientation Tag: " + orientation);
                }

                result.addLimitation("EXIF metadata can be stripped or manipulated; absence of metadata does not confirm forgery.");
            } else {
                result.addMetadataFinding("EXIF Metadata: Unable to open input stream from URI.");
                result.addLimitation("Metadata inspection limited by stream access.");
            }
        } catch (Exception e) {
            result.addMetadataFinding("EXIF Metadata Parsing Note: " + e.getMessage() + " (Common for compressed or stripped images).");
            result.addLimitation("EXIF tags unavailable for this file format or source.");
        }
    }
}
