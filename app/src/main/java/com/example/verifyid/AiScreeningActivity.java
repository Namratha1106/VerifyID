package com.example.verifyid;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.io.File;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class AiScreeningActivity extends AppCompatActivity {

    private static final String TAG = "AiScreeningActivity";
    private static final int MAX_ANALYSIS_DIMENSION_PX = 2048;

    private static final int COLOR_PASS = 0xFF166534;
    private static final int COLOR_REVIEW = 0xFF92400E;
    private static final int COLOR_FAIL = 0xFF991B1B;
    private static final int COLOR_NEUTRAL = 0xFF64748B;

    private SessionManager sessionManager;
    private DatabaseHelper dbHelper;
    private ExecutorService analysisExecutor;
    private final AtomicBoolean isDestroyedFlag = new AtomicBoolean(false);

    private long activeUserId = -1L;
    private String docName = "Document";
    private long documentId = -1L;
    private String sessionId = "";
    private String imageUriStr = "";
    private boolean livenessPassed = false;
    private boolean qrVerified = false;
    private boolean qrCryptoVerified = false;
    private String qrRawPayload = "";
    private boolean isDocumentValid = false;
    private boolean hasValidationExtra = false;
    private String validationStatus = "";
    private String validationReason = "";
    private String explanationJson = "";

    private TextView stepOcr, stepAuth, stepForensics, stepFace, stepLiveness, stepConsistency, stepRisk;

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
            if (!TextUtils.isEmpty(extraDocName)) docName = extraDocName;
            documentId = incoming.getLongExtra("DOCUMENT_ID", -1L);
            String extraSessionId = incoming.getStringExtra("SESSION_ID");
            if (!TextUtils.isEmpty(extraSessionId)) sessionId = extraSessionId;
            String extraImageUri = incoming.getStringExtra("IMAGE_URI");
            if (extraImageUri != null) imageUriStr = extraImageUri;
            livenessPassed = incoming.getBooleanExtra("LIVENESS_PASSED", false);
            qrVerified = incoming.getBooleanExtra("QR_VERIFIED", false);
            qrCryptoVerified = incoming.getBooleanExtra("QR_CRYPTO_VERIFIED", false);
            String extraQrPayload = incoming.getStringExtra("QR_RAW_PAYLOAD");
            qrRawPayload = extraQrPayload != null ? extraQrPayload : "";
            hasValidationExtra = incoming.hasExtra("VALIDATION_STATUS") || incoming.hasExtra("IS_DOCUMENT_VALID");
            isDocumentValid = incoming.getBooleanExtra("IS_DOCUMENT_VALID", false);
            String extraValidationStatus = incoming.getStringExtra("VALIDATION_STATUS");
            validationStatus = extraValidationStatus != null ? extraValidationStatus : "";
            String extraValidationReason = incoming.getStringExtra("VALIDATION_REASON");
            validationReason = extraValidationReason != null ? extraValidationReason : "";
            String extraExpl = incoming.getStringExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON);
            explanationJson = extraExpl != null ? extraExpl : "";
        }

        if (VerificationSessionManager.isPlaceholderSessionId(sessionId)) {
            sessionId = "session_" + UUID.randomUUID();
        }

        setContentView(R.layout.activity_ai_screening);
        dbHelper = DatabaseHelper.getInstance(this);
        analysisExecutor = Executors.newSingleThreadExecutor();

        View screeningContainer = findViewById(R.id.screeningContainer);
        if (screeningContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(screeningContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (20 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        stepOcr = findViewById(R.id.stepOcr);
        stepAuth = findViewById(R.id.stepAuth);
        stepForensics = findViewById(R.id.stepForensics);
        stepFace = findViewById(R.id.stepFace);
        stepLiveness = findViewById(R.id.stepLiveness);
        stepConsistency = findViewById(R.id.stepConsistency);
        stepRisk = findViewById(R.id.stepRisk);

        runActualScreeningAnalysis();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureAuthenticated();
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(AiScreeningActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        activeUserId = sessionManager.getUserId();
        return true;
    }

    private void runActualScreeningAnalysis() {
        final long currentUserId = activeUserId;

        analysisExecutor.execute(() -> {
            try {
                if (isDestroyedFlag.get()) return;

                if (documentId > 0) {
                    DatabaseHelper.DocumentRecordModel ownedDoc = dbHelper.getDocumentById(documentId, currentUserId);
                    if (ownedDoc == null) {
                        abortWithMessage("Document not found for your account.");
                        return;
                    }
                    if (!TextUtils.isEmpty(ownedDoc.documentType)) docName = ownedDoc.documentType;
                    if (!TextUtils.isEmpty(ownedDoc.fileReference)) imageUriStr = ownedDoc.fileReference;
                } else if (!VerificationSessionManager.isPlaceholderSessionId(sessionId)) {
                    List<DatabaseHelper.DocumentRecordModel> sessionDocs = dbHelper.getDocumentsForSession(sessionId);
                    if (sessionDocs != null) {
                        for (DatabaseHelper.DocumentRecordModel candidate : sessionDocs) {
                            if (candidate != null && dbHelper.getDocumentById(candidate.documentId, currentUserId) != null) {
                                documentId = candidate.documentId;
                                if (!TextUtils.isEmpty(candidate.documentType)) docName = candidate.documentType;
                                if (!TextUtils.isEmpty(candidate.fileReference)) imageUriStr = candidate.fileReference;
                                break;
                            }
                        }
                    }
                }

                // Step 1: OCR & Text Extraction
                DatabaseHelper.OcrRecordModel ocrRecord = documentId > 0
                        ? dbHelper.getOcrResultForDocument(documentId, currentUserId)
                        : null;
                boolean hasOcrData = ocrRecord != null
                        && !TextUtils.isEmpty(ocrRecord.rawText)
                        && (isUsableField(ocrRecord.extractedName) || isUsableField(ocrRecord.extractedDocNumber));
                updateStep(stepOcr,
                        hasOcrData ? "✓  1. OCR & Text Extraction" : "⚠  1. OCR & Text Extraction (Incomplete)",
                        hasOcrData ? COLOR_PASS : COLOR_REVIEW);

                // Decode document image or PDF safely
                Uri uri = !TextUtils.isEmpty(imageUriStr) ? Uri.parse(imageUriStr) : null;
                Bitmap bitmap = (uri != null && isAllowedUri(uri)) ? loadDocumentBitmap(uri, imageUriStr) : null;

                String scannedQr = scanQrFromBitmap(bitmap);
                String effectiveQrPayload = !TextUtils.isEmpty(scannedQr) ? scannedQr : qrRawPayload;

                String extractedName = (ocrRecord != null && ocrRecord.extractedName != null) ? ocrRecord.extractedName : "";
                String extractedDob = (ocrRecord != null && ocrRecord.extractedDob != null) ? ocrRecord.extractedDob : "";
                String extractedDocNumber = (ocrRecord != null && ocrRecord.extractedDocNumber != null) ? ocrRecord.extractedDocNumber : "";
                String rawText = (ocrRecord != null && ocrRecord.rawText != null) ? ocrRecord.rawText : "";

                // Step 2: Source & Format Verification
                AuthenticityVerificationResult authResult = DocumentSourceVerifier.verifyDocument(
                        docName, extractedName, extractedDob, extractedDocNumber, effectiveQrPayload
                );
                if (authResult != null) {
                    AuthenticityVerificationResult.Status st = authResult.getStatus();
                    if (st == AuthenticityVerificationResult.Status.VERIFIED) {
                        updateStep(stepAuth, "✓  2. Source & Format Verification", COLOR_PASS);
                    } else if (st == AuthenticityVerificationResult.Status.MISMATCH_FOUND) {
                        updateStep(stepAuth, "✕  2. Source & Format Verification (Mismatch)", COLOR_FAIL);
                    } else if (st == AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW) {
                        updateStep(stepAuth, "⚠  2. Source & Format Verification (Review)", COLOR_REVIEW);
                    } else {
                        updateStep(stepAuth, "○  2. Source & Format Verification (Unavailable)", COLOR_NEUTRAL);
                    }
                } else {
                    updateStep(stepAuth, "○  2. Source & Format Verification (Unavailable)", COLOR_NEUTRAL);
                }

                // Step 3: Image Forensics
                ForgeryAnalysisResult forgeryResult = ForgeryDetectionManager.analyzeDocument(
                        this, uri, bitmap, docName, extractedDocNumber, rawText, effectiveQrPayload
                );
                if (forgeryResult != null) {
                    ForgeryAnalysisResult.RiskCategory cat = forgeryResult.getRiskCategory();
                    if (cat == ForgeryAnalysisResult.RiskCategory.NO_SUSPICIOUS_INDICATORS) {
                        updateStep(stepForensics, "✓  3. Image Forensics", COLOR_PASS);
                    } else if (cat == ForgeryAnalysisResult.RiskCategory.POTENTIALLY_SUSPICIOUS) {
                        updateStep(stepForensics, "✕  3. Image Forensics (Suspicious)", COLOR_FAIL);
                    } else if (cat == ForgeryAnalysisResult.RiskCategory.REQUIRES_MANUAL_REVIEW) {
                        updateStep(stepForensics, "⚠  3. Image Forensics (Review)", COLOR_REVIEW);
                    } else {
                        updateStep(stepForensics, "○  3. Image Forensics (Unavailable)", COLOR_NEUTRAL);
                    }
                } else {
                    updateStep(stepForensics, "○  3. Image Forensics (Unavailable)", COLOR_NEUTRAL);
                }

                // Step 4: Face Matching
                VerificationSessionManager.SessionData sessionData =
                        VerificationSessionManager.createOrGetSession(sessionId, currentUserId);
                FaceMatchingManager.FaceVerificationResult faceResult =
                        FaceMatchingManager.verifyFace(this, bitmap, sessionData.liveFaceBitmap, livenessPassed);
                if (faceResult != null) {
                    FaceMatchingManager.FaceMatchStatus faceStatus = faceResult.getStatus();
                    if (faceStatus == FaceMatchingManager.FaceMatchStatus.MATCH) {
                        updateStep(stepFace, "✓  4. Face Matching (" + faceResult.getSimilarityScore() + "%)", COLOR_PASS);
                    } else if (faceStatus == FaceMatchingManager.FaceMatchStatus.NO_MATCH) {
                        updateStep(stepFace, "✕  4. Face Matching (No Match)", COLOR_FAIL);
                    } else {
                        updateStep(stepFace, "⚠  4. Face Matching (Review)", COLOR_REVIEW);
                    }
                } else {
                    updateStep(stepFace, "○  4. Face Matching (Unavailable)", COLOR_NEUTRAL);
                }

                // Step 5: Liveness Detection
                updateStep(stepLiveness,
                        livenessPassed ? "✓  5. Liveness Detection" : "⚠  5. Liveness Detection (Not Confirmed)",
                        livenessPassed ? COLOR_PASS : COLOR_REVIEW);

                // Step 6: Identity / Cross-Document Consistency
                CrossVerificationResult crossResult =
                        CrossDocumentVerifier.verifyDocuments(this, sessionId, documentId, currentUserId);
                if (crossResult != null && crossResult.getMode() == CrossVerificationResult.Mode.CROSS_DOCUMENT) {
                    if (crossResult.isHasDiscrepancies()) {
                        updateStep(stepConsistency, "✕  6. Identity Consistency (Discrepancy)", COLOR_FAIL);
                    } else {
                        updateStep(stepConsistency, "✓  6. Identity Consistency", COLOR_PASS);
                    }
                } else {
                    updateStep(stepConsistency, "○  6. Identity Consistency (Single Document)", COLOR_NEUTRAL);
                }

                // Step 7: Risk Scoring & XAI Report
                RiskScoringManager.RiskScoreResult riskResult = RiskScoringManager.computeRiskScore(
                        forgeryResult, authResult, faceResult, hasOcrData, crossResult
                );
                int riskScore = riskResult != null ? riskResult.getRiskScore() : -1;
                XAIExplanationManager.XAIReport xaiReport = XAIExplanationManager.generateExplanation(
                        forgeryResult, authResult, faceResult, crossResult, hasOcrData, riskScore
                );

                RiskScoringManager.RiskClassification classification = riskResult != null
                        ? riskResult.getClassification()
                        : RiskScoringManager.RiskClassification.INSUFFICIENT_EVIDENCE;

                if (classification == RiskScoringManager.RiskClassification.LOW_RISK) {
                    updateStep(stepRisk, "✓  7. Risk Assessment (Low Risk)", COLOR_PASS);
                } else if (classification == RiskScoringManager.RiskClassification.MEDIUM_RISK) {
                    updateStep(stepRisk, "⚠  7. Risk Assessment (Medium Risk)", COLOR_REVIEW);
                } else if (classification == RiskScoringManager.RiskClassification.HIGH_RISK) {
                    updateStep(stepRisk, "✕  7. Risk Assessment (High Risk)", COLOR_FAIL);
                } else {
                    updateStep(stepRisk, "○  7. Risk Assessment (Insufficient Evidence)", COLOR_NEUTRAL);
                }

                int trustScore = riskScore >= 0 ? Math.max(0, Math.min(100, 100 - riskScore)) : -1;
                String reportStatus = classification.getDisplayName();

                sessionData.ownerUserId = currentUserId;
                sessionData.documentId = documentId;
                sessionData.docName = docName;
                sessionData.imageUriStr = imageUriStr;
                sessionData.docBitmap = bitmap;
                sessionData.ocrRecord = ocrRecord;
                sessionData.forgeryResult = forgeryResult;
                sessionData.authResult = authResult;
                sessionData.faceResult = faceResult;
                sessionData.crossResult = crossResult;
                sessionData.riskResult = riskResult;
                sessionData.xaiReport = xaiReport;
                sessionData.livenessPassed = livenessPassed;
                sessionData.qrVerified = qrVerified;
                sessionData.qrCryptoVerified = qrCryptoVerified;
                sessionData.qrRawPayload = effectiveQrPayload != null ? effectiveQrPayload : "";
                sessionData.hasValidationExtra = hasValidationExtra;
                sessionData.isDocumentValid = isDocumentValid;
                sessionData.validationStatus = validationStatus;
                sessionData.validationReason = validationReason;

                if (isDestroyedFlag.get()) return;

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || isDestroyedFlag.get()) return;
                    Intent intent = new Intent(AiScreeningActivity.this, VerificationReportActivity.class);
                    intent.putExtra("DOCUMENT_NAME", docName);
                    intent.putExtra("DOCUMENT_ID", documentId);
                    intent.putExtra("SESSION_ID", sessionId);
                    intent.putExtra("IMAGE_URI", imageUriStr);
                    intent.putExtra("LIVENESS_PASSED", livenessPassed);
                    intent.putExtra("SCORE", trustScore);
                    intent.putExtra("STATUS", reportStatus);
                    intent.putExtra("QR_VERIFIED", qrVerified);
                    intent.putExtra("QR_CRYPTO_VERIFIED", qrCryptoVerified);
                    intent.putExtra("QR_RAW_PAYLOAD", effectiveQrPayload != null ? effectiveQrPayload : "");
                    intent.putExtra("IS_DOCUMENT_VALID", isDocumentValid);
                    intent.putExtra("VALIDATION_STATUS", validationStatus);
                    intent.putExtra("VALIDATION_REASON", validationReason);
                    intent.putExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON, explanationJson);
                    startActivity(intent);
                    finish();
                });
            } catch (Throwable t) {
                Log.e(TAG, "Screening analysis failed: " + t.getMessage());
                abortWithMessage("Screening analysis encountered an error. Please try again.");
            }
        });
    }

    private void updateStep(TextView view, String label, int color) {
        if (view == null || isDestroyedFlag.get()) return;
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed() && !isDestroyedFlag.get()) {
                view.setText(label);
                view.setTextColor(color);
            }
        });
    }

    private void abortWithMessage(String message) {
        if (isDestroyedFlag.get()) return;
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed() && !isDestroyedFlag.get()) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                finish();
            }
        });
    }

    private boolean isAllowedUri(Uri uri) {
        if (uri == null || TextUtils.isEmpty(uri.getScheme())) return false;
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if ("content".equals(scheme)) return true;
        if ("file".equals(scheme)) {
            String path = uri.getPath();
            if (TextUtils.isEmpty(path)) return false;
            try {
                String canonicalTarget = new File(path).getCanonicalPath();
                String filesRoot = getFilesDir().getCanonicalPath() + File.separator;
                String cacheRoot = getCacheDir().getCanonicalPath() + File.separator;
                return canonicalTarget.startsWith(filesRoot) || canonicalTarget.startsWith(cacheRoot);
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    private Bitmap loadDocumentBitmap(Uri uri, String uriStr) {
        String mimeType = null;
        try {
            mimeType = getContentResolver().getType(uri);
        } catch (Exception ignored) {}

        boolean isPdf = (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("pdf"))
                || (uriStr != null && uriStr.toLowerCase(Locale.ROOT).endsWith(".pdf"));

        if (isPdf) {
            PdfRenderer renderer = null;
            PdfRenderer.Page page = null;
            try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
                if (pfd == null) return null;
                renderer = new PdfRenderer(pfd);
                if (renderer.getPageCount() > 0) {
                    page = renderer.openPage(0);
                    int srcW = Math.max(1, page.getWidth());
                    int srcH = Math.max(1, page.getHeight());
                    float scale = Math.min(2.0f, (float) MAX_ANALYSIS_DIMENSION_PX / Math.max(srcW, srcH));
                    Bitmap rendered = Bitmap.createBitmap(
                            Math.max(1, Math.round(srcW * scale)),
                            Math.max(1, Math.round(srcH * scale)),
                            Bitmap.Config.ARGB_8888
                    );
                    Canvas canvas = new Canvas(rendered);
                    canvas.drawColor(Color.WHITE);
                    page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return rendered;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Error rendering PDF page: " + t.getMessage());
            } finally {
                if (page != null) {
                    try { page.close(); } catch (Exception ignored) {}
                }
                if (renderer != null) {
                    try { renderer.close(); } catch (Exception ignored) {}
                }
            }
            return null;
        }

        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_ANALYSIS_DIMENSION_PX);
            decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;

            Bitmap decoded;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, decodeOpts);
            }
            if (decoded == null) return null;
            return applyExifRotationIfFile(uri, decoded);
        } catch (Throwable t) {
            Log.w(TAG, "Error decoding document bitmap: " + t.getMessage());
            return null;
        }
    }

    private Bitmap applyExifRotationIfFile(Uri uri, Bitmap bitmap) {
        if (!"file".equalsIgnoreCase(uri.getScheme()) || TextUtils.isEmpty(uri.getPath())) return bitmap;
        try {
            ExifInterface exif = new ExifInterface(uri.getPath());
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    matrix.postRotate(90f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    matrix.postRotate(180f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    matrix.postRotate(270f);
                    break;
                default:
                    return bitmap;
            }
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            return rotated;
        } catch (Throwable t) {
            return bitmap;
        }
    }

    private static int calculateInSampleSize(int width, int height, int maxDim) {
        int inSampleSize = 1;
        int maxSide = Math.max(width, height);
        while ((maxSide / inSampleSize) > maxDim) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    private String scanQrFromBitmap(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return "";
        BarcodeScanner scanner = BarcodeScanning.getClient();
        try {
            List<Barcode> barcodes = Tasks.await(
                    scanner.process(InputImage.fromBitmap(bitmap, 0)),
                    5,
                    TimeUnit.SECONDS
            );
            if (barcodes != null && !barcodes.isEmpty()) {
                String raw = barcodes.get(0).getRawValue();
                return raw != null ? raw : "";
            }
        } catch (Exception e) {
            Log.w(TAG, "QR scan skipped: " + e.getMessage());
        } finally {
            try { scanner.close(); } catch (Exception ignored) {}
        }
        return "";
    }

    private static boolean isUsableField(String value) {
        if (TextUtils.isEmpty(value)) return false;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        return !"NOT DETECTED".equals(upper)
                && !"N/A".equals(upper)
                && !"NA".equals(upper)
                && !"UNKNOWN".equals(upper);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isDestroyedFlag.set(true);
        if (analysisExecutor != null && !analysisExecutor.isShutdown()) {
            analysisExecutor.shutdownNow();
        }
    }
}