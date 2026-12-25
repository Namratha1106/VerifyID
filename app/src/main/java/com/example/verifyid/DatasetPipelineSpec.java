package com.example.verifyid;

import java.util.HashMap;
import java.util.Map;

/**
 * Defines the scalable dataset preparation, annotation schema, and train/val/test splitting
 * pipeline specification for large-scale document forgery detection training.
 */
public class DatasetPipelineSpec {

    public enum DocumentCategory {
        GOVERNMENT_ID,
        PASSPORT,
        DRIVING_LICENCE,
        ACADEMIC_MARKSHEET,
        STUDENT_ID,
        EMPLOYEE_ID,
        CERTIFICATE,
        OTHER
    }

    public enum ManipulationType {
        GENUINE,
        TEXT_REPLACEMENT,
        PHOTO_REPLACEMENT,
        COPY_PASTE_SPLICING,
        IMAGE_COMPOSITING,
        AI_GENERATED_ALTERATION
    }

    public static class DatasetSampleRecord {
        public String sampleId;
        public DocumentCategory category;
        public ManipulationType manipulationType;
        public String languageCode;
        public String resolution;
        public Map<String, Object> boundingBoxAnnotations;
        public boolean isVerifiedGroundTruth;

        public DatasetSampleRecord(String sampleId, DocumentCategory category, ManipulationType manipulationType, String languageCode) {
            this.sampleId = sampleId;
            this.category = category;
            this.manipulationType = manipulationType;
            this.languageCode = languageCode;
            this.boundingBoxAnnotations = new HashMap<>();
            this.isVerifiedGroundTruth = false;
        }
    }

    // Split ratios for preventing data leakage
    public static final double TRAIN_SPLIT_RATIO = 0.70;
    public static final double VAL_SPLIT_RATIO = 0.15;
    public static final double TEST_SPLIT_RATIO = 0.15;

    public static boolean validateSplit(int totalSamples, int trainCount, int valCount, int testCount) {
        return (trainCount + valCount + testCount) == totalSamples &&
               Math.abs((double) trainCount / totalSamples - TRAIN_SPLIT_RATIO) < 0.05;
    }
}
