package com.example.verifyid;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.Image;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraInfoUnavailableException;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class LivenessCheckActivity extends AppCompatActivity {

    private static final String TAG = "LivenessCheckActivity";
    private static final int REQUIRED_STABLE_FRAMES = 3;
    private static final int MAX_CAPTURE_DIMENSION_PX = 1080;

    private SessionManager sessionManager;
    private long activeUserId = -1L;

    private String docName = "Document";
    private long documentId = -1L;
    private String sessionId = "";
    private String imageUriStr = "";
    private boolean qrVerified = false;
    private boolean qrCryptoVerified = false;
    private String qrRawPayload = "";
    private boolean isDocumentValid = false;
    private String validationStatus = "REJECTED";
    private String validationReason = "";
    private String explanationJson = "";

    private final Object stateLock = new Object();
    private int currentStep = 0; // 0: Straight, 1: Left, 2: Right
    private int stepGeneration = 0;
    private int consecutiveValidFrames = 0;
    private boolean isCurrentPoseMatched = false;
    private boolean isCompleting = false;

    private boolean step1StraightDone = false;
    private boolean step2LeftDone = false;
    private boolean step3RightDone = false;

    private Bitmap liveCandidateBitmap = null;
    private Bitmap capturedStraightBitmap = null;
    private Bitmap capturedLeftBitmap = null;
    private Bitmap capturedRightBitmap = null;

    private final AtomicBoolean isActivityDestroyed = new AtomicBoolean(false);
    private final AtomicBoolean detectorClosed = new AtomicBoolean(false);
    private final AtomicInteger inFlightDetections = new AtomicInteger(0);

    private TextView tvStepCounter;
    private TextView tvLivenessInstruction;
    private TextView statusStep1;
    private TextView statusStep2;
    private TextView statusStep3;
    private Button btnConfirmMovement;
    private PreviewView previewView;

    private ProcessCameraProvider cameraProvider;
    private ImageAnalysis imageAnalysis;
    private FaceDetector faceDetector;
    private ExecutorService cameraExecutor;
    private ActivityResultLauncher<String> requestPermissionLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        Intent incoming = getIntent();
        if (incoming != null) {
            String extraDocName = incoming.getStringExtra("DOCUMENT_NAME");
            if (!TextUtils.isEmpty(extraDocName)) {
                docName = extraDocName;
            }
            documentId = incoming.getLongExtra("DOCUMENT_ID", -1L);
            String extraSessionId = incoming.getStringExtra("SESSION_ID");
            if (!TextUtils.isEmpty(extraSessionId)) {
                sessionId = extraSessionId;
            }
            String extraImageUri = incoming.getStringExtra("IMAGE_URI");
            if (extraImageUri != null) {
                imageUriStr = extraImageUri;
            }
            qrVerified = incoming.getBooleanExtra("QR_VERIFIED", false);
            qrCryptoVerified = incoming.getBooleanExtra("QR_CRYPTO_VERIFIED", false);
            String extraQrPayload = incoming.getStringExtra("QR_RAW_PAYLOAD");
            qrRawPayload = extraQrPayload != null ? extraQrPayload : "";
            isDocumentValid = incoming.getBooleanExtra("IS_DOCUMENT_VALID", false);
            String extraValidationStatus = incoming.getStringExtra("VALIDATION_STATUS");
            if (!TextUtils.isEmpty(extraValidationStatus)) {
                validationStatus = extraValidationStatus;
            }
            String extraValidationReason = incoming.getStringExtra("VALIDATION_REASON");
            validationReason = extraValidationReason != null ? extraValidationReason : "";
            String extraExpl = incoming.getStringExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON);
            explanationJson = extraExpl != null ? extraExpl : "";
        }
        if (TextUtils.isEmpty(sessionId)) {
            sessionId = "session_" + UUID.randomUUID();
        }

        setContentView(R.layout.activity_liveness_check);

        View livenessContainer = findViewById(R.id.livenessContainer);
        if (livenessContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(livenessContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (20 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        tvStepCounter = findViewById(R.id.tvStepCounter);
        tvLivenessInstruction = findViewById(R.id.tvLivenessInstruction);
        statusStep1 = findViewById(R.id.statusStep1);
        statusStep2 = findViewById(R.id.statusStep2);
        statusStep3 = findViewById(R.id.statusStep3);
        btnConfirmMovement = findViewById(R.id.btnConfirmMovement);
        previewView = findViewById(R.id.previewView);

        cameraExecutor = Executors.newSingleThreadExecutor();

        FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.20f)
                .build();
        faceDetector = FaceDetection.getClient(options);

        requestPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isGranted -> {
                    if (isFinishing() || isDestroyed() || isActivityDestroyed.get()) {
                        return;
                    }
                    if (isGranted) {
                        startCamera();
                    } else {
                        Toast.makeText(this, "Camera permission is required for liveness detection", Toast.LENGTH_LONG).show();
                        if (tvLivenessInstruction != null) {
                            tvLivenessInstruction.setText("Unable to Verify Liveness: Camera Permission Denied");
                            tvLivenessInstruction.setTextColor(0xFFB91C1C);
                        }
                    }
                }
        );

        setCaptureButtonEnabled(false, getButtonLabelForStep(0));
        if (btnConfirmMovement != null) {
            btnConfirmMovement.setOnClickListener(v -> handleStepCaptureAndAdvance());
        }

        verifyOwnershipAndStart();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureAuthenticated();
    }

    @Override
    protected void onPause() {
        super.onPause();

        Bitmap staleCandidate = null;
        int step;
        synchronized (stateLock) {
            if (isCompleting) {
                return;
            }
            stepGeneration++;
            consecutiveValidFrames = 0;
            isCurrentPoseMatched = false;
            staleCandidate = liveCandidateBitmap;
            liveCandidateBitmap = null;
            step = currentStep;
        }
        safeRecycle(staleCandidate);

        if (tvLivenessInstruction != null) {
            if (step == 0) {
                tvLivenessInstruction.setText("Look straight at the camera.");
            } else if (step == 1) {
                tvLivenessInstruction.setText("Slowly turn your head to the LEFT.");
            } else {
                tvLivenessInstruction.setText("Slowly turn your head to the RIGHT.");
            }
            tvLivenessInstruction.setTextColor(0xFF1E293B);
        }
        setCaptureButtonEnabled(false, getButtonLabelForStep(step));
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(LivenessCheckActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        activeUserId = sessionManager.getUserId();
        return true;
    }

    private void verifyOwnershipAndStart() {
        if (documentId <= 0) {
            checkCameraPermissionAndStart();
            return;
        }
        final long docIdSnapshot = documentId;
        final long userIdSnapshot = activeUserId;
        cameraExecutor.execute(() -> {
            if (isActivityDestroyed.get()) {
                return;
            }
            boolean owned = false;
            try {
                owned = DatabaseHelper.getInstance(this)
                        .getDocumentById(docIdSnapshot, userIdSnapshot) != null;
            } catch (Exception ignored) {
            }
            final boolean finalOwned = owned;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || isActivityDestroyed.get()) {
                    return;
                }
                if (!finalOwned) {
                    Toast.makeText(this, "Document not found for your account.", Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                checkCameraPermissionAndStart();
            });
        });
    }

    private void setCaptureButtonEnabled(boolean enabled, String label) {
        if (btnConfirmMovement != null) {
            btnConfirmMovement.setEnabled(enabled);
            btnConfirmMovement.setClickable(enabled);
            btnConfirmMovement.setAlpha(enabled ? 1.0f : 0.40f);
            if (label != null) {
                btnConfirmMovement.setText(label);
            }
        }
    }

    private void checkCameraPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void startCamera() {
        if (isFinishing() || isDestroyed() || isActivityDestroyed.get() || previewView == null) {
            return;
        }
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            if (isFinishing() || isDestroyed() || isActivityDestroyed.get()) {
                return;
            }
            try {
                ProcessCameraProvider provider = cameraProviderFuture.get();
                cameraProvider = provider;

                CameraSelector cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA;
                if (!provider.hasCamera(cameraSelector)) {
                    if (tvLivenessInstruction != null) {
                        tvLivenessInstruction.setText("Unable to Verify Liveness: Front camera unavailable.");
                        tvLivenessInstruction.setTextColor(0xFFB91C1C);
                    }
                    return;
                }

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                imageAnalysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                imageAnalysis.setAnalyzer(cameraExecutor, this::analyzeFrame);

                provider.unbindAll();
                provider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);
            } catch (ExecutionException
                     | InterruptedException
                     | CameraInfoUnavailableException
                     | IllegalArgumentException e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                Log.e(TAG, "Camera initialization failed: " + e.getMessage());
                if (tvLivenessInstruction != null) {
                    tvLivenessInstruction.setText("Unable to Verify Liveness: Camera Error");
                    tvLivenessInstruction.setTextColor(0xFFB91C1C);
                }
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @SuppressWarnings("UnsafeOptInUsageError")
    private void analyzeFrame(ImageProxy imageProxy) {
        inFlightDetections.incrementAndGet();
        if (isActivityDestroyed.get() || detectorClosed.get()) {
            imageProxy.close();
            inFlightDetections.decrementAndGet();
            maybeCloseDetectorAndExecutor();
            return;
        }

        Image mediaImage = imageProxy.getImage();
        if (mediaImage == null) {
            imageProxy.close();
            inFlightDetections.decrementAndGet();
            maybeCloseDetectorAndExecutor();
            return;
        }

        final int rotationDegrees = imageProxy.getImageInfo().getRotationDegrees();
        final int frameWidth = imageProxy.getWidth();
        final int frameHeight = imageProxy.getHeight();
        final int frameGen;
        synchronized (stateLock) {
            if (isCompleting) {
                imageProxy.close();
                inFlightDetections.decrementAndGet();
                maybeCloseDetectorAndExecutor();
                return;
            }
            frameGen = stepGeneration;
        }

        try {
            InputImage image = InputImage.fromMediaImage(mediaImage, rotationDegrees);
            faceDetector.process(image)
                    .addOnSuccessListener(cameraExecutor, faces -> {
                        if (!isActivityDestroyed.get()) {
                            evaluateLivePose(faces, imageProxy, rotationDegrees, frameWidth, frameHeight, frameGen);
                        }
                    })
                    .addOnFailureListener(cameraExecutor, e -> {
                        if (!isActivityDestroyed.get()) {
                            invalidateCurrentPose("Face detection interrupted. Hold steady.", frameGen);
                        }
                        Log.w(TAG, "Face detection failed: " + e.getMessage());
                    })
                    .addOnCompleteListener(cameraExecutor, task -> {
                        imageProxy.close();
                        inFlightDetections.decrementAndGet();
                        maybeCloseDetectorAndExecutor();
                    });
        } catch (Throwable t) {
            Log.w(TAG, "Face detection dispatch failed: " + t.getMessage());
            imageProxy.close();
            inFlightDetections.decrementAndGet();
            maybeCloseDetectorAndExecutor();
        }
    }

    private void evaluateLivePose(List<Face> faces, ImageProxy imageProxy,
                                  int rotationDegrees, int frameWidth, int frameHeight, int frameGen) {
        final int step;
        synchronized (stateLock) {
            if (frameGen != stepGeneration || isCompleting || isActivityDestroyed.get()) {
                return;
            }
            step = currentStep;
        }

        if (faces == null || faces.isEmpty()) {
            invalidateCurrentPose("No face detected. Position your face inside the frame.", frameGen);
            return;
        }

        if (faces.size() > 1) {
            invalidateCurrentPose("Multiple faces detected. Only one person is allowed.", frameGen);
            return;
        }

        Face face = faces.get(0);
        int uprightW = (rotationDegrees == 90 || rotationDegrees == 270) ? frameHeight : frameWidth;
        int uprightH = (rotationDegrees == 90 || rotationDegrees == 270) ? frameWidth : frameHeight;

        float faceWidthRatio = (float) face.getBoundingBox().width() / Math.max(1, uprightW);
        float centerXRatio = (float) face.getBoundingBox().centerX() / Math.max(1, uprightW);
        float centerYRatio = (float) face.getBoundingBox().centerY() / Math.max(1, uprightH);

        if (faceWidthRatio < 0.22f) {
            invalidateCurrentPose("Move closer to the camera so your face is clearly visible.", frameGen);
            return;
        }
        if (centerXRatio < 0.20f || centerXRatio > 0.80f || centerYRatio < 0.15f || centerYRatio > 0.85f) {
            invalidateCurrentPose("Center your face inside the camera frame.", frameGen);
            return;
        }

        // Unmirrored front-camera frame: +Y = user turned head left, -Y = user turned head right
        float yawY = face.getHeadEulerAngleY();
        float pitchX = face.getHeadEulerAngleX();
        float rollZ = face.getHeadEulerAngleZ();

        Float leftEyeOpen = face.getLeftEyeOpenProbability();
        Float rightEyeOpen = face.getRightEyeOpenProbability();
        boolean eyesOpen = (leftEyeOpen == null || leftEyeOpen > 0.40f)
                && (rightEyeOpen == null || rightEyeOpen > 0.40f);

        boolean matchesInstruction = false;
        String guidanceMessage;

        if (step == 0) {
            if (!eyesOpen) {
                guidanceMessage = "Keep both eyes open and look straight at the camera.";
            } else if (Math.abs(yawY) <= 10f && Math.abs(pitchX) <= 12f && Math.abs(rollZ) <= 12f) {
                matchesInstruction = true;
                guidanceMessage = "Looking straight detected! Tap 'Capture Straight Face'.";
            } else {
                guidanceMessage = "Look straight at the camera (keep head level and centered).";
            }
        } else if (step == 1) {
            if (yawY >= 15f) {
                matchesInstruction = true;
                guidanceMessage = "Left head turn verified! Tap 'Confirm Left Turn'.";
            } else if (yawY <= -12f) {
                guidanceMessage = "Wrong direction — turn your head to the LEFT.";
            } else {
                guidanceMessage = "Slowly turn your head to the LEFT.";
            }
        } else {
            if (yawY <= -15f) {
                matchesInstruction = true;
                guidanceMessage = "Right head turn verified! Tap 'Complete Liveness Check'.";
            } else if (yawY >= 12f) {
                guidanceMessage = "Wrong direction — turn your head to the RIGHT.";
            } else {
                guidanceMessage = "Slowly turn your head to the RIGHT.";
            }
        }

        if (!matchesInstruction) {
            invalidateCurrentPose(guidanceMessage, frameGen);
            return;
        }

        int readyCount;
        boolean needBitmap = false;
        synchronized (stateLock) {
            if (frameGen != stepGeneration || isCompleting || isActivityDestroyed.get()) {
                return;
            }
            consecutiveValidFrames++;
            readyCount = consecutiveValidFrames;
            if (readyCount >= REQUIRED_STABLE_FRAMES) {
                needBitmap = (liveCandidateBitmap == null);
            }
        }

        if (readyCount >= REQUIRED_STABLE_FRAMES) {
            // Decode and rotate off the UI thread; preserve unmirrored frame for FaceMatchingManager
            Bitmap newCapture = needBitmap ? extractUprightBitmap(imageProxy, rotationDegrees) : null;
            boolean poseReady = false;
            synchronized (stateLock) {
                if (frameGen != stepGeneration || isCompleting || isActivityDestroyed.get()) {
                    safeRecycle(newCapture);
                    return;
                }
                if (liveCandidateBitmap == null && newCapture != null) {
                    liveCandidateBitmap = newCapture;
                } else {
                    safeRecycle(newCapture);
                }
                if (liveCandidateBitmap != null) {
                    isCurrentPoseMatched = true;
                    poseReady = true;
                }
            }

            if (poseReady) {
                final String readyMsg = guidanceMessage;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || isActivityDestroyed.get()) {
                        return;
                    }
                    synchronized (stateLock) {
                        if (frameGen != stepGeneration || isCompleting) {
                            return;
                        }
                    }
                    if (tvLivenessInstruction != null) {
                        tvLivenessInstruction.setText("✓ " + readyMsg);
                        tvLivenessInstruction.setTextColor(0xFF166534);
                    }
                    setCaptureButtonEnabled(true, getButtonLabelForStep(step));
                });
            }
        } else {
            final String holdMsg = "Hold steady (" + readyCount + "/" + REQUIRED_STABLE_FRAMES + ")...";
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || isActivityDestroyed.get()) {
                    return;
                }
                synchronized (stateLock) {
                    if (frameGen != stepGeneration || isCompleting) {
                        return;
                    }
                }
                if (tvLivenessInstruction != null) {
                    tvLivenessInstruction.setText(holdMsg);
                    tvLivenessInstruction.setTextColor(0xFF1E40AF);
                }
                setCaptureButtonEnabled(false, getButtonLabelForStep(step));
            });
        }
    }

    private void invalidateCurrentPose(String reason, int frameGen) {
        final int step;
        Bitmap toRecycle = null;
        synchronized (stateLock) {
            if (frameGen != stepGeneration || isCompleting || isActivityDestroyed.get()) {
                return;
            }
            consecutiveValidFrames = 0;
            isCurrentPoseMatched = false;
            toRecycle = liveCandidateBitmap;
            liveCandidateBitmap = null;
            step = currentStep;
        }
        safeRecycle(toRecycle);

        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || isActivityDestroyed.get()) {
                return;
            }
            synchronized (stateLock) {
                if (frameGen != stepGeneration || isCompleting) {
                    return;
                }
            }
            if (tvLivenessInstruction != null) {
                tvLivenessInstruction.setText(reason);
                tvLivenessInstruction.setTextColor(0xFFB91C1C);
            }
            setCaptureButtonEnabled(false, getButtonLabelForStep(step));
        });
    }

    private String getButtonLabelForStep(int step) {
        if (step == 0) return "Capture Straight Face";
        if (step == 1) return "Confirm Left Turn";
        return "Complete Liveness Check  →";
    }

    private Bitmap extractUprightBitmap(ImageProxy imageProxy, int rotationDegrees) {
        Bitmap rawBmp = null;
        try {
            rawBmp = imageProxy.toBitmap();
            if (rawBmp == null) {
                return null;
            }
            int width = rawBmp.getWidth();
            int height = rawBmp.getHeight();
            int uprightW = (rotationDegrees == 90 || rotationDegrees == 270) ? height : width;
            int uprightH = (rotationDegrees == 90 || rotationDegrees == 270) ? width : height;
            int maxSide = Math.max(uprightW, uprightH);
            float scale = maxSide > MAX_CAPTURE_DIMENSION_PX
                    ? (float) MAX_CAPTURE_DIMENSION_PX / maxSide
                    : 1.0f;

            if (rotationDegrees == 0 && scale == 1.0f) {
                return rawBmp;
            }

            Matrix matrix = new Matrix();
            if (rotationDegrees != 0) {
                matrix.postRotate(rotationDegrees);
            }
            if (scale < 1.0f) {
                matrix.postScale(scale, scale);
            }
            Bitmap transformed = Bitmap.createBitmap(rawBmp, 0, 0, width, height, matrix, true);
            if (transformed != rawBmp) {
                rawBmp.recycle();
            }
            return transformed;
        } catch (Throwable t) {
            safeRecycle(rawBmp);
            Log.w(TAG, "Failed to extract camera frame: " + t.getMessage());
            return null;
        }
    }

    private void handleStepCaptureAndAdvance() {
        int completedStep;
        Bitmap straightForSession = null;
        Bitmap leftToRecycle = null;
        Bitmap rightToRecycle = null;
        boolean missingCriteria = false;

        synchronized (stateLock) {
            if (isCompleting) {
                return;
            }
            if (!isCurrentPoseMatched || liveCandidateBitmap == null || liveCandidateBitmap.isRecycled()) {
                completedStep = currentStep;
                missingCriteria = true;
            } else {
                completedStep = currentStep;
                Bitmap captured = liveCandidateBitmap;
                liveCandidateBitmap = null;
                isCurrentPoseMatched = false;
                consecutiveValidFrames = 0;
                stepGeneration++;

                if (completedStep == 0) {
                    safeRecycle(capturedStraightBitmap);
                    capturedStraightBitmap = captured;
                    step1StraightDone = true;
                    currentStep = 1;
                } else if (completedStep == 1) {
                    safeRecycle(capturedLeftBitmap);
                    capturedLeftBitmap = captured;
                    step2LeftDone = true;
                    currentStep = 2;
                } else {
                    safeRecycle(capturedRightBitmap);
                    capturedRightBitmap = captured;
                    step3RightDone = true;

                    boolean allCriteriaMet = step1StraightDone
                            && step2LeftDone
                            && step3RightDone
                            && capturedStraightBitmap != null
                            && !capturedStraightBitmap.isRecycled()
                            && capturedLeftBitmap != null
                            && capturedRightBitmap != null;

                    if (!allCriteriaMet) {
                        missingCriteria = true;
                    } else {
                        isCompleting = true;
                        straightForSession = capturedStraightBitmap;
                        capturedStraightBitmap = null; // Ownership transferred to session
                        leftToRecycle = capturedLeftBitmap;
                        capturedLeftBitmap = null;
                        rightToRecycle = capturedRightBitmap;
                        capturedRightBitmap = null;
                    }
                }
            }
        }

        if (missingCriteria) {
            if (completedStep >= 2) {
                Toast.makeText(this, "All liveness criteria must be met before processing.", Toast.LENGTH_LONG).show();
                resetAllLivenessSteps();
            } else {
                Toast.makeText(this, "Pose not matched. Follow the on-screen instruction first.", Toast.LENGTH_SHORT).show();
                setCaptureButtonEnabled(false, getButtonLabelForStep(completedStep));
            }
            return;
        }

        if (completedStep == 0) {
            if (tvStepCounter != null) tvStepCounter.setText("Step 2 / 3");
            if (tvLivenessInstruction != null) {
                tvLivenessInstruction.setText("Slowly turn your head to the LEFT.");
                tvLivenessInstruction.setTextColor(0xFF1E293B);
            }
            if (statusStep1 != null) {
                statusStep1.setText("✓ Captured");
                statusStep1.setTextColor(0xFF166534);
            }
            if (statusStep2 != null) {
                statusStep2.setText("In Progress");
                statusStep2.setTextColor(0xFF2563EB);
            }
            setCaptureButtonEnabled(false, getButtonLabelForStep(1));
            Toast.makeText(this, "Straight-gaze face image captured!", Toast.LENGTH_SHORT).show();

        } else if (completedStep == 1) {
            if (tvStepCounter != null) tvStepCounter.setText("Step 3 / 3");
            if (tvLivenessInstruction != null) {
                tvLivenessInstruction.setText("Slowly turn your head to the RIGHT.");
                tvLivenessInstruction.setTextColor(0xFF1E293B);
            }
            if (statusStep2 != null) {
                statusStep2.setText("✓ Captured");
                statusStep2.setTextColor(0xFF166534);
            }
            if (statusStep3 != null) {
                statusStep3.setText("In Progress");
                statusStep3.setTextColor(0xFF2563EB);
            }
            setCaptureButtonEnabled(false, getButtonLabelForStep(2));
            Toast.makeText(this, "Left head movement verified!", Toast.LENGTH_SHORT).show();

        } else {
            if (statusStep3 != null) {
                statusStep3.setText("✓ Verified");
                statusStep3.setTextColor(0xFF166534);
            }
            setCaptureButtonEnabled(false, getButtonLabelForStep(2));

            safeRecycle(leftToRecycle);
            safeRecycle(rightToRecycle);

            VerificationSessionManager.SessionData sessionData =
                    VerificationSessionManager.createOrGetSession(sessionId);
            sessionData.liveFaceBitmap = straightForSession;
            sessionData.livenessPassed = true;

            Intent intent = new Intent(LivenessCheckActivity.this, AiScreeningActivity.class);
            intent.putExtra("DOCUMENT_NAME", docName);
            intent.putExtra("DOCUMENT_ID", documentId);
            intent.putExtra("SESSION_ID", sessionId);
            intent.putExtra("IMAGE_URI", imageUriStr);
            intent.putExtra("LIVENESS_PASSED", true);
            intent.putExtra("QR_VERIFIED", qrVerified);
            intent.putExtra("QR_CRYPTO_VERIFIED", qrCryptoVerified);
            intent.putExtra("QR_RAW_PAYLOAD", qrRawPayload);
            intent.putExtra("IS_DOCUMENT_VALID", isDocumentValid);
            intent.putExtra("VALIDATION_STATUS", validationStatus);
            intent.putExtra("VALIDATION_REASON", validationReason);
            intent.putExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON, explanationJson);
            startActivity(intent);
            finish();
        }
    }

    private void resetAllLivenessSteps() {
        Bitmap c;
        Bitmap s;
        Bitmap l;
        Bitmap r;
        synchronized (stateLock) {
            currentStep = 0;
            stepGeneration++;
            consecutiveValidFrames = 0;
            isCurrentPoseMatched = false;
            isCompleting = false;
            step1StraightDone = false;
            step2LeftDone = false;
            step3RightDone = false;

            c = liveCandidateBitmap;
            s = capturedStraightBitmap;
            l = capturedLeftBitmap;
            r = capturedRightBitmap;
            liveCandidateBitmap = null;
            capturedStraightBitmap = null;
            capturedLeftBitmap = null;
            capturedRightBitmap = null;
        }
        safeRecycle(c);
        safeRecycle(s);
        safeRecycle(l);
        safeRecycle(r);

        if (tvStepCounter != null) tvStepCounter.setText("Step 1 / 3");
        if (tvLivenessInstruction != null) {
            tvLivenessInstruction.setText("Look straight at the camera.");
            tvLivenessInstruction.setTextColor(0xFF1E293B);
        }
        if (statusStep1 != null) {
            statusStep1.setText("In Progress");
            statusStep1.setTextColor(0xFF2563EB);
        }
        if (statusStep2 != null) {
            statusStep2.setText("Pending");
            statusStep2.setTextColor(0xFF64748B);
        }
        if (statusStep3 != null) {
            statusStep3.setText("Pending");
            statusStep3.setTextColor(0xFF64748B);
        }
        setCaptureButtonEnabled(false, getButtonLabelForStep(0));
    }

    private void recycleOwnedBitmaps() {
        Bitmap c;
        Bitmap s;
        Bitmap l;
        Bitmap r;
        synchronized (stateLock) {
            c = liveCandidateBitmap;
            s = capturedStraightBitmap;
            l = capturedLeftBitmap;
            r = capturedRightBitmap;
            liveCandidateBitmap = null;
            capturedStraightBitmap = null;
            capturedLeftBitmap = null;
            capturedRightBitmap = null;
        }
        safeRecycle(c);
        safeRecycle(s);
        safeRecycle(l);
        safeRecycle(r);
    }

    private static void safeRecycle(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    private void maybeCloseDetectorAndExecutor() {
        if (isActivityDestroyed.get()
                && inFlightDetections.get() == 0
                && detectorClosed.compareAndSet(false, true)) {
            if (faceDetector != null) {
                try {
                    faceDetector.close();
                } catch (Exception ignored) {
                }
            }
            if (cameraExecutor != null && !cameraExecutor.isShutdown()) {
                cameraExecutor.shutdown();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isActivityDestroyed.set(true);

        if (imageAnalysis != null) {
            try {
                imageAnalysis.clearAnalyzer();
            } catch (Exception ignored) {
            }
        }
        if (cameraProvider != null) {
            try {
                cameraProvider.unbindAll();
            } catch (Exception ignored) {
            }
        }

        recycleOwnedBitmaps();
        maybeCloseDetectorAndExecutor();
    }
}