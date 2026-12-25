package com.example.verifyid;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.util.Log;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;

import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class FaceMatchingManager {
    private static final String TAG = "FaceMatchingManager";

    // Put your float32 face-embedding model in app/src/main/assets/ with this exact name
    // (or change this constant to match your .tflite filename).
    private static final String MODEL_ASSET_NAME = "mobilefacenet.tflite";

    // Starting cosine-similarity cutoffs for ID-card-to-selfie matching.
    // ALWAYS calibrate these from your Logcat scores (same photo, owner vs ID, stranger vs ID).
    private static final float MATCH_THRESHOLD_COSINE = 0.55f;
    private static final float NO_MATCH_THRESHOLD_COSINE = 0.35f;

    // Input normalization (standard MobileFaceNet / FaceNet float32: (px - 127.5) / 128.0).
    // Confirm this and RGB channel order against your exact model's documentation.
    private static final float INPUT_MEAN = 127.5f;
    private static final float INPUT_STD = 128.0f;

    // Face quality & safety gates (preserved from your original file)
    private static final int MIN_FACE_PX = 36;
    private static final float MAX_HEAD_YAW_DEG = 35f;
    private static final float MAX_HEAD_PITCH_DEG = 30f;
    private static final float MAX_HEAD_ROLL_DEG = 35f;
    private static final float MAX_ALIGN_ROTATION_DEG = 45f;
    private static final double COMPETING_LIVE_FACE_RATIO = 0.40;
    private static final long DETECTION_TIMEOUT_SECONDS = 10L;

    // Thread-safe cached TFLite interpreter state
    private static final Object EMBEDDER_LOCK = new Object();
    private static Interpreter interpreter = null;
    private static int inputWidth = 0;
    private static int inputHeight = 0;
    private static int embeddingSize = 0;
    private static String lastModelError = "";

    public enum FaceMatchStatus {
        MATCH("Match"),
        NO_MATCH("No Match"),
        NEEDS_MANUAL_REVIEW("Needs Manual Review");

        private final String displayName;

        FaceMatchStatus(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public static class FaceVerificationResult {
        private FaceMatchStatus status = FaceMatchStatus.NEEDS_MANUAL_REVIEW;
        private int similarityScore = 0;
        private boolean livenessPassed = false;
        private String details = "";

        public FaceMatchStatus getStatus() {
            return status;
        }

        public void setStatus(FaceMatchStatus status) {
            this.status = status != null ? status : FaceMatchStatus.NEEDS_MANUAL_REVIEW;
        }

        public int getSimilarityScore() {
            return similarityScore;
        }

        public void setSimilarityScore(int similarityScore) {
            this.similarityScore = Math.min(100, Math.max(0, similarityScore));
        }

        public boolean isLivenessPassed() {
            return livenessPassed;
        }

        public void setLivenessPassed(boolean livenessPassed) {
            this.livenessPassed = livenessPassed;
        }

        public String getDetails() {
            return details;
        }

        public void setDetails(String details) {
            this.details = details != null ? details : "";
        }
    }

    private static boolean ensureModelReady(Context context) {
        synchronized (EMBEDDER_LOCK) {
            if (interpreter != null) {
                return true;
            }
            if (context == null) {
                lastModelError = "Application context is null.";
                return false;
            }
            try {
                Context appContext = context.getApplicationContext();
                MappedByteBuffer modelBuffer = loadModelFile(appContext, MODEL_ASSET_NAME);
                Interpreter.Options options = new Interpreter.Options();
                options.setNumThreads(4);
                Interpreter created = new Interpreter(modelBuffer, options);

                int[] inShape = created.getInputTensor(0).shape();   // expected [1, H, W, 3]
                int[] outShape = created.getOutputTensor(0).shape(); // expected [1, D]
                DataType inType = created.getInputTensor(0).dataType();

                if (inType != DataType.FLOAT32) {
                    created.close();
                    lastModelError = "Expected FLOAT32 model input, found " + inType + ".";
                    Log.e(TAG, lastModelError);
                    return false;
                }
                if (inShape.length != 4 || inShape[3] != 3) {
                    created.close();
                    lastModelError = "Unexpected model input shape; expected [1, H, W, 3].";
                    Log.e(TAG, lastModelError);
                    return false;
                }

                interpreter = created;
                inputHeight = inShape[1];
                inputWidth = inShape[2];
                embeddingSize = outShape[outShape.length - 1];
                lastModelError = "";
                Log.d(TAG, String.format(Locale.US,
                        "Loaded %s input=%dx%dx3 embedding=%d",
                        MODEL_ASSET_NAME, inputWidth, inputHeight, embeddingSize));
                return true;
            } catch (Throwable t) {
                lastModelError = "Failed to load app/src/main/assets/" + MODEL_ASSET_NAME + ": " + t.getMessage();
                Log.e(TAG, lastModelError);
                return false;
            }
        }
    }

    private static MappedByteBuffer loadModelFile(Context context, String assetName) throws IOException {
        try (AssetFileDescriptor afd = context.getAssets().openFd(assetName);
             FileInputStream fis = new FileInputStream(afd.getFileDescriptor());
             FileChannel channel = fis.getChannel()) {
            return channel.map(FileChannel.MapMode.READ_ONLY, afd.getStartOffset(), afd.getDeclaredLength());
        }
    }

    public static void closeModel() {
        synchronized (EMBEDDER_LOCK) {
            if (interpreter != null) {
                try {
                    interpreter.close();
                } catch (Exception ignored) {
                }
                interpreter = null;
            }
        }
    }

    public static FaceVerificationResult verifyFace(Context context, Bitmap docBitmap,
                                                    Bitmap liveBitmap, boolean livenessCompleted) {
        FaceVerificationResult result = new FaceVerificationResult();
        result.setLivenessPassed(livenessCompleted);

        if (docBitmap == null || liveBitmap == null || docBitmap.isRecycled() || liveBitmap.isRecycled()) {
            result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
            result.setSimilarityScore(0);
            result.setDetails("Document face or live capture image unavailable for comparison.");
            return result;
        }

        if (!ensureModelReady(context)) {
            result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
            result.setSimilarityScore(0);
            result.setDetails("Face recognition model unavailable (" + lastModelError + ").");
            return result;
        }

        final Bitmap docWork = ensureSoftwareArgb8888(docBitmap);
        final Bitmap liveWork = ensureSoftwareArgb8888(liveBitmap);
        final boolean recycleDocWork = (docWork != null && docWork != docBitmap);
        final boolean recycleLiveWork = (liveWork != null && liveWork != liveBitmap);

        if (docWork == null || liveWork == null) {
            if (recycleDocWork && docWork != null && !docWork.isRecycled()) docWork.recycle();
            if (recycleLiveWork && liveWork != null && !liveWork.isRecycled()) liveWork.recycle();
            result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
            result.setSimilarityScore(0);
            result.setDetails("Unable to decode readable face bitmaps for comparison.");
            return result;
        }

        FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.05f)
                .build();

        final FaceDetector detector = FaceDetection.getClient(options);
        final ExecutorService callbackExecutor = Executors.newFixedThreadPool(2);
        final AtomicReference<List<Face>> docFacesRef = new AtomicReference<>();
        final AtomicReference<List<Face>> liveFacesRef = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(2);
        final AtomicInteger pending = new AtomicInteger(2);

        final Runnable onTaskComplete = () -> {
            latch.countDown();
            if (pending.decrementAndGet() == 0) {
                try {
                    detector.close();
                } catch (Exception ignored) {
                }
                callbackExecutor.shutdown();
            }
        };

        boolean detectionCompleted = false;
        try {
            try {
                detector.process(InputImage.fromBitmap(docWork, 0))
                        .addOnSuccessListener(callbackExecutor, faces -> {
                            docFacesRef.set(faces);
                            onTaskComplete.run();
                        })
                        .addOnFailureListener(callbackExecutor, e -> {
                            Log.w(TAG, "Doc face detection failed: " + e.getMessage());
                            onTaskComplete.run();
                        });
            } catch (Exception e) {
                Log.w(TAG, "Unable to enqueue doc face detection: " + e.getMessage());
                onTaskComplete.run();
            }

            try {
                detector.process(InputImage.fromBitmap(liveWork, 0))
                        .addOnSuccessListener(callbackExecutor, faces -> {
                            liveFacesRef.set(faces);
                            onTaskComplete.run();
                        })
                        .addOnFailureListener(callbackExecutor, e -> {
                            Log.w(TAG, "Live face detection failed: " + e.getMessage());
                            onTaskComplete.run();
                        });
            } catch (Exception e) {
                Log.w(TAG, "Unable to enqueue live face detection: " + e.getMessage());
                onTaskComplete.run();
            }

            detectionCompleted = latch.await(DETECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }

        Bitmap docCrop = null;
        Bitmap liveCrop = null;
        try {
            if (!detectionCompleted) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Face detection timed out before both images completed. Manual review required.");
                return result;
            }

            List<Face> docList = docFacesRef.get();
            List<Face> liveList = liveFacesRef.get();

            if (docList == null || docList.isEmpty()) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("No face detected on the document photo. Retake in good light without glare.");
                return result;
            }
            if (liveList == null || liveList.isEmpty()) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("No face detected in live capture. Center your face and retry.");
                return result;
            }

            Face docFace = getLargestFace(docList);
            Face liveFace = getLargestFace(liveList);

            if (hasCompetingLiveFace(liveList, liveFace)) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Multiple prominent faces detected in live capture. Capture only your own face and retry.");
                return result;
            }

            if (isFaceTooSmall(docFace) || isFaceTooSmall(liveFace)) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Detected face resolution is too low for reliable comparison. Upload a clearer photo.");
                return result;
            }

            if (isExtremePose(docFace) || isExtremePose(liveFace)) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Head angle is too tilted or turned for reliable comparison. Face the camera directly.");
                return result;
            }

            final int targetW;
            final int targetH;
            synchronized (EMBEDDER_LOCK) {
                targetW = inputWidth;
                targetH = inputHeight;
            }

            docCrop = alignAndCropFace(docWork, docFace, targetW, targetH);
            if (docCrop == null) {
                docCrop = cropFaceWithMargin(docWork, docFace.getBoundingBox());
            }
            liveCrop = alignAndCropFace(liveWork, liveFace, targetW, targetH);
            if (liveCrop == null) {
                liveCrop = cropFaceWithMargin(liveWork, liveFace.getBoundingBox());
            }

            if (docCrop == null || liveCrop == null) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Unable to crop aligned face regions for comparison.");
                return result;
            }

            float[] docEmbedding = computeEmbedding(docCrop);
            float[] liveEmbedding = computeEmbedding(liveCrop);

            if (docEmbedding == null || liveEmbedding == null) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Unable to extract valid facial embeddings from one or both images.");
                return result;
            }

            float cosine = cosineSimilarity(docEmbedding, liveEmbedding);
            if (!Float.isFinite(cosine)) {
                result.setStatus(FaceMatchStatus.NEEDS_MANUAL_REVIEW);
                result.setSimilarityScore(0);
                result.setDetails("Invalid similarity value returned by face model.");
                return result;
            }

            int scorePct = Math.min(100, Math.max(0, Math.round(Math.max(0f, cosine) * 100f)));
            result.setSimilarityScore(scorePct);

            FaceMatchStatus decision;
            if (cosine >= MATCH_THRESHOLD_COSINE && livenessCompleted) {
                decision = FaceMatchStatus.MATCH;
                result.setDetails(String.format(Locale.US,
                        "Facial embedding matched with liveness verified (Score: %d%%, cosine: %.3f).",
                        scorePct, cosine));
            } else if (cosine < NO_MATCH_THRESHOLD_COSINE) {
                decision = FaceMatchStatus.NO_MATCH;
                result.setDetails(String.format(Locale.US,
                        "Facial embedding showed low similarity to document photograph (Score: %d%%, cosine: %.3f).",
                        scorePct, cosine));
            } else if (!livenessCompleted) {
                decision = FaceMatchStatus.NEEDS_MANUAL_REVIEW;
                result.setDetails(String.format(Locale.US,
                        "Facial similarity was %d%% (cosine: %.3f), but liveness was not completed. Manual review required.",
                        scorePct, cosine));
            } else {
                decision = FaceMatchStatus.NEEDS_MANUAL_REVIEW;
                result.setDetails(String.format(Locale.US,
                        "Facial similarity was borderline (Score: %d%%, cosine: %.3f). Manual review required.",
                        scorePct, cosine));
            }
            result.setStatus(decision);

            Log.d(TAG, String.format(Locale.US,
                    "VERIFY docBox=%dx%d liveBox=%dx%d docPose=(%.1f,%.1f,%.1f) livePose=(%.1f,%.1f,%.1f) "
                            + "cosine=%.4f matchThr=%.2f noMatchThr=%.2f score=%d liveness=%b status=%s",
                    docFace.getBoundingBox().width(), docFace.getBoundingBox().height(),
                    liveFace.getBoundingBox().width(), liveFace.getBoundingBox().height(),
                    docFace.getHeadEulerAngleX(), docFace.getHeadEulerAngleY(), docFace.getHeadEulerAngleZ(),
                    liveFace.getHeadEulerAngleX(), liveFace.getHeadEulerAngleY(), liveFace.getHeadEulerAngleZ(),
                    cosine, MATCH_THRESHOLD_COSINE, NO_MATCH_THRESHOLD_COSINE,
                    scorePct, livenessCompleted, decision.name()));

            return result;
        } finally {
            if (docCrop != null && !docCrop.isRecycled()) docCrop.recycle();
            if (liveCrop != null && !liveCrop.isRecycled()) liveCrop.recycle();
            if (detectionCompleted) {
                if (recycleDocWork && !docWork.isRecycled()) docWork.recycle();
                if (recycleLiveWork && !liveWork.isRecycled()) liveWork.recycle();
            }
        }
    }

    private static float[] computeEmbedding(Bitmap faceBitmap) {
        synchronized (EMBEDDER_LOCK) {
            if (interpreter == null || faceBitmap == null || faceBitmap.isRecycled()) {
                return null;
            }
            Bitmap resized = null;
            try {
                resized = (faceBitmap.getWidth() == inputWidth && faceBitmap.getHeight() == inputHeight)
                        ? faceBitmap
                        : Bitmap.createScaledBitmap(faceBitmap, inputWidth, inputHeight, true);

                int[] pixels = new int[inputWidth * inputHeight];
                resized.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight);

                ByteBuffer input = ByteBuffer.allocateDirect(4 * inputWidth * inputHeight * 3);
                input.order(ByteOrder.nativeOrder());

                for (int p : pixels) {
                    float r = ((p >> 16) & 0xFF);
                    float g = ((p >> 8) & 0xFF);
                    float b = (p & 0xFF);
                    input.putFloat((r - INPUT_MEAN) / INPUT_STD);
                    input.putFloat((g - INPUT_MEAN) / INPUT_STD);
                    input.putFloat((b - INPUT_MEAN) / INPUT_STD);
                }

                float[][] output = new float[1][embeddingSize];
                input.rewind();
                interpreter.run(input, output);
                return l2Normalize(output[0]);
            } catch (Throwable t) {
                Log.w(TAG, "Embedding inference failed: " + t.getMessage());
                return null;
            } finally {
                if (resized != null && resized != faceBitmap && !resized.isRecycled()) {
                    resized.recycle();
                }
            }
        }
    }

    private static float[] l2Normalize(float[] vec) {
        if (vec == null || vec.length == 0) {
            return null;
        }
        double sumSq = 0.0;
        for (float v : vec) {
            if (!Float.isFinite(v)) {
                return null;
            }
            sumSq += (double) v * v;
        }
        double norm = Math.sqrt(sumSq);
        if (norm < 1e-12) {
            return null;
        }
        float[] out = new float[vec.length];
        for (int i = 0; i < vec.length; i++) {
            out[i] = (float) (vec[i] / norm);
        }
        return out;
    }

    private static float cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return Float.NaN;
        }
        double dot = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
        }
        return (float) dot;
    }

    private static Bitmap ensureSoftwareArgb8888(Bitmap src) {
        if (src == null || src.isRecycled()) {
            return null;
        }
        if (src.getConfig() == Bitmap.Config.ARGB_8888) {
            return src;
        }
        try {
            return src.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Throwable t) {
            Log.w(TAG, "Failed converting bitmap to ARGB_8888: " + t.getMessage());
            return null;
        }
    }

    private static Face getLargestFace(List<Face> faces) {
        Face best = faces.get(0);
        long bestArea = faceArea(best);
        for (int i = 1; i < faces.size(); i++) {
            Face candidate = faces.get(i);
            long area = faceArea(candidate);
            if (area > bestArea) {
                best = candidate;
                bestArea = area;
            }
        }
        return best;
    }

    private static long faceArea(Face face) {
        Rect b = face.getBoundingBox();
        return (long) Math.max(0, b.width()) * (long) Math.max(0, b.height());
    }

    private static boolean hasCompetingLiveFace(List<Face> liveList, Face largest) {
        if (liveList.size() <= 1) {
            return false;
        }
        long largestArea = faceArea(largest);
        if (largestArea <= 0) {
            return false;
        }
        for (Face f : liveList) {
            if (f == largest) continue;
            if ((double) faceArea(f) / largestArea >= COMPETING_LIVE_FACE_RATIO) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFaceTooSmall(Face face) {
        Rect box = face.getBoundingBox();
        return box.width() < MIN_FACE_PX || box.height() < MIN_FACE_PX;
    }

    private static boolean isExtremePose(Face face) {
        return Math.abs(face.getHeadEulerAngleY()) > MAX_HEAD_YAW_DEG
                || Math.abs(face.getHeadEulerAngleX()) > MAX_HEAD_PITCH_DEG
                || Math.abs(face.getHeadEulerAngleZ()) > MAX_HEAD_ROLL_DEG;
    }

    /**
     * Rotates and scales the face so the eye line sits horizontally at canonical
     * proportions (~0.50 width, ~0.45 height, ~0.32 eye spacing) matching standard
     * MobileFaceNet / ArcFace 112x112 alignment.
     */
    private static Bitmap alignAndCropFace(Bitmap source, Face face, int targetW, int targetH) {
        try {
            FaceLandmark leftEye = face.getLandmark(FaceLandmark.LEFT_EYE);
            FaceLandmark rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE);
            if (leftEye == null || rightEye == null) {
                return null;
            }

            PointF e1 = leftEye.getPosition();
            PointF e2 = rightEye.getPosition();
            PointF leftmost = (e1.x <= e2.x) ? e1 : e2;
            PointF rightmost = (e1.x <= e2.x) ? e2 : e1;

            double dx = rightmost.x - leftmost.x;
            double dy = rightmost.y - leftmost.y;
            double eyeDist = Math.hypot(dx, dy);
            if (eyeDist < 10.0) {
                return null;
            }

            double angleDeg = Math.toDegrees(Math.atan2(dy, dx));
            if (Math.abs(angleDeg) > MAX_ALIGN_ROTATION_DEG) {
                return null;
            }

            float eyeCenterX = (leftmost.x + rightmost.x) / 2f;
            float eyeCenterY = (leftmost.y + rightmost.y) / 2f;
            float targetEyeCenterX = targetW * 0.50f;
            float targetEyeCenterY = targetH * 0.45f;
            float targetEyeDist = targetW * 0.32f;
            float scale = targetEyeDist / (float) eyeDist;

            Bitmap output = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            // Mid-gray maps close to 0.0 after (pixel - 127.5) / 128.0 normalization
            canvas.drawColor(Color.rgb(128, 128, 128));

            Matrix matrix = new Matrix();
            matrix.postTranslate(-eyeCenterX, -eyeCenterY);
            if (Math.abs(angleDeg) > 2.0) {
                matrix.postRotate((float) -angleDeg);
            }
            matrix.postScale(scale, scale);
            matrix.postTranslate(targetEyeCenterX, targetEyeCenterY);

            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(source, matrix, paint);
            return output;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap cropFaceWithMargin(Bitmap source, Rect box) {
        try {
            int padX = (int) (box.width() * 0.12f);
            int padY = (int) (box.height() * 0.12f);
            int left = Math.max(0, box.left - padX);
            int top = Math.max(0, box.top - padY);
            int right = Math.min(source.getWidth(), box.right + padX);
            int bottom = Math.min(source.getHeight(), box.bottom + padY);
            if (right <= left || bottom <= top) {
                return null;
            }
            return Bitmap.createBitmap(source, left, top, right - left, bottom - top);
        } catch (Throwable t) {
            return null;
        }
    }
}