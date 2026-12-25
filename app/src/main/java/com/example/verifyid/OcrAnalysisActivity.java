package com.example.verifyid;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.util.Log;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.exifinterface.media.ExifInterface;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class OcrAnalysisActivity extends AppCompatActivity {

    private static final int MAX_IMAGE_DIM = 2200;
    private static final int MAX_PDF_PAGE_DIM = 2000;
    private static final int MAX_PDF_SIGHTENGINE_PAGES = 2;
    private static final long PDF_PAGE_OCR_TIMEOUT_SECONDS = 30L;
    private static final long SIGHTENGINE_MIN_INTERVAL_MS = 1100L;

    private static final int ELA_MAX_DIM = 640;
    private static final int ELA_BLOCK_SIZE = 32;
    private static final int ELA_JPEG_QUALITY = 85;
    private static final int PDF_HEAD_SCAN_BYTES = 256 * 1024;
    private static final int PDF_TAIL_SCAN_BYTES = 512 * 1024;

    private static final Pattern PIN_CODE_PATTERN = Pattern.compile("\\b[1-9]\\d{5}\\b");
    private static final Pattern DL_NUMBER_PATTERN = Pattern.compile(
            "\\b([A-Z]{2})[\\s/-]?([0-9]{2})[\\s/-]?((19|20)[0-9]{2})[\\s/-]?([0-9]{7})\\b");

    private static final Pattern MASK_VID_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{4})[\\s\\-]?(\\d{4})[\\s\\-]?(\\d{4})[\\s\\-]?(\\d{4})(?!\\d)");
    private static final Pattern MASK_AADHAAR_PATTERN = Pattern.compile(
            "(?<!\\d)([2-9]\\d{3})([\\s\\-]?\\d{4})([\\s\\-]?(\\d{4}))(?!\\d)");

    private static final Pattern HIGH_RISK_EDITOR_PATTERN = Pattern.compile(
            "(?i)\\b(photoshop|gimp|canva|photopea|pixlr|ms\\s?paint|paint\\.net|ilovepdf|sejda|"
                    + "pdfescape|figma|illustrator|inkscape|corel(?:draw)?|affinity\\s+(?:photo|designer)|"
                    + "pixelmator|midjourney|stable\\s?diffusion|dall[\\-\\s]?e|firefly)\\b");
    private static final Pattern MEDIUM_RISK_EDITOR_PATTERN = Pattern.compile(
            "(?i)\\b(snapseed|picsart|lightroom|fotor|meitu|inshot|capcut|remini|foxit)\\b");
    private static final Pattern PDF_META_FIELD_PATTERN = Pattern.compile(
            "(?is)/(Producer|Creator|Author)\\s*\\(([^)]{1,200})\\)");

    // Scored Aadhaar name extraction constants
    private static final String AADHAAR_NAME_LOG_TAG = "OcrNameExtract";

    private static final Pattern AADHAAR_HEADER_PATTERN = Pattern.compile(
            "(?i).*(government\\s+of\\s+india|unique\\s+identification|uidai|aadhaar|aadhar|enrol+ment).*"
    );

    private static final Pattern AADHAAR_ANCHOR_PATTERN = Pattern.compile(
            "(?i).*\\b(date\\s+of\\s+birth|year\\s+of\\s+birth|yob|male|female|transgender|gender|vid|address|birth)\\b.*"
                    + "|(?i).*\\bd\\.?\\s*[o0]\\.?\\s*b\\.?(?!\\w).*"
                    + "|(?i).*(?:^|\\s)[sdwc]\\s*/\\s*[o0](?:\\.|\\b|\\s|:).*"
    );

    private static final Pattern AADHAAR_ID_LINE_PATTERN = Pattern.compile(
            ".*\\d{4}\\s*\\d{4}\\s*\\d{4}.*|(?i).*x{4}\\s*x{4}\\s*\\d{4}.*"
    );

    private static final Pattern AADHAAR_URL_PATTERN = Pattern.compile(
            "(?i).*(www\\.|https?:|\\.com|\\.in|\\.gov|\\.org).*"
    );

    private static final Pattern AADHAAR_NAME_TOKEN_PATTERN = Pattern.compile(
            "(?:[A-Za-z]\\.){1,3}[A-Za-z]?|[A-Za-z]+(?:['\\-][A-Za-z]+)*\\.?"
    );

    private static final Set<String> AADHAAR_BLOCK_TOKENS = new HashSet<>(Arrays.asList(
            "india", "govt", "government", "authority", "unique", "identification",
            "aadhaar", "aadhar", "adhaar", "uidai", "dob", "yob", "year", "birth",
            "male", "female", "transgender", "gender", "address", "addr", "vid",
            "help", "download", "issued", "issue", "date", "card", "identity",
            "proof", "enrollment", "enrolment", "father", "mother", "husband",
            "wife", "daughter", "care", "mobile", "phone", "bharat", "sarkar",
            "pehchan", "mera", "meri", "your", "my", "info", "valid", "verify",
            "print", "digital", "masked", "signed", "signature"
    ));

    private static final Set<String> AADHAAR_EXACT_STOP_WORDS = new HashSet<>(Arrays.asList(
            "to", "the", "of", "and", "for", "in", "on", "at", "by",
            "is", "no", "id", "po", "co", "so", "do", "wo", "na", "nil"
    ));

    private static class TamperCheckResult {
        final String riskLevel; // LOW, MEDIUM, HIGH
        final String message;

        TamperCheckResult(String riskLevel, String message) {
            this.riskLevel = riskLevel;
            this.message = message;
        }
    }

    private String docName = "Document";
    private Uri imageUri;
    private long documentId = -1;
    private long activeUserId = -1L;
    private boolean qrVerified = false;
    private boolean qrCryptoVerified = false;
    private String qrRawPayload = "";
    private String prefilledDocNumber = "";
    private String prefilledDob = "";
    private String prefilledName = "";
    private String prefilledAddress = "";

    private TextView tvLabel1, tvLabel2, tvLabel3, tvLabel4;
    private TextView tvOcrName, tvOcrDob, tvOcrNumber, tvOcrAddress;
    private TextView tvOcrStatus;
    private TextView tvRawOcrText;
    private LinearLayout layoutDynamicFields;

    private Button btnRetryOcr;
    private Button btnEditDetails;
    private Button btnContinueToFace;

    private SessionManager sessionManager;
    private DatabaseHelper databaseHelper;
    private OcrManager ocrManager;
    private ExecutorService ioExecutor;

    private String rawOcrText = "";
    private String extractedName = "Not Detected";
    private String extractedDob = "Not Detected";
    private String extractedDocNumber = "Not Detected";
    private String unmaskedDocNumber = "";
    private String extractedAddress = "Not Detected";
    private String extraFieldsText = "";
    private String confidenceStatus = "High Confidence";

    private boolean isProcessing = false;
    private boolean manuallyEditedDocNumber = false;
    private String qrMismatchStatus = "";
    private String qrMismatchReason = "";

    private DocumentValidator.ValidationResult lastValidationResult;
    private volatile ForgeryCheckHelper.Result lastForgeryResult;
    private volatile TamperCheckResult lastTamperResult;
    private VerificationExplainer.ExplanationReport lastExplanation;
    private VerificationExplainer.ExplanationReport restoredExplanation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ocr_analysis);

        sessionManager = new SessionManager(this);
        activeUserId = sessionManager.getUserId();
        if (activeUserId <= 0) {
            Intent authIntent = new Intent(this, AuthActivity.class);
            authIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(authIntent);
            finish();
            return;
        }

        databaseHelper = DatabaseHelper.getInstance(this);
        ocrManager = new OcrManager(this);
        ioExecutor = Executors.newSingleThreadExecutor();

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }
        if (getIntent().hasExtra("IMAGE_URI")) {
            String uriStr = getIntent().getStringExtra("IMAGE_URI");
            if (!TextUtils.isEmpty(uriStr)) {
                imageUri = Uri.parse(uriStr);
            }
        }
        if (getIntent().hasExtra("DOCUMENT_ID")) {
            documentId = getIntent().getLongExtra("DOCUMENT_ID", -1);
        }
        qrVerified = getIntent().getBooleanExtra("QR_VERIFIED", false);
        qrCryptoVerified = getIntent().getBooleanExtra("QR_CRYPTO_VERIFIED", false);
        if (getIntent().hasExtra("QR_RAW_PAYLOAD")) {
            String extraPayload = getIntent().getStringExtra("QR_RAW_PAYLOAD");
            qrRawPayload = extraPayload != null ? extraPayload : "";
        }
        if (getIntent().hasExtra("PREFILLED_DOC_NUMBER")) {
            String val = getIntent().getStringExtra("PREFILLED_DOC_NUMBER");
            prefilledDocNumber = val != null ? val : "";
        }
        if (getIntent().hasExtra("PREFILLED_DOB")) {
            String val = getIntent().getStringExtra("PREFILLED_DOB");
            prefilledDob = val != null ? val : "";
        }
        if (getIntent().hasExtra("PREFILLED_NAME")) {
            String val = getIntent().getStringExtra("PREFILLED_NAME");
            prefilledName = val != null ? val : "";
        }
        if (getIntent().hasExtra("PREFILLED_ADDRESS")) {
            String val = getIntent().getStringExtra("PREFILLED_ADDRESS");
            prefilledAddress = val != null ? val : "";
        }

        View ocrContainer = findViewById(R.id.ocrContainer);
        if (ocrContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(ocrContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                v.setPadding((int) (20 * density), topInset + (int) (12 * density),
                        (int) (20 * density), (int) (24 * density));
                return insets;
            });
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        tvLabel1 = findViewById(R.id.tvLabel1);
        tvLabel2 = findViewById(R.id.tvLabel2);
        tvLabel3 = findViewById(R.id.tvLabel3);
        tvLabel4 = findViewById(R.id.tvLabel4);

        tvOcrName = findViewById(R.id.tvOcrName);
        tvOcrDob = findViewById(R.id.tvOcrDob);
        tvOcrNumber = findViewById(R.id.tvOcrNumber);
        tvOcrAddress = findViewById(R.id.tvOcrAddress);
        tvOcrStatus = findViewById(R.id.tvOcrStatus);
        tvRawOcrText = findViewById(R.id.tvRawOcrText);
        layoutDynamicFields = findViewById(R.id.layoutDynamicFields);

        btnRetryOcr = findViewById(R.id.btnRetryOcr);
        btnEditDetails = findViewById(R.id.btnEditDetails);
        btnContinueToFace = findViewById(R.id.btnContinueToFace);

        applyDocumentTypeLabels();

        if (btnRetryOcr != null) {
            btnRetryOcr.setOnClickListener(v -> {
                if (!isProcessing) performOcr();
            });
        }

        if (btnEditDetails != null) {
            btnEditDetails.setOnClickListener(v -> {
                if (!isProcessing) showEditDialog();
            });
        }

        if (btnContinueToFace != null) {
            btnContinueToFace.setOnClickListener(v -> {
                if (isProcessing) return;
                saveResultsToDatabase();
                String status = lastValidationResult != null ? lastValidationResult.status : "REJECTED";
                String summaryText = lastExplanation != null && !TextUtils.isEmpty(lastExplanation.headline)
                        ? lastExplanation.headline + "\n\n" + lastExplanation.recommendedAction
                        : (lastValidationResult != null ? lastValidationResult.reason : "Verification failed.");

                if ("REJECTED".equalsIgnoreCase(status)) {
                    AlertDialog.Builder dlg = new AlertDialog.Builder(this)
                            .setTitle("Document Rejected")
                            .setMessage(summaryText + "\n\nThis document has been logged as REJECTED in My Documents.")
                            .setPositiveButton("Re-upload Document", (dialog, which) -> finish())
                            .setNegativeButton("Stay & Review", null);
                    if (lastExplanation != null) {
                        dlg.setNeutralButton("Why Rejected?", (dialog, which) ->
                                VerificationExplainer.showExplanationDialog(this, lastExplanation));
                    }
                    dlg.show();
                } else if ("NEEDS_MANUAL_REVIEW".equalsIgnoreCase(status)) {
                    AlertDialog.Builder dlg = new AlertDialog.Builder(this)
                            .setTitle("Manual Review Required")
                            .setMessage(summaryText)
                            .setPositiveButton("Proceed to Verification", (dialog, which) -> launchFaceVerification())
                            .setNegativeButton("Re-upload Document", (dialog, which) -> finish());
                    if (lastExplanation != null) {
                        dlg.setNeutralButton("Why Flagged?", (dialog, which) ->
                                VerificationExplainer.showExplanationDialog(this, lastExplanation));
                    }
                    dlg.show();
                } else {
                    launchFaceVerification();
                }
            });
        }

        if (documentId != -1) {
            DatabaseHelper.DocumentRecordModel existingDoc =
                    databaseHelper.getDocumentById(documentId, activeUserId);
            if (existingDoc == null) {
                documentId = -1;
            } else {
                DatabaseHelper.OcrRecordModel existingOcr =
                        databaseHelper.getOcrResultForDocument(documentId, activeUserId);
                if (existingOcr != null && "Success".equals(existingOcr.ocrStatus)) {
                    extractedName = existingOcr.extractedName != null ? existingOcr.extractedName : "Not Detected";
                    extractedDob = existingOcr.extractedDob != null ? existingOcr.extractedDob : "Not Detected";
                    extractedDocNumber = existingOcr.extractedDocNumber != null ? existingOcr.extractedDocNumber : "Not Detected";
                    unmaskedDocNumber = (!TextUtils.isEmpty(extractedDocNumber)
                            && !extractedDocNumber.toUpperCase(Locale.ROOT).contains("XXXX"))
                            ? extractedDocNumber : "";
                    extractedAddress = existingOcr.extractedAddress != null ? existingOcr.extractedAddress : "Not Detected";
                    rawOcrText = existingOcr.rawText != null ? existingOcr.rawText : "";
                    String rawExtrasFromDb = existingOcr.extractedExtras != null ? existingOcr.extractedExtras : "";
                    extraFieldsText = VerificationExplainer.stripJsonFromExtras(rawExtrasFromDb);

                    if (!TextUtils.isEmpty(existingDoc.verificationStatus)) {
                        applyPersistedStatus(existingDoc, rawExtrasFromDb);
                    } else {
                        runGovernmentValidation();
                    }
                    updateUIFields();
                    return;
                }
            }
        }

        performOcr();
    }

    private void applyPersistedStatus(DatabaseHelper.DocumentRecordModel doc, String rawExtrasFromDb) {
        String rawStatus = doc.verificationStatus != null ? doc.verificationStatus : "";
        VerificationStatusHelper.UiStatus parsed = VerificationStatusHelper.parse(rawStatus);
        String reason = rawStatus;
        int parenStart = rawStatus.indexOf('(');
        int parenEnd = rawStatus.lastIndexOf(')');
        if (parenStart != -1 && parenEnd > parenStart) {
            reason = rawStatus.substring(parenStart + 1, parenEnd);
        }

        switch (parsed) {
            case ACCEPTED:
                lastValidationResult = new DocumentValidator.ValidationResult(
                        true, docName, doc.riskScore >= 0 ? Math.max(0, 100 - doc.riskScore) : 95,
                        "ACCEPTED", TextUtils.isEmpty(reason) ? "Verified" : reason);
                break;
            case MANUAL_REVIEW:
                lastValidationResult = new DocumentValidator.ValidationResult(
                        false, docName, 65, "NEEDS_MANUAL_REVIEW", reason);
                break;
            default:
                lastValidationResult = new DocumentValidator.ValidationResult(
                        false, docName, 20, "REJECTED", reason);
                break;
        }

        lastExplanation = VerificationExplainer.extractOrBuildFallback(
                docName,
                lastValidationResult.status,
                lastValidationResult.score,
                lastValidationResult.reason,
                rawExtrasFromDb
        );
        restoredExplanation = lastExplanation;
        renderValidationBanner();
    }

    private void launchFaceVerification() {
        String sessionId = getIntent().getStringExtra("SESSION_ID");
        Intent intent = new Intent(OcrAnalysisActivity.this, FaceVerificationActivity.class);
        intent.putExtra("DOCUMENT_NAME", docName);
        intent.putExtra("DOCUMENT_ID", documentId);
        intent.putExtra("SESSION_ID", sessionId);
        intent.putExtra("IMAGE_URI", imageUri != null ? imageUri.toString() : "");
        intent.putExtra("QR_VERIFIED", qrVerified);
        intent.putExtra("QR_CRYPTO_VERIFIED", qrCryptoVerified);
        intent.putExtra("QR_RAW_PAYLOAD", qrRawPayload);
        intent.putExtra("IS_DOCUMENT_VALID", lastValidationResult != null && lastValidationResult.isAuthentic);
        intent.putExtra("VALIDATION_STATUS", lastValidationResult != null ? lastValidationResult.status : "REJECTED");
        intent.putExtra("VALIDATION_REASON", lastValidationResult != null ? lastValidationResult.reason : "");
        intent.putExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON,
                lastExplanation != null ? lastExplanation.toJsonString() : "");
        startActivity(intent);
    }

    private void applyDocumentTypeLabels() {
        if (tvLabel1 == null || tvLabel2 == null || tvLabel3 == null || tvLabel4 == null) return;
        switch (docName) {
            case "PAN Card":
                tvLabel1.setText("Full Name");
                tvLabel2.setText("Date of Birth");
                tvLabel3.setText("PAN Number");
                tvLabel4.setText("Father's Name");
                break;
            case "Passport":
                tvLabel1.setText("Full Name");
                tvLabel2.setText("Date of Birth");
                tvLabel3.setText("Passport Number");
                tvLabel4.setText("Nationality & Expiry");
                break;
            case "Driving Licence":
                tvLabel1.setText("Full Name");
                tvLabel2.setText("Date of Birth");
                tvLabel3.setText("Licence Number");
                tvLabel4.setText("Vehicle Class & Address");
                break;
            case "Voter ID":
                tvLabel1.setText("Full Name");
                tvLabel2.setText("Date of Birth / Age");
                tvLabel3.setText("EPIC Number");
                tvLabel4.setText("Relative's Name & Address");
                break;
            default:
                tvLabel1.setText("Full Name");
                tvLabel2.setText("Date of Birth / Date");
                tvLabel3.setText("Document Number");
                tvLabel4.setText("Address / Details");
                break;
        }
    }

    private void setActionButtonsEnabled(boolean enabled) {
        isProcessing = !enabled;
        float alpha = enabled ? 1.0f : 0.6f;
        if (btnRetryOcr != null) {
            btnRetryOcr.setEnabled(enabled);
            btnRetryOcr.setAlpha(alpha);
        }
        if (btnEditDetails != null) {
            btnEditDetails.setEnabled(enabled);
            btnEditDetails.setAlpha(alpha);
        }
        if (btnContinueToFace != null) {
            btnContinueToFace.setEnabled(enabled);
            btnContinueToFace.setAlpha(alpha);
        }
    }

    private boolean isPdfUri(Uri uri) {
        if (uri == null) return false;
        String mimeType = getContentResolver().getType(uri);
        return (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("pdf"))
                || uri.toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private void performOcr() {
        if (imageUri == null) {
            if (tvOcrStatus != null) {
                tvOcrStatus.setText("Unable to Extract: Document image URI is missing");
            }
            Toast.makeText(this, "Document image missing", Toast.LENGTH_SHORT).show();
            return;
        }

        lastForgeryResult = null;
        lastTamperResult = null;
        lastExplanation = null;
        restoredExplanation = null;
        qrMismatchStatus = "";
        qrMismatchReason = "";
        manuallyEditedDocNumber = false;
        setActionButtonsEnabled(false);

        if (tvOcrStatus != null) {
            tvOcrStatus.setTextColor(Color.parseColor("#334155"));
            tvOcrStatus.setText("Extracting & verifying (" + docName + ")...");
        }

        if (isPdfUri(imageUri)) {
            processPdf(imageUri);
        } else {
            processImage(imageUri);
        }
    }

    private void processImage(Uri uri) {
        if (ioExecutor == null || ioExecutor.isShutdown()) {
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) setActionButtonsEnabled(true);
            });
            return;
        }
        ioExecutor.execute(() -> {
            Bitmap bitmap = decodeSampledBitmap(uri, MAX_IMAGE_DIM);
            if (bitmap == null) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        setActionButtonsEnabled(true);
                        handleOcrFailure("Unable to decode document image");
                    }
                });
                return;
            }

            lastTamperResult = performOfflineImageTamperCheck(uri, bitmap);
            lastForgeryResult = ForgeryCheckHelper.checkAiGeneratedImage(
                    OcrAnalysisActivity.this,
                    uri,
                    bitmap,
                    BuildConfig.SIGHTENGINE_API_USER,
                    BuildConfig.SIGHTENGINE_API_SECRET
            );

            ocrManager.recognizeText(bitmap, new OcrManager.OcrCallback() {
                @Override
                public void onSuccess(String combinedText) {
                    if (!bitmap.isRecycled()) bitmap.recycle();
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        setActionButtonsEnabled(true);
                        rawOcrText = combinedText != null ? combinedText : "";
                        extractFields(rawOcrText, docName);
                        evaluateQrOcrMismatch();
                        applyQrPrefillFallbacks();
                        runGovernmentValidation();
                        updateUIFields();
                        saveResultsToDatabase();
                    });
                }

                @Override
                public void onError(String error) {
                    if (!bitmap.isRecycled()) bitmap.recycle();
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        setActionButtonsEnabled(true);
                        handleOcrFailure(error);
                    });
                }
            });
        });
    }

    private Bitmap decodeSampledBitmap(Uri uri, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }

            int sampleSize = 1;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxSide / sampleSize > maxDim) {
                sampleSize *= 2;
            }

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sampleSize;
            decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, decodeOpts);
            }
            if (decoded == null) return null;
            return rotateBitmapIfNeeded(uri, decoded);
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap rotateBitmapIfNeeded(Uri uri, Bitmap bitmap) {
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is != null) {
                ExifInterface exif = new ExifInterface(is);
                orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                );
            }
        } catch (Exception ignored) {
            return bitmap;
        }

        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setRotate(180f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(-90f);
                break;
            default:
                return bitmap;
        }

        try {
            Bitmap rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
            return rotated;
        } catch (OutOfMemoryError | Exception ignored) {
            return bitmap;
        }
    }

    private void processPdf(Uri uri) {
        if (ioExecutor == null || ioExecutor.isShutdown()) {
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) setActionButtonsEnabled(true);
            });
            return;
        }
        ioExecutor.execute(() -> {
            lastTamperResult = performOfflinePdfTamperCheck(uri);

            PdfRenderer renderer = null;
            StringBuilder combinedText = new StringBuilder();
            String errorMsg = null;
            ForgeryCheckHelper.Result bestForgeryResult = null;
            int sightengineCalls = 0;
            boolean stopSightengineChecks = false;

            try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
                if (pfd == null) {
                    errorMsg = "Unable to open PDF file";
                } else {
                    renderer = new PdfRenderer(pfd);
                    int pageCount = renderer.getPageCount();
                    if (pageCount == 0) {
                        errorMsg = "PDF document has no pages";
                    } else {
                        for (int i = 0; i < pageCount; i++) {
                            if (Thread.currentThread().isInterrupted()) {
                                return;
                            }
                            Bitmap pageBitmap = null;
                            PdfRenderer.Page page = null;
                            try {
                                page = renderer.openPage(i);
                                float maxPageSide = Math.max(page.getWidth(), page.getHeight());
                                float scale = Math.min(2.0f, MAX_PDF_PAGE_DIM / Math.max(1f, maxPageSide));
                                int targetW = Math.max(1, Math.round(page.getWidth() * scale));
                                int targetH = Math.max(1, Math.round(page.getHeight() * scale));

                                pageBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
                                Canvas canvas = new Canvas(pageBitmap);
                                canvas.drawColor(Color.WHITE);
                                page.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                            } finally {
                                if (page != null) {
                                    page.close();
                                }
                            }

                            if (!stopSightengineChecks && i < MAX_PDF_SIGHTENGINE_PAGES && pageBitmap != null) {
                                if (sightengineCalls > 0) {
                                    try {
                                        Thread.sleep(SIGHTENGINE_MIN_INTERVAL_MS);
                                    } catch (InterruptedException ie) {
                                        if (!pageBitmap.isRecycled()) pageBitmap.recycle();
                                        Thread.currentThread().interrupt();
                                        return;
                                    }
                                }
                                ForgeryCheckHelper.Result pageRes = ForgeryCheckHelper.checkAiGeneratedBitmap(
                                        pageBitmap,
                                        BuildConfig.SIGHTENGINE_API_USER,
                                        BuildConfig.SIGHTENGINE_API_SECRET
                                );
                                sightengineCalls++;
                                bestForgeryResult = pickHigherRiskForgeryResult(bestForgeryResult, pageRes, i + 1);
                                if (pageRes != null && pageRes.success && "HIGH".equals(pageRes.riskLevel)) {
                                    stopSightengineChecks = true;
                                }
                            }

                            final Bitmap currentBitmap = pageBitmap;
                            final AtomicBoolean timedOut = new AtomicBoolean(false);
                            final AtomicReference<String> pageTextRef = new AtomicReference<>("");
                            final CountDownLatch latch = new CountDownLatch(1);

                            ocrManager.recognizeText(currentBitmap, new OcrManager.OcrCallback() {
                                @Override
                                public void onSuccess(String pageText) {
                                    pageTextRef.set(pageText != null ? pageText : "");
                                    if (timedOut.get() && !currentBitmap.isRecycled()) {
                                        currentBitmap.recycle();
                                    }
                                    latch.countDown();
                                }

                                @Override
                                public void onError(String error) {
                                    pageTextRef.set("");
                                    if (timedOut.get() && !currentBitmap.isRecycled()) {
                                        currentBitmap.recycle();
                                    }
                                    latch.countDown();
                                }
                            });

                            boolean finished = false;
                            try {
                                finished = latch.await(PDF_PAGE_OCR_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                            } catch (InterruptedException ie) {
                                timedOut.set(true);
                                Thread.currentThread().interrupt();
                                return;
                            }

                            if (finished) {
                                if (!currentBitmap.isRecycled()) {
                                    currentBitmap.recycle();
                                }
                                String text = pageTextRef.get();
                                if (!TextUtils.isEmpty(text)) {
                                    combinedText.append(text).append("\n");
                                }
                            } else {
                                timedOut.set(true);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                errorMsg = e.getMessage();
            } finally {
                if (renderer != null) {
                    try {
                        renderer.close();
                    } catch (Exception ignored) {
                    }
                }
            }

            lastForgeryResult = bestForgeryResult;
            final String finalText = combinedText.toString();
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setActionButtonsEnabled(true);
                if (finalError != null) {
                    handleOcrFailure(finalError);
                    return;
                }
                if (TextUtils.isEmpty(finalText.trim())) {
                    handleOcrFailure("No text recognized from PDF document");
                    return;
                }
                rawOcrText = finalText;
                extractFields(rawOcrText, docName);
                evaluateQrOcrMismatch();
                applyQrPrefillFallbacks();
                runGovernmentValidation();
                updateUIFields();
                saveResultsToDatabase();
            });
        });
    }

    private ForgeryCheckHelper.Result pickHigherRiskForgeryResult(
            ForgeryCheckHelper.Result current,
            ForgeryCheckHelper.Result candidate,
            int pageNum
    ) {
        if (candidate == null) return current;
        ForgeryCheckHelper.Result tagged = new ForgeryCheckHelper.Result(
                candidate.success,
                candidate.aiGeneratedScore,
                candidate.riskLevel,
                "Page " + pageNum + ": " + candidate.message
        );
        if (current == null) return tagged;
        if (tagged.success && !current.success) return tagged;
        if (!tagged.success && current.success) return current;
        if (tagged.aiGeneratedScore > current.aiGeneratedScore) return tagged;
        return current;
    }

    // -------------------------------------------------------------------------
    // OFFLINE TAMPER CHECKS (EXIF / PDF METADATA + ERROR LEVEL ANALYSIS)
    // -------------------------------------------------------------------------
    private TamperCheckResult performOfflineImageTamperCheck(Uri uri, Bitmap bitmap) {
        String metaRisk = "LOW";
        String metaMsg = "";

        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is != null) {
                ExifInterface exif = new ExifInterface(is);
                String[] fields = new String[]{
                        exif.getAttribute(ExifInterface.TAG_SOFTWARE),
                        exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION),
                        exif.getAttribute(ExifInterface.TAG_USER_COMMENT),
                        exif.getAttribute(ExifInterface.TAG_ARTIST)
                };
                for (String value : fields) {
                    if (TextUtils.isEmpty(value)) continue;
                    Matcher high = HIGH_RISK_EDITOR_PATTERN.matcher(value);
                    if (high.find()) {
                        metaRisk = "HIGH";
                        metaMsg = "Editing software metadata detected (" + high.group(1) + ")";
                        break;
                    }
                    Matcher med = MEDIUM_RISK_EDITOR_PATTERN.matcher(value);
                    if (med.find() && "LOW".equals(metaRisk)) {
                        metaRisk = "MEDIUM";
                        metaMsg = "Photo editor metadata detected (" + med.group(1) + ")";
                    }
                }
            }
        } catch (Exception ignored) {
        }

        TamperCheckResult elaResult = performOfflineElaCheck(bitmap);

        if ("HIGH".equals(metaRisk)) {
            String combined = TextUtils.isEmpty(elaResult.message) || "LOW".equals(elaResult.riskLevel)
                    ? metaMsg
                    : metaMsg + " + " + elaResult.message;
            return new TamperCheckResult("HIGH", combined);
        }
        if ("MEDIUM".equals(metaRisk) && "MEDIUM".equals(elaResult.riskLevel)) {
            return new TamperCheckResult("HIGH", metaMsg + " + " + elaResult.message);
        }
        if ("MEDIUM".equals(metaRisk)) {
            return new TamperCheckResult("MEDIUM", metaMsg);
        }
        if ("MEDIUM".equals(elaResult.riskLevel)) {
            return elaResult;
        }
        return new TamperCheckResult("LOW", "Offline check clean (metadata & ELA)");
    }

    private TamperCheckResult performOfflineElaCheck(Bitmap sourceBitmap) {
        if (sourceBitmap == null || sourceBitmap.isRecycled()) {
            return new TamperCheckResult("LOW", "ELA skipped");
        }
        if (sourceBitmap.getWidth() < 120 || sourceBitmap.getHeight() < 120) {
            return new TamperCheckResult("LOW", "ELA skipped (small image)");
        }

        Bitmap scaled = sourceBitmap;
        boolean createdScaled = false;
        Bitmap recompressed = null;
        try {
            int maxSide = Math.max(sourceBitmap.getWidth(), sourceBitmap.getHeight());
            if (maxSide > ELA_MAX_DIM) {
                float ratio = ELA_MAX_DIM / (float) maxSide;
                int targetW = Math.max(120, Math.round(sourceBitmap.getWidth() * ratio));
                int targetH = Math.max(120, Math.round(sourceBitmap.getHeight() * ratio));
                scaled = Bitmap.createScaledBitmap(sourceBitmap, targetW, targetH, true);
                createdScaled = (scaled != sourceBitmap);
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, ELA_JPEG_QUALITY, baos)) {
                return new TamperCheckResult("LOW", "ELA skipped");
            }
            byte[] jpegBytes = baos.toByteArray();
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            recompressed = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length, opts);

            int w = scaled.getWidth();
            int h = scaled.getHeight();
            if (recompressed == null || recompressed.getWidth() != w || recompressed.getHeight() != h) {
                return new TamperCheckResult("LOW", "ELA skipped");
            }

            int cols = w / ELA_BLOCK_SIZE;
            int rows = h / ELA_BLOCK_SIZE;
            int totalBlocks = cols * rows;
            if (totalBlocks < 12) {
                return new TamperCheckResult("LOW", "ELA skipped");
            }

            int[] origPixels = new int[w * h];
            int[] compPixels = new int[w * h];
            scaled.getPixels(origPixels, 0, w, 0, 0, w, h);
            recompressed.getPixels(compPixels, 0, w, 0, 0, w, h);

            double[] blockMeans = new double[totalBlocks];
            double sum = 0.0;
            double sumSq = 0.0;
            double maxBlock = 0.0;
            int idx = 0;

            for (int r = 0; r < rows; r++) {
                int yStart = r * ELA_BLOCK_SIZE;
                for (int c = 0; c < cols; c++) {
                    int xStart = c * ELA_BLOCK_SIZE;
                    double blockErr = 0.0;
                    for (int y = yStart; y < yStart + ELA_BLOCK_SIZE; y++) {
                        int rowOffset = y * w;
                        for (int x = xStart; x < xStart + ELA_BLOCK_SIZE; x++) {
                            int p1 = origPixels[rowOffset + x];
                            int p2 = compPixels[rowOffset + x];
                            int dr = Math.abs(((p1 >> 16) & 0xFF) - ((p2 >> 16) & 0xFF));
                            int dg = Math.abs(((p1 >> 8) & 0xFF) - ((p2 >> 8) & 0xFF));
                            int db = Math.abs((p1 & 0xFF) - (p2 & 0xFF));
                            blockErr += (dr + dg + db) / 3.0;
                        }
                    }
                    double meanErr = blockErr / (ELA_BLOCK_SIZE * ELA_BLOCK_SIZE);
                    blockMeans[idx++] = meanErr;
                    sum += meanErr;
                    sumSq += meanErr * meanErr;
                    if (meanErr > maxBlock) maxBlock = meanErr;
                }
            }

            double globalMean = sum / totalBlocks;
            double variance = Math.max(0.0, (sumSq / totalBlocks) - (globalMean * globalMean));
            double globalStd = Math.sqrt(variance);

            double[] sorted = Arrays.copyOf(blockMeans, totalBlocks);
            Arrays.sort(sorted);
            double median = sorted[totalBlocks / 2];
            double p95 = sorted[Math.min(totalBlocks - 1, (int) Math.floor(totalBlocks * 0.95))];

            double zScore = (maxBlock - globalMean) / Math.max(globalStd, 0.5);
            double ratioToP95 = maxBlock / Math.max(p95, 0.5);

            if ((globalMean >= 1.5 && maxBlock >= 18.0 && ratioToP95 >= 2.5 && zScore >= 5.0)
                    || (maxBlock >= 10.0 && median < 0.5 && (maxBlock - p95) >= 8.0 && zScore >= 6.0)) {
                return new TamperCheckResult("MEDIUM", "ELA anomaly detected (possible edited/spliced region)");
            }
            return new TamperCheckResult("LOW", "No strong compression anomaly");
        } catch (OutOfMemoryError | Exception ignored) {
            return new TamperCheckResult("LOW", "ELA skipped");
        } finally {
            if (recompressed != null && !recompressed.isRecycled()) {
                recompressed.recycle();
            }
            if (createdScaled && scaled != null && !scaled.isRecycled()) {
                scaled.recycle();
            }
        }
    }

    private TamperCheckResult performOfflinePdfTamperCheck(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) return new TamperCheckResult("LOW", "PDF metadata check skipped");

            ByteArrayOutputStream headBuf = new ByteArrayOutputStream();
            byte[] tailRing = new byte[PDF_TAIL_SCAN_BYTES];
            int tailWrite = 0;
            int tailCount = 0;

            byte[] chunk = new byte[8192];
            int read;
            while ((read = is.read(chunk)) != -1) {
                if (headBuf.size() < PDF_HEAD_SCAN_BYTES) {
                    int keep = Math.min(read, PDF_HEAD_SCAN_BYTES - headBuf.size());
                    headBuf.write(chunk, 0, keep);
                }
                for (int i = 0; i < read; i++) {
                    tailRing[tailWrite] = chunk[i];
                    tailWrite = (tailWrite + 1) % PDF_TAIL_SCAN_BYTES;
                    if (tailCount < PDF_TAIL_SCAN_BYTES) tailCount++;
                }
            }

            byte[] orderedTail = new byte[tailCount];
            int tailStart = (tailWrite - tailCount + PDF_TAIL_SCAN_BYTES) % PDF_TAIL_SCAN_BYTES;
            for (int i = 0; i < tailCount; i++) {
                orderedTail[i] = tailRing[(tailStart + i) % PDF_TAIL_SCAN_BYTES];
            }

            String scanText = new String(headBuf.toByteArray(), StandardCharsets.ISO_8859_1)
                    + "\n"
                    + new String(orderedTail, StandardCharsets.ISO_8859_1);

            Matcher m = PDF_META_FIELD_PATTERN.matcher(scanText);
            String mediumFound = "";
            while (m.find()) {
                String value = m.group(2).replace("\0", "");
                Matcher high = HIGH_RISK_EDITOR_PATTERN.matcher(value);
                if (high.find()) {
                    return new TamperCheckResult("HIGH",
                            "PDF edited/exported with " + high.group(1) + " (" + m.group(1) + ")");
                }
                Matcher med = MEDIUM_RISK_EDITOR_PATTERN.matcher(value);
                if (med.find() && TextUtils.isEmpty(mediumFound)) {
                    mediumFound = "PDF metadata mentions " + med.group(1) + " (" + m.group(1) + ")";
                }
            }
            if (!TextUtils.isEmpty(mediumFound)) {
                return new TamperCheckResult("MEDIUM", mediumFound);
            }
            return new TamperCheckResult("LOW", "PDF metadata clean");
        } catch (OutOfMemoryError | Exception ignored) {
            return new TamperCheckResult("LOW", "PDF metadata check skipped");
        }
    }

    // -------------------------------------------------------------------------
    // QR vs OCR CROSS-CHECK & DISPLAY MASKING
    // -------------------------------------------------------------------------
    private void evaluateQrOcrMismatch() {
        qrMismatchStatus = "";
        qrMismatchReason = "";
        if (!qrVerified) return;

        // 1. Document number mismatch check
        if (!TextUtils.isEmpty(prefilledDocNumber)
                && !TextUtils.isEmpty(extractedDocNumber)
                && !"Not Detected".equalsIgnoreCase(extractedDocNumber)) {

            String qrNorm = prefilledDocNumber.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
            String ocrNorm = (!TextUtils.isEmpty(unmaskedDocNumber) ? unmaskedDocNumber : extractedDocNumber)
                    .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");

            boolean ocrMasked = extractedDocNumber.toUpperCase(Locale.ROOT).contains("XXXX");
            boolean qrMasked = qrNorm.contains("XXXX");

            if (ocrMasked || qrMasked) {
                String ocrLast4 = ocrNorm.length() >= 4 ? ocrNorm.substring(ocrNorm.length() - 4) : "";
                String qrLast4 = qrNorm.length() >= 4 ? qrNorm.substring(qrNorm.length() - 4) : "";
                if (!ocrLast4.isEmpty() && !qrLast4.isEmpty() && !ocrLast4.equals(qrLast4)) {
                    qrMismatchStatus = "REJECTED";
                    qrMismatchReason = "QR vs OCR mismatch: document number last 4 digits do not match";
                    return;
                }
            } else if (ocrNorm.length() >= 5 && qrNorm.length() >= 5 && !ocrNorm.equals(qrNorm)) {
                qrMismatchStatus = "REJECTED";
                qrMismatchReason = "QR vs OCR mismatch: printed ID number differs from QR";
                return;
            }
        }

        // 2. Date of Birth mismatch check
        if (!TextUtils.isEmpty(prefilledDob)
                && !TextUtils.isEmpty(extractedDob)
                && !"Not Detected".equalsIgnoreCase(extractedDob)) {
            String ocrFullDob = normalizeFullDob(extractedDob);
            String qrFullDob = normalizeFullDob(prefilledDob);
            if (!TextUtils.isEmpty(ocrFullDob) && !TextUtils.isEmpty(qrFullDob)) {
                if (!ocrFullDob.equals(qrFullDob)) {
                    qrMismatchStatus = "REJECTED";
                    qrMismatchReason = "QR vs OCR mismatch: printed DOB differs from QR";
                    return;
                }
            } else {
                String ocrYear = extractYear(extractedDob);
                String qrYear = extractYear(prefilledDob);
                if (!TextUtils.isEmpty(ocrYear) && !TextUtils.isEmpty(qrYear) && !ocrYear.equals(qrYear)) {
                    qrMismatchStatus = "REJECTED";
                    qrMismatchReason = "QR vs OCR mismatch: printed birth year differs from QR";
                    return;
                }
            }
        }

        // 3. Name mismatch check (flagged for review to tolerate minor OCR typos)
        if (!TextUtils.isEmpty(prefilledName)
                && !TextUtils.isEmpty(extractedName)
                && !"Not Detected".equalsIgnoreCase(extractedName)) {
            String n1 = prefilledName.toUpperCase(Locale.ROOT).replaceAll("[^A-Z\\s]", " ").replaceAll("\\s+", " ").trim();
            String n2 = extractedName.toUpperCase(Locale.ROOT).replaceAll("[^A-Z\\s]", " ").replaceAll("\\s+", " ").trim();
            if (n1.length() >= 3 && n2.length() >= 3 && !n1.contains(n2) && !n2.contains(n1)) {
                Set<String> t1 = new HashSet<>();
                for (String t : n1.split(" ")) {
                    if (t.length() >= 2) t1.add(t);
                }
                boolean overlap = false;
                for (String t : n2.split(" ")) {
                    if (t.length() >= 2 && t1.contains(t)) {
                        overlap = true;
                        break;
                    }
                }
                if (!overlap) {
                    qrMismatchStatus = "NEEDS_MANUAL_REVIEW";
                    qrMismatchReason = "QR vs OCR mismatch: printed name differs from QR";
                }
            }
        }
    }

    private String normalizeFullDob(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        Matcher dmy = Pattern.compile("\\b(0?[1-9]|[12][0-9]|3[01])[-/.](0?[1-9]|1[0-2])[-/.]((?:19|20)\\d{2})\\b").matcher(raw);
        if (dmy.find()) {
            return String.format(Locale.ROOT, "%02d%02d%s",
                    Integer.parseInt(dmy.group(1)), Integer.parseInt(dmy.group(2)), dmy.group(3));
        }
        Matcher ymd = Pattern.compile("\\b((?:19|20)\\d{2})[-/.](0?[1-9]|1[0-2])[-/.](0?[1-9]|[12][0-9]|3[01])\\b").matcher(raw);
        if (ymd.find()) {
            return String.format(Locale.ROOT, "%02d%02d%s",
                    Integer.parseInt(ymd.group(3)), Integer.parseInt(ymd.group(2)), ymd.group(1));
        }
        return "";
    }

    private String extractYear(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        Matcher m = Pattern.compile("\\b((?:19|20)\\d{2})\\b").matcher(raw);
        return m.find() ? m.group(1) : "";
    }

    private String maskSensitiveDigitsForDisplay(String text) {
        if (TextUtils.isEmpty(text)) return "";

        Matcher vidMatcher = MASK_VID_PATTERN.matcher(text);
        StringBuffer vidSb = new StringBuffer();
        while (vidMatcher.find()) {
            vidMatcher.appendReplacement(vidSb, "XXXX XXXX XXXX " + vidMatcher.group(4));
        }
        vidMatcher.appendTail(vidSb);

        Matcher idMatcher = MASK_AADHAAR_PATTERN.matcher(vidSb.toString());
        StringBuffer idSb = new StringBuffer();
        while (idMatcher.find()) {
            idMatcher.appendReplacement(idSb, "XXXX XXXX " + idMatcher.group(4));
        }
        idMatcher.appendTail(idSb);

        return idSb.toString();
    }

    private void applyQrPrefillFallbacks() {
        if ("Not Detected".equals(extractedDocNumber) && !TextUtils.isEmpty(prefilledDocNumber)) {
            extractedDocNumber = prefilledDocNumber;
            unmaskedDocNumber = prefilledDocNumber.toUpperCase(Locale.ROOT).contains("XXXX") ? "" : prefilledDocNumber;
        }
        if ("Not Detected".equals(extractedDob) && !TextUtils.isEmpty(prefilledDob)) {
            extractedDob = prefilledDob;
        }
        if ("Not Detected".equals(extractedName) && !TextUtils.isEmpty(prefilledName)) {
            extractedName = prefilledName;
        }
        if ("Not Detected".equals(extractedAddress) && !TextUtils.isEmpty(prefilledAddress)) {
            extractedAddress = prefilledAddress;
        }
    }

    private void runGovernmentValidation() {
        String idToValidate = !TextUtils.isEmpty(unmaskedDocNumber) ? unmaskedDocNumber : extractedDocNumber;
        if ("Not Detected".equalsIgnoreCase(idToValidate)
                || (!TextUtils.isEmpty(idToValidate) && idToValidate.toUpperCase(Locale.ROOT).contains("XXXX"))) {
            idToValidate = null;
        }

        String combinedValidationText = rawOcrText;
        if (!TextUtils.isEmpty(extractedDocNumber)
                && !"Not Detected".equals(extractedDocNumber)
                && !extractedDocNumber.toUpperCase(Locale.ROOT).contains("XXXX")) {
            combinedValidationText += "\n" + extractedDocNumber;
        }
        if (!TextUtils.isEmpty(extractedDob) && !"Not Detected".equals(extractedDob)) {
            combinedValidationText += "\nDOB: " + extractedDob;
        }

        String qrPayload = !TextUtils.isEmpty(qrRawPayload) ? qrRawPayload.trim() : null;
        lastValidationResult = DocumentValidator.validateDocument(
                docName,
                combinedValidationText,
                idToValidate,
                qrPayload,
                qrVerified,
                qrCryptoVerified
        );

        String validatorBaseStatus = lastValidationResult != null && lastValidationResult.status != null
                ? lastValidationResult.status : "REJECTED";
        String validatorBaseReason = lastValidationResult != null && lastValidationResult.reason != null
                ? lastValidationResult.reason : "Unable to validate document";

        applyIntegrityChecksToValidation();

        String resolvedType = (lastValidationResult != null
                && !"Unknown Document".equalsIgnoreCase(lastValidationResult.detectedDocType))
                ? lastValidationResult.detectedDocType
                : docName;
        lastExplanation = VerificationExplainer.build(
                resolvedType,
                lastValidationResult != null ? lastValidationResult.status : "REJECTED",
                lastValidationResult != null ? lastValidationResult.score : 0,
                validatorBaseStatus,
                validatorBaseReason,
                qrVerified,
                qrCryptoVerified,
                qrMismatchStatus,
                qrMismatchReason,
                lastTamperResult != null,
                lastTamperResult != null ? lastTamperResult.riskLevel : "",
                lastTamperResult != null ? lastTamperResult.message : "",
                lastForgeryResult,
                manuallyEditedDocNumber,
                restoredExplanation
        );

        renderValidationBanner();
    }

    private void applyIntegrityChecksToValidation() {
        if (lastValidationResult == null) return;

        boolean rejected = "REJECTED".equalsIgnoreCase(lastValidationResult.status);
        boolean manualReview = "NEEDS_MANUAL_REVIEW".equalsIgnoreCase(lastValidationResult.status);
        int score = lastValidationResult.score;
        List<String> reasons = new ArrayList<>();

        if ("REJECTED".equals(qrMismatchStatus)) {
            rejected = true;
            score = Math.min(score, 15);
            reasons.add(qrMismatchReason);
        } else if ("NEEDS_MANUAL_REVIEW".equals(qrMismatchStatus)) {
            manualReview = true;
            score = Math.min(score, 55);
            reasons.add(qrMismatchReason);
        } else if (!qrVerified && restoredExplanation != null) {
            VerificationExplainer.CheckItem prevQr = restoredExplanation.findCheck(VerificationExplainer.CHECK_QR_MATCH);
            if (prevQr != null && VerificationExplainer.STATUS_FAIL.equals(prevQr.status)) {
                rejected = true;
                score = Math.min(score, 15);
                reasons.add(prevQr.detail);
            } else if (prevQr != null && VerificationExplainer.STATUS_WARN.equals(prevQr.status)) {
                manualReview = true;
                score = Math.min(score, 55);
                reasons.add(prevQr.detail);
            }
        }

        if (lastTamperResult != null) {
            if ("HIGH".equals(lastTamperResult.riskLevel)) {
                rejected = true;
                score = Math.min(score, 20);
                reasons.add("Tamper Check: " + lastTamperResult.message);
            } else if ("MEDIUM".equals(lastTamperResult.riskLevel)) {
                manualReview = true;
                score = Math.min(score, 60);
                reasons.add("Tamper Check: " + lastTamperResult.message);
            }
        } else if (restoredExplanation != null) {
            VerificationExplainer.CheckItem prevTamper = restoredExplanation.findCheck(VerificationExplainer.CHECK_OFFLINE_TAMPER);
            if (prevTamper != null && VerificationExplainer.STATUS_FAIL.equals(prevTamper.status)) {
                rejected = true;
                score = Math.min(score, 20);
                reasons.add(prevTamper.detail);
            } else if (prevTamper != null && VerificationExplainer.STATUS_WARN.equals(prevTamper.status)) {
                manualReview = true;
                score = Math.min(score, 60);
                reasons.add(prevTamper.detail);
            }
        }

        if (lastForgeryResult != null && lastForgeryResult.success) {
            if ("HIGH".equals(lastForgeryResult.riskLevel)) {
                rejected = true;
                score = Math.min(score, 20);
                reasons.add("AI Forgery Detected: " + lastForgeryResult.message);
            } else if ("MEDIUM".equals(lastForgeryResult.riskLevel)) {
                manualReview = true;
                score = Math.min(score, 65);
                reasons.add("Suspicious AI Signal: " + lastForgeryResult.message);
            }
        } else if (lastForgeryResult == null && restoredExplanation != null) {
            VerificationExplainer.CheckItem prevAi = restoredExplanation.findCheck(VerificationExplainer.CHECK_AI_FORGERY);
            if (prevAi != null && VerificationExplainer.STATUS_FAIL.equals(prevAi.status)) {
                rejected = true;
                score = Math.min(score, 20);
                reasons.add(prevAi.detail);
            } else if (prevAi != null && VerificationExplainer.STATUS_WARN.equals(prevAi.status)) {
                manualReview = true;
                score = Math.min(score, 65);
                reasons.add(prevAi.detail);
            }
        }

        if (manuallyEditedDocNumber) {
            manualReview = true;
            score = Math.min(score, 60);
            reasons.add("Document number manually edited — verify against physical card");
        }

        if (reasons.isEmpty()) return;

        String existingReason = lastValidationResult.reason != null ? lastValidationResult.reason : "";
        if (!TextUtils.isEmpty(existingReason)) {
            reasons.add(existingReason);
        }
        String finalStatus = rejected ? "REJECTED" : (manualReview ? "NEEDS_MANUAL_REVIEW" : lastValidationResult.status);
        boolean isAuthentic = "ACCEPTED".equalsIgnoreCase(finalStatus);
        lastValidationResult = new DocumentValidator.ValidationResult(
                isAuthentic,
                lastValidationResult.detectedDocType,
                score,
                finalStatus,
                TextUtils.join(" | ", reasons)
        );
    }

    private void renderValidationBanner() {
        if (lastValidationResult == null) return;
        String qrSuffix = qrVerified
                ? (qrCryptoVerified ? " + Signed QR Verified" : " + QR Parsed")
                : "";
        String status = lastValidationResult.status != null ? lastValidationResult.status : "REJECTED";
        String summaryLine = (lastExplanation != null && !TextUtils.isEmpty(lastExplanation.headline))
                ? lastExplanation.headline
                : lastValidationResult.reason;
        String tapHint = "";

        if ("ACCEPTED".equalsIgnoreCase(status)) {
            confidenceStatus = "Accepted (" + lastValidationResult.score + "%)";
            if (tvOcrStatus != null) {
                tvOcrStatus.setTextColor(Color.parseColor("#166534"));
                tvOcrStatus.setText("✓ " + summaryLine + qrSuffix + tapHint);
            }
        } else if ("NEEDS_MANUAL_REVIEW".equalsIgnoreCase(status)) {
            confidenceStatus = "Manual Review (" + lastValidationResult.score + "%)";
            if (tvOcrStatus != null) {
                tvOcrStatus.setTextColor(Color.parseColor("#92400E"));
                tvOcrStatus.setText("⚠ " + summaryLine + qrSuffix + tapHint);
            }
        } else {
            confidenceStatus = "Rejected (" + lastValidationResult.reason + ")";
            if (tvOcrStatus != null) {
                tvOcrStatus.setTextColor(Color.parseColor("#991B1B"));
                tvOcrStatus.setText("✕ " + summaryLine + tapHint);
            }
        }
    }

    private void handleOcrFailure(String errorMsg) {
        if (qrVerified && !TextUtils.isEmpty(prefilledDocNumber)) {
            qrMismatchStatus = "";
            qrMismatchReason = "";
            rawOcrText = "Sarathi Parivahan QR Verified\nLicence Number: " + prefilledDocNumber
                    + (!TextUtils.isEmpty(prefilledDob) ? "\nDOB: " + prefilledDob : "");
            applyQrPrefillFallbacks();
            runGovernmentValidation();
            updateUIFields();
            saveResultsToDatabase();
            return;
        }

        String failReason = errorMsg != null ? errorMsg : "No text recognized";
        confidenceStatus = "Rejected";
        lastValidationResult = new DocumentValidator.ValidationResult(
                false, docName, 10, "REJECTED", failReason
        );
        lastExplanation = VerificationExplainer.build(
                docName,
                "REJECTED",
                10,
                "REJECTED",
                failReason,
                qrVerified,
                qrCryptoVerified,
                qrMismatchStatus,
                qrMismatchReason,
                lastTamperResult != null,
                lastTamperResult != null ? lastTamperResult.riskLevel : "",
                lastTamperResult != null ? lastTamperResult.message : "",
                lastForgeryResult,
                manuallyEditedDocNumber,
                null
        );
        renderValidationBanner();
        updateUIFields();
        saveResultsToDatabase();

        Toast.makeText(this, "Unable to verify document. Please upload a clearer image.", Toast.LENGTH_LONG).show();
    }

    private void extractFields(String text, String docType) {
        extractedName = "Not Detected";
        extractedDob = "Not Detected";
        extractedDocNumber = "Not Detected";
        unmaskedDocNumber = "";
        extractedAddress = "Not Detected";
        extraFieldsText = "";
        confidenceStatus = "High Confidence";

        if (TextUtils.isEmpty(text)) {
            confidenceStatus = "Not Detected";
            return;
        }

        String resolved = DocumentValidator.resolveDocumentType(docType, text, qrRawPayload);
        if (!"Unknown Document".equals(resolved)) {
            docName = resolved;
            applyDocumentTypeLabels();
        }

        String[] lines = text.split("\\r?\\n");
        switch (docName) {
            case "Aadhaar Card":
                extractAadhaarFields(lines, text);
                break;
            case "PAN Card":
                extractPanFields(lines, text);
                break;
            case "Passport":
                extractPassportFields(lines, text);
                break;
            case "Driving Licence":
                extractDrivingLicenceFields(lines, text);
                break;
            case "Voter ID":
                extractVoterIdFields(lines, text);
                break;
            default:
                extractGenericFields(lines, text);
                break;
        }

        if (TextUtils.isEmpty(extractedName) || "Not Detected".equals(extractedName)) {
            String fallbackName = extractNameFallback(lines);
            if (!TextUtils.isEmpty(fallbackName)) {
                extractedName = fallbackName;
            }
        }
    }

    // -------------------------------------------------------------------------
    // 1. AADHAAR EXTRACTION
    // -------------------------------------------------------------------------
    private void extractAadhaarFields(String[] lines, String fullText) {
        Pattern aadhaarPattern = Pattern.compile("\\b[2-9]\\d{3}\\s*\\d{4}\\s*\\d{4}\\b");
        Matcher mNum = aadhaarPattern.matcher(fullText);
        if (mNum.find()) {
            String rawNum = mNum.group(0).replaceAll("\\D", "");
            if (rawNum.length() == 12) {
                unmaskedDocNumber = rawNum;
                extractedDocNumber = "XXXX XXXX " + rawNum.substring(8);
            }
        }

        Pattern dobPattern = Pattern.compile("(\\b\\d{2}[-/.]\\d{2}[-/.]\\d{4}\\b)|(\\b(19|20)\\d{2}\\b)");
        int dobLineIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            String upper = lines[i].toUpperCase(Locale.ROOT);
            if (upper.contains("DOB") || upper.contains("YEAR OF BIRTH") || upper.contains("YOB") || upper.contains("BIRTH")) {
                Matcher mDob = dobPattern.matcher(lines[i]);
                if (mDob.find()) {
                    extractedDob = mDob.group(0);
                    dobLineIndex = i;
                    break;
                } else if (i + 1 < lines.length) {
                    Matcher mNext = dobPattern.matcher(lines[i + 1]);
                    if (mNext.find()) {
                        extractedDob = mNext.group(0);
                        dobLineIndex = i + 1;
                        break;
                    }
                }
            }
        }
        if ("Not Detected".equals(extractedDob)) {
            for (int i = 0; i < lines.length; i++) {
                String upper = lines[i].toUpperCase(Locale.ROOT);
                if (upper.contains("ISSUED") || upper.contains("DOWNLOAD")) continue;
                Matcher mDobFallback = dobPattern.matcher(lines[i]);
                if (mDobFallback.find()) {
                    extractedDob = mDobFallback.group(0);
                    dobLineIndex = i;
                    break;
                }
            }
        }

        String scoredName = extractAadhaarNameScored(lines, dobLineIndex);
        if (!TextUtils.isEmpty(scoredName)) {
            extractedName = scoredName;
        }

        StringBuilder addressBuilder = new StringBuilder();
        boolean capturingAddress = false;
        for (String line : lines) {
            String clean = line.trim();
            String upper = clean.toUpperCase(Locale.ROOT);
            if (upper.contains("ADDRESS") || upper.contains("S/O") || upper.contains("D/O")
                    || upper.contains("W/O") || upper.contains("C/O")) {
                capturingAddress = true;
                String stripped = clean.replaceFirst("(?i)^.*ADDRESS\\s*:?\\s*", "").trim();
                if (!stripped.isEmpty() && (hasPinCode(stripped) || !isAadhaarBoilerplate(stripped))) {
                    addressBuilder.append(stripped).append(", ");
                }
                if (hasPinCode(clean)) break;
                continue;
            }
            if (capturingAddress) {
                if (upper.contains("UIDAI") || upper.contains("GOVERNMENT") || upper.contains("WWW.")
                        || upper.contains("HELP@") || upper.contains("1947")
                        || clean.replaceAll("\\s+", "").matches("\\d{12}")) {
                    break;
                }
                if (hasPinCode(clean) || !isAadhaarBoilerplate(clean)) {
                    addressBuilder.append(clean).append(", ");
                }
                if (hasPinCode(clean)) {
                    break;
                }
            }
        }

        String addrStr = cleanAddressString(addressBuilder.toString());
        if (TextUtils.isEmpty(addrStr) || addrStr.length() < 6) {
            addrStr = extractAddressByPinAnchor(lines, true);
        }
        extractedAddress = (!TextUtils.isEmpty(addrStr) && addrStr.length() >= 6) ? addrStr : "Not Detected";
    }

    private String extractAadhaarNameScored(String[] lines, int dobLineIndex) {
        if (lines == null || lines.length == 0) {
            return "";
        }

        // 1. Find the earliest anchor row (DOB, gender, relation, VID, Address, ID line)
        int anchorIdx = lines.length;
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i] != null ? lines[i].trim() : "";
            if (AADHAAR_ANCHOR_PATTERN.matcher(raw).matches()
                    || AADHAAR_ID_LINE_PATTERN.matcher(raw).matches()) {
                anchorIdx = i;
                break;
            }
        }
        if (dobLineIndex >= 0 && dobLineIndex < anchorIdx) {
            anchorIdx = dobLineIndex;
        }
        boolean foundAnchor = anchorIdx < lines.length;

        // 2. Start after the last header line above the anchor
        int startIdx = 0;
        for (int i = 0; i < anchorIdx; i++) {
            String raw = lines[i] != null ? lines[i].trim() : "";
            if (AADHAAR_HEADER_PATTERN.matcher(raw).matches()) {
                startIdx = i + 1;
            }
        }
        if (startIdx >= anchorIdx) {
            startIdx = 0;
        }

        Log.d(AADHAAR_NAME_LOG_TAG, "Scanning lines " + startIdx + ".." + (anchorIdx - 1)
                + " (foundAnchor=" + foundAnchor + ", dobLine=" + dobLineIndex + ")");

        // Pass 1: Between last header and anchor
        String name = scoreAadhaarNameRange(lines, startIdx, anchorIdx, anchorIdx, foundAnchor);
        if (!TextUtils.isEmpty(name)) {
            return name;
        }

        // Pass 2: Full region above anchor (if a header keyword unexpectedly trailed the name)
        if (startIdx > 0) {
            name = scoreAadhaarNameRange(lines, 0, anchorIdx, anchorIdx, foundAnchor);
            if (!TextUtils.isEmpty(name)) {
                return name;
            }
        }

        // Pass 3: Directly above DOB line (handles stray early anchor lines)
        if (dobLineIndex > 0 && dobLineIndex <= lines.length) {
            int dobStart = Math.max(0, dobLineIndex - 5);
            name = scoreAadhaarNameRange(lines, dobStart, dobLineIndex, dobLineIndex, true);
            if (!TextUtils.isEmpty(name)) {
                return name;
            }
        }

        // Pass 4: Lines right after a standalone "TO" / "TO," line (e-Aadhaar letter format)
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i] != null ? lines[i].trim() : "";
            if (trimmed.equalsIgnoreCase("TO") || trimmed.equalsIgnoreCase("TO,")) {
                int toEnd = Math.min(lines.length, i + 5);
                for (int j = i + 1; j < toEnd; j++) {
                    String tj = lines[j] != null ? lines[j].trim() : "";
                    if (AADHAAR_ANCHOR_PATTERN.matcher(tj).matches()
                            || AADHAAR_ID_LINE_PATTERN.matcher(tj).matches()) {
                        toEnd = j;
                        break;
                    }
                }
                if (i + 1 < toEnd) {
                    name = scoreAadhaarNameRange(lines, i + 1, toEnd, toEnd, false);
                    if (!TextUtils.isEmpty(name)) {
                        return name;
                    }
                }
            }
        }

        Log.d(AADHAAR_NAME_LOG_TAG, "No Aadhaar name candidate cleared threshold.");
        return "";
    }

    private String scoreAadhaarNameRange(
            String[] lines, int startIdx, int endIdx, int anchorIdx, boolean foundAnchor) {
        String bestName = "";
        int bestScore = Integer.MIN_VALUE;

        for (int i = startIdx; i < endIdx; i++) {
            String raw = lines[i] != null ? lines[i].trim() : "";
            if (raw.isEmpty()) continue;

            // Strip optional explicit "Name:" / "To:" label before separator checks
            String working = raw.replaceFirst("(?i)^(?:name|to)\\s*[:\\-,]\\s*", "").trim();

            if (working.matches(".*\\d.*") || AADHAAR_URL_PATTERN.matcher(working).matches()
                    || working.contains("/") || working.contains("\\")
                    || working.contains(":") || working.contains("@")
                    || working.contains("=") || working.contains("_")
                    || working.contains(";")) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (digits/symbol/url)");
                continue;
            }

            String cleaned = working.replaceAll("^[^A-Za-z]+|[^A-Za-z.]+$", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (cleaned.isEmpty() || cleaned.length() > 50) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (empty/too long)");
                continue;
            }

            int totalLetters = cleaned.replaceAll("[^A-Za-z]", "").length();
            if (totalLetters < 3) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (too few letters)");
                continue;
            }

            String[] words = cleaned.split(" ");
            if (words.length > 6) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (too many words)");
                continue;
            }

            String lowerFull = cleaned.toLowerCase(Locale.ROOT);
            if (AADHAAR_EXACT_STOP_WORDS.contains(lowerFull) || lowerFull.startsWith("to ")) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (stop phrase): " + cleaned);
                continue;
            }

            boolean validTokens = true;
            boolean hasBlockedWord = false;
            boolean allTitle = true;
            boolean allUpper = true;
            boolean allLower = true;
            boolean hasMultiCharWord = false;
            int maxBareLen = 0;
            int vowelPenalty = 0;

            for (String w : words) {
                if (!AADHAAR_NAME_TOKEN_PATTERN.matcher(w).matches()) {
                    validTokens = false;
                    break;
                }
                String bare = w.replace(".", "");
                if (bare.isEmpty()) {
                    validTokens = false;
                    break;
                }
                if (bare.length() > maxBareLen) {
                    maxBareLen = bare.length();
                }

                String lowerW = bare.toLowerCase(Locale.ROOT);
                if (AADHAAR_BLOCK_TOKENS.contains(lowerW)) {
                    hasBlockedWord = true;
                    break;
                }

                if (!w.contains(".") && bare.length() >= 3 && !bare.matches(".*[AEIOUaeiou].*")) {
                    vowelPenalty -= 20;
                }

                if (!isAllLowerWord(bare)) {
                    allLower = false;
                }

                if (bare.length() >= 2) {
                    hasMultiCharWord = true;
                    boolean wordTitle = isWordTitle(bare);
                    boolean wordUpper = isAllUpperWord(bare);
                    if (!wordTitle && !(w.contains(".") && wordUpper)) {
                        allTitle = false;
                    }
                    if (!wordUpper) {
                        allUpper = false;
                    }
                }
            }

            if (!validTokens || hasBlockedWord) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (invalid/label token): " + cleaned);
                continue;
            }

            // Reject short all-lowercase OCR noise lines (e.g. standalone 1–3 letter tokens)
            if (allLower && maxBareLen <= 3) {
                Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " skipped (short lowercase noise): " + cleaned);
                continue;
            }

            int score = vowelPenalty;

            if (words.length >= 2 && words.length <= 4) {
                score += 35;
            } else if (words.length == 5) {
                score += 20;
            } else if (cleaned.length() >= 4) {
                score += 20;
            } else {
                // Single 3-letter capitalized name (e.g., "Sai", "Ram")
                score += 5;
            }

            if (hasMultiCharWord && (allTitle || allUpper)) {
                score += 30;
            } else if (allLower) {
                score -= 40;
            } else {
                score -= 25;
            }

            if (foundAnchor && anchorIdx > i) {
                int distFromAnchor = anchorIdx - i;
                if (distFromAnchor <= 4) {
                    score += Math.max(0, 25 - ((distFromAnchor - 1) * 5));
                }
            }

            Log.d(AADHAAR_NAME_LOG_TAG, "Line " + i + " candidate=\"" + cleaned + "\" score=" + score);

            if (score > bestScore) {
                bestScore = score;
                bestName = cleaned.replaceAll("([A-Za-z]{2,})\\.$", "$1");
            }
        }

        if (bestScore < 10) {
            return "";
        }
        Log.d(AADHAAR_NAME_LOG_TAG, "Selected=\"" + bestName + "\" score=" + bestScore);
        return bestName;
    }

    private static boolean isWordTitle(String s) {
        if (s.isEmpty() || !Character.isUpperCase(s.charAt(0))) return false;
        boolean expectNewSegment = false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' || c == '-') {
                expectNewSegment = true;
                continue;
            }
            if (!Character.isLetter(c)) return false;
            if (expectNewSegment) {
                expectNewSegment = false;
            } else if (!Character.isLowerCase(c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAllUpperWord(String s) {
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
                if (!Character.isUpperCase(c)) return false;
            }
        }
        return hasLetter;
    }

    private static boolean isAllLowerWord(String s) {
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
                if (!Character.isLowerCase(c)) return false;
            }
        }
        return hasLetter;
    }

    private static boolean isShortAllLowerNoise(String candidate) {
        if (TextUtils.isEmpty(candidate)) return false;
        String[] parts = candidate.trim().split("\\s+");
        int maxBareLen = 0;
        for (String p : parts) {
            String bare = p.replace(".", "");
            if (bare.isEmpty()) continue;
            if (!isAllLowerWord(bare)) return false;
            if (bare.length() > maxBareLen) {
                maxBareLen = bare.length();
            }
        }
        return maxBareLen > 0 && maxBareLen <= 3;
    }

    // -------------------------------------------------------------------------
    // 2. DRIVING LICENCE EXTRACTION
    // -------------------------------------------------------------------------
    private void extractDrivingLicenceFields(String[] lines, String fullText) {
        String upperFull = fullText.toUpperCase(Locale.ROOT);

        Matcher mDl = DL_NUMBER_PATTERN.matcher(upperFull);
        if (mDl.find()) {
            extractedDocNumber = mDl.group(1) + mDl.group(2) + " " + mDl.group(3) + mDl.group(5);
            unmaskedDocNumber = mDl.group(1) + mDl.group(2) + mDl.group(3) + mDl.group(5);
        }

        Pattern dobPattern = Pattern.compile("\\b(0[1-9]|[12][0-9]|3[01])[-/.](0[1-9]|1[0-2])[-/.]((19|20)\\d{2})\\b");
        int dobLineIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            String upper = lines[i].toUpperCase(Locale.ROOT);
            if (upper.contains("DOB") || upper.contains("BIRTH")) {
                Matcher mDob = dobPattern.matcher(lines[i]);
                if (mDob.find()) {
                    extractedDob = mDob.group(0);
                    dobLineIndex = i;
                    break;
                } else if (i + 1 < lines.length) {
                    Matcher mNext = dobPattern.matcher(lines[i + 1]);
                    if (mNext.find()) {
                        extractedDob = mNext.group(0);
                        dobLineIndex = i + 1;
                        break;
                    }
                }
            }
        }
        if ("Not Detected".equals(extractedDob)) {
            int earliestYear = Integer.MAX_VALUE;
            Matcher allDates = dobPattern.matcher(fullText);
            while (allDates.find()) {
                int year = Integer.parseInt(allDates.group(3));
                if (year < earliestYear && year <= 2012) {
                    earliestYear = year;
                    extractedDob = allDates.group(0);
                }
            }
        }

        for (int i = 0; i < lines.length; i++) {
            String clean = lines[i].trim();
            String upper = clean.toUpperCase(Locale.ROOT);
            if (upper.matches("^(HOLDER'?S?\\s*)?NAME\\s*:?.*")) {
                String val = cleanPersonName(clean.replaceFirst("(?i)^(HOLDER'?S?\\s*)?NAME\\s*:?\\s*", ""));
                if (isValidPersonName(val, false)) {
                    extractedName = val;
                    break;
                } else if (i + 1 < lines.length) {
                    String nextVal = cleanPersonName(lines[i + 1]);
                    if (isValidPersonName(nextVal, false)) {
                        extractedName = nextVal;
                        break;
                    }
                }
            }
        }
        if ("Not Detected".equals(extractedName)) {
            for (int i = 1; i < lines.length; i++) {
                String upper = lines[i].toUpperCase(Locale.ROOT);
                if (upper.contains("S/D/W") || upper.contains("S/W/D") || upper.startsWith("S/O")
                        || upper.startsWith("D/O") || upper.startsWith("W/O") || upper.contains("SON/DAUGHTER")) {
                    for (int back = 1; back <= 2 && (i - back) >= 0; back++) {
                        String candidate = cleanPersonName(lines[i - back]);
                        if (isValidPersonName(candidate, false)) {
                            extractedName = candidate;
                            break;
                        }
                    }
                    if (!"Not Detected".equals(extractedName)) break;
                }
            }
        }
        if ("Not Detected".equals(extractedName) && dobLineIndex > 0) {
            for (int i = dobLineIndex - 1; i >= Math.max(0, dobLineIndex - 3); i--) {
                String candidate = cleanPersonName(lines[i]);
                if (isValidPersonName(candidate, false)) {
                    extractedName = candidate;
                    break;
                }
            }
        }
        if ("Not Detected".equals(extractedName)) {
            for (String line : lines) {
                String candidate = cleanPersonName(line);
                if (isValidPersonName(candidate, false)) {
                    extractedName = candidate;
                    break;
                }
            }
        }

        List<String> covList = new ArrayList<>();
        Matcher covMatcher = Pattern.compile("\\b(MCWG|MCWOG|LMV|LMV-NT|LMV-TR|TRANS|HMV|HGV|HPV|3W-NT|3W-TR)\\b")
                .matcher(upperFull);
        while (covMatcher.find()) {
            String cov = covMatcher.group(1);
            if (!covList.contains(cov)) covList.add(cov);
        }

        StringBuilder addrBuilder = new StringBuilder();
        boolean capturingAddr = false;
        for (String line : lines) {
            String clean = line.trim();
            String upper = clean.toUpperCase(Locale.ROOT);
            if (upper.contains("ADDRESS") || upper.startsWith("ADD:") || upper.startsWith("ADD ")
                    || upper.contains("S/D/W") || upper.contains("S/W/D")
                    || upper.startsWith("S/O") || upper.startsWith("D/O")
                    || upper.startsWith("W/O") || upper.startsWith("C/O")) {
                capturingAddr = true;
                String stripped = clean.replaceFirst("(?i)^(PERMANENT|PRESENT|TEMPORARY)?\\s*(ADDRESS|ADD)\\s*:?\\s*", "").trim();
                if (!stripped.isEmpty() && (hasPinCode(stripped) || !isDlHeaderLine(stripped))) {
                    addrBuilder.append(stripped).append(", ");
                }
                if (hasPinCode(clean)) break;
                continue;
            }
            if (capturingAddr) {
                if (upper.contains("SIGN") || upper.contains("ISSUING") || upper.contains("LICENSING")
                        || upper.contains("AUTHORITY") || upper.contains("VALID") || upper.contains("COV")) {
                    break;
                }
                addrBuilder.append(clean).append(", ");
                if (hasPinCode(clean)) break;
            }
        }

        String addr = cleanAddressString(addrBuilder.toString());
        if (TextUtils.isEmpty(addr) || addr.length() < 6) {
            addr = extractAddressByPinAnchor(lines, false);
        }

        String covStr = covList.isEmpty() ? "" : "COV: " + TextUtils.join(", ", covList);
        if (!covStr.isEmpty() && !TextUtils.isEmpty(addr)) {
            extractedAddress = addr + " (" + covStr + ")";
        } else if (!TextUtils.isEmpty(addr)) {
            extractedAddress = addr;
        } else if (!covStr.isEmpty()) {
            extractedAddress = covStr;
        }
    }

    // -------------------------------------------------------------------------
    // 3. PAN CARD EXTRACTION
    // -------------------------------------------------------------------------
    private void extractPanFields(String[] lines, String fullText) {
        Pattern panPattern = Pattern.compile("\\b[A-Z]{3}[PCHFATBLJG][A-Z][0-9]{4}[A-Z]\\b");
        Matcher mPan = panPattern.matcher(fullText.toUpperCase(Locale.ROOT));
        if (mPan.find()) {
            extractedDocNumber = mPan.group(0);
            unmaskedDocNumber = extractedDocNumber;
        }

        Pattern dobPattern = Pattern.compile("\\b(0[1-9]|[12][0-9]|3[01])/(0[1-9]|1[0-2])/(19|20)\\d{2}\\b");
        Matcher mDob = dobPattern.matcher(fullText);
        if (mDob.find()) {
            extractedDob = mDob.group(0);
        }

        List<String> candidateNames = new ArrayList<>();
        for (String line : lines) {
            String clean = line.trim();
            String upper = clean.toUpperCase(Locale.ROOT);
            if (clean.length() < 3 || clean.matches(".*\\d.*")) continue;
            if (upper.contains("INCOME") || upper.contains("TAX") || upper.contains("DEPARTMENT")
                    || upper.contains("GOVT") || upper.contains("GOVERNMENT") || upper.contains("INDIA")
                    || upper.contains("PERMANENT") || upper.contains("ACCOUNT") || upper.contains("NUMBER")
                    || upper.contains("CARD") || upper.contains("SIGNATURE") || upper.contains("FATHER")
                    || upper.equals("NAME") || upper.contains("DATE OF BIRTH")) {
                continue;
            }
            String cleanedName = cleanPersonName(clean);
            if (cleanedName.matches("[A-Za-z\\s\\.]{3,45}")) {
                candidateNames.add(cleanedName);
            }
        }
        if (candidateNames.size() >= 1) extractedName = candidateNames.get(0);
        if (candidateNames.size() >= 2) extractedAddress = "Father: " + candidateNames.get(1);
    }

    // -------------------------------------------------------------------------
    // 4. PASSPORT EXTRACTION
    // -------------------------------------------------------------------------
    private void extractPassportFields(String[] lines, String fullText) {
        String upperFull = fullText.toUpperCase(Locale.ROOT);
        Pattern passPattern = Pattern.compile("\\b[A-Z][1-9][0-9]{6}\\b");
        Matcher mPass = passPattern.matcher(upperFull);
        if (mPass.find()) {
            extractedDocNumber = mPass.group(0);
            unmaskedDocNumber = extractedDocNumber;
        }

        Pattern dobPattern = Pattern.compile("\\b(0[1-9]|[12][0-9]|3[01])[-/.](0[1-9]|1[0-2])[-/.](19|20)\\d{2}\\b");
        Matcher mDob = dobPattern.matcher(fullText);
        if (mDob.find()) {
            extractedDob = mDob.group(0);
        }

        for (String line : lines) {
            String compact = line.replace(" ", "").toUpperCase(Locale.ROOT);
            if (compact.startsWith("P<IND") && compact.length() > 10) {
                String namePart = compact.substring(5).replace("<<", " ").replace("<", " ").trim();
                if (!namePart.isEmpty()) {
                    extractedName = namePart;
                    break;
                }
            }
        }

        if ("Not Detected".equals(extractedName)) {
            for (String line : lines) {
                String clean = line.trim();
                String upper = clean.toUpperCase(Locale.ROOT);
                if (clean.length() < 3 || clean.matches(".*\\d.*")) continue;
                if (upper.contains("PASSPORT") || upper.contains("REPUBLIC") || upper.contains("INDIA")
                        || upper.contains("NATIONALITY") || upper.contains("SURNAME") || upper.contains("GIVEN")
                        || upper.contains("PLACE") || upper.contains("SEX") || upper.contains("DATE")) {
                    continue;
                }
                String candidate = cleanPersonName(clean);
                if (candidate.matches("[A-Za-z\\s\\.]{3,45}")) {
                    extractedName = candidate;
                    break;
                }
            }
        }

        String pinAddr = extractAddressByPinAnchor(lines, false);
        if (!TextUtils.isEmpty(pinAddr)) {
            extractedAddress = pinAddr;
        } else {
            extractedAddress = upperFull.contains("INDIAN") ? "Nationality: INDIAN" : "Republic of India";
        }
    }

    // -------------------------------------------------------------------------
    // 5. VOTER ID (EPIC) EXTRACTION
    // -------------------------------------------------------------------------
    private void extractVoterIdFields(String[] lines, String fullText) {
        Pattern epicPattern = Pattern.compile("\\b[A-Z]{3}[0-9]{7}\\b");
        Matcher mEpic = epicPattern.matcher(fullText.toUpperCase(Locale.ROOT));
        if (mEpic.find()) {
            extractedDocNumber = mEpic.group(0);
            unmaskedDocNumber = extractedDocNumber;
        }

        Pattern dobPattern = Pattern.compile("(\\b\\d{2}[-/.]\\d{2}[-/.]\\d{4}\\b)|(\\b(19|20)\\d{2}\\b)");
        Matcher mDob = dobPattern.matcher(fullText);
        if (mDob.find()) {
            extractedDob = mDob.group(0);
        }

        for (String line : lines) {
            String clean = line.trim();
            String upper = clean.toUpperCase(Locale.ROOT);
            if ((upper.contains("ELECTOR") || upper.startsWith("NAME")) && clean.contains(":")) {
                String val = cleanPersonName(clean.substring(clean.indexOf(':') + 1));
                if (val.length() >= 3 && !val.matches(".*\\d.*")) {
                    extractedName = val;
                    break;
                }
            }
        }
        if ("Not Detected".equals(extractedName)) {
            for (String line : lines) {
                String clean = line.trim();
                String upper = clean.toUpperCase(Locale.ROOT);
                if (clean.length() < 3 || clean.matches(".*\\d.*")) continue;
                if (upper.contains("ELECTION") || upper.contains("COMMISSION") || upper.contains("INDIA")
                        || upper.contains("IDENTITY") || upper.contains("CARD") || upper.contains("FATHER")
                        || upper.contains("HUSBAND") || upper.contains("GENDER") || upper.contains("ADDRESS")) {
                    continue;
                }
                String candidate = cleanPersonName(clean);
                if (candidate.matches("[A-Za-z\\s\\.]{3,45}")) {
                    extractedName = candidate;
                    break;
                }
            }
        }

        String pinAddr = extractAddressByPinAnchor(lines, false);
        if (!TextUtils.isEmpty(pinAddr)) {
            extractedAddress = pinAddr;
        }
    }

    private void extractGenericFields(String[] lines, String fullText) {
        Pattern numPattern = Pattern.compile("\\b[A-Z0-9]{6,15}\\b");
        Matcher mNum = numPattern.matcher(fullText);
        if (mNum.find()) {
            extractedDocNumber = mNum.group(0);
            unmaskedDocNumber = extractedDocNumber;
        }
        Pattern dobPattern = Pattern.compile("(\\b\\d{2}[-/.]\\d{2}[-/.]\\d{4}\\b)|(\\b(19|20)\\d{2}\\b)");
        Matcher mDob = dobPattern.matcher(fullText);
        if (mDob.find()) {
            extractedDob = mDob.group(0);
        }
        for (String line : lines) {
            String candidate = cleanPersonName(line);
            if (candidate.length() >= 3 && !candidate.matches(".*\\d.*")) {
                extractedName = candidate;
                break;
            }
        }
        String pinAddr = extractAddressByPinAnchor(lines, false);
        if (!TextUtils.isEmpty(pinAddr)) {
            extractedAddress = pinAddr;
        }
    }

    // -------------------------------------------------------------------------
    // SHARED NAME & ADDRESS EXTRACTION HELPERS
    // -------------------------------------------------------------------------
    private static final Pattern FALLBACK_NAME_LABEL_PATTERN = Pattern.compile(
            "(?i)^(?:\\d+[.)\\-]\\s*)?(?:(?:HOLDER'?S?|ELECTOR'?S?|FULL|CARDHOLDER'?S?|GIVEN|APPLICANT'?S?)\\s*NAME(?:\\(S\\)|S)?|NAME(?:\\(S\\)|S)?|SURNAME)(?:\\s+OF\\s+(?:THE\\s+)?(?:HOLDER|APPLICANT|ELECTOR|CARDHOLDER))?\\b(?:[^A-Za-z0-9]*(.*))?$"
    );

    private static final Pattern FALLBACK_RELATION_LINE_PATTERN = Pattern.compile(
            "\\b[SDWC]\\s*/\\s*O\\b"
    );

    private static final Pattern FALLBACK_DOB_ANCHOR_PATTERN = Pattern.compile(
            "(?i)\\b(DOB|D\\.O\\.B|DATE\\s+OF\\s+BIRTH|YEAR\\s+OF\\s+BIRTH|YOB)\\b|\\b\\d{2}[-/.]\\d{2}[-/.]\\d{4}\\b"
    );

    private static final Pattern FALLBACK_LONG_DIGITS_PATTERN = Pattern.compile("\\d{4,}");

    private static final Pattern FALLBACK_BLOCKED_WORDS_PATTERN = Pattern.compile(
            "\\b(GOVERNMENT|GOVT|INDIA|INDIAN|UNION|REPUBLIC|UNIQUE|IDENTIFICATION|IDENTIFY|AUTHORITY|"
                    + "UIDAI|AADHAAR|AADHAR|VID|MERA|PEHCHAN|ENROLMENT|ENROLLMENT|INCOME|TAX|DEPARTMENT|"
                    + "PERMANENT|ACCOUNT|NUMBER|CARD|PASSPORT|NATIONALITY|SURNAME|GIVEN|PLACE|DRIVING|"
                    + "LICENCE|LICENSE|TRANSPORT|LICENSING|MOTOR|VEHICLES|VEHICLE|AUTHORISATION|AUTHORIZATION|"
                    + "NON-TRANSPORT|CLASS|BADGE|COV|LMV|MCWG|MCWOG|FORM|STATE|VALID|TILL|ISSUE|ISSUED|"
                    + "EXPIRY|EXPIRE|DATE|DOB|BIRTH|YOB|YEAR|AGE|GENDER|SEX|MALE|FEMALE|TRANSGENDER|"
                    + "BLOOD|GROUP|ORGAN|DONOR|EMERGENCY|SIGNATURE|SIGN|HOLDER|HOLDERS|ELECTION|COMMISSION|"
                    + "ELECTOR|ELECTORS|IDENTITY|EPIC|ADDRESS|PRESENT|INFORMATION|PROOF|DOWNLOAD|HELP|"
                    + "WWW|COM|ORG|GOV|NET|PIN|CODE|NAME|NAMES|FULL|FATHER|FATHERS|MOTHER|MOTHERS|"
                    + "HUSBAND|HUSBANDS|SPOUSE|GUARDIAN|RELATIVE|RELATIVES|SON|DAUGHTER|WIFE|OF|TO|FOR|"
                    + "THE|AND|NO|KARNATAKA|MAHARASHTRA|DELHI|TAMIL|NADU|KERALA|TELANGANA|ANDHRA|PRADESH|"
                    + "GUJARAT|RAJASTHAN|BENGAL|PUNJAB|HARYANA|BIHAR|ODISHA|ASSAM|UTTAR|MADHYA|BENGALURU|"
                    + "BANGALORE|MUMBAI|CHENNAI|HYDERABAD|KOLKATA|PUNE)\\b"
    );

    private String extractNameFallback(String[] lines) {
        boolean isPassport = "Passport".equals(docName);
        String passportSurname = "";
        String passportGiven = "";

        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            if (TextUtils.isEmpty(raw) || isRelationLineFallback(raw)) continue;

            Matcher m = FALLBACK_NAME_LABEL_PATTERN.matcher(raw.trim());
            if (m.find()) {
                String candidate = "";
                String inline = m.group(1);
                if (!TextUtils.isEmpty(inline)) {
                    String cleaned = sanitizeNameFallback(inline);
                    if (isSafeFallbackName(cleaned, true)) {
                        candidate = cleaned;
                    }
                }
                if (TextUtils.isEmpty(candidate)) {
                    for (int j = i + 1; j < Math.min(lines.length, i + 4); j++) {
                        String nextRaw = lines[j];
                        if (TextUtils.isEmpty(nextRaw)) continue;
                        if (isRelationLineFallback(nextRaw) || PIN_CODE_PATTERN.matcher(nextRaw).find()) {
                            break;
                        }
                        String cleaned = sanitizeNameFallback(nextRaw);
                        if (isSafeFallbackName(cleaned, true)) {
                            candidate = cleaned;
                            break;
                        }
                    }
                }

                if (isPassport) {
                    String upper = raw.toUpperCase(Locale.ROOT);
                    if (upper.contains("SURNAME") && TextUtils.isEmpty(passportSurname)) {
                        passportSurname = candidate;
                        continue;
                    }
                    if (upper.contains("GIVEN") && TextUtils.isEmpty(passportGiven)) {
                        passportGiven = candidate;
                        continue;
                    }
                }
                if (!TextUtils.isEmpty(candidate)) {
                    return candidate;
                }
            }
        }

        if (isPassport) {
            if (!TextUtils.isEmpty(passportGiven) && !TextUtils.isEmpty(passportSurname)) {
                return passportGiven + " " + passportSurname;
            }
            if (!TextUtils.isEmpty(passportGiven)) return passportGiven;
            if (!TextUtils.isEmpty(passportSurname)) return passportSurname;
        }

        for (int i = 1; i < lines.length; i++) {
            if (isRelationLineFallback(lines[i])) {
                for (int back = 1; back <= 3 && (i - back) >= 0; back++) {
                    String raw = lines[i - back];
                    if (isRelationLineFallback(raw) || hasNonNameAnchorFallback(raw)) continue;
                    String cand = sanitizeNameFallback(raw);
                    if (isSafeFallbackName(cand, false)) {
                        return cand;
                    }
                }
            }
        }

        int dobIdx = -1;
        for (int i = 0; i < lines.length; i++) {
            String upper = lines[i].toUpperCase(Locale.ROOT);
            if (upper.contains("ISSUED") || upper.contains("DOWNLOAD")
                    || upper.contains("VALID") || upper.contains("EXPIR")
                    || upper.contains("PRINT")) {
                continue;
            }
            if (FALLBACK_DOB_ANCHOR_PATTERN.matcher(lines[i]).find()) {
                dobIdx = i;
                break;
            }
        }
        if (dobIdx > 0) {
            if ("PAN Card".equals(docName)) {
                for (int i = Math.max(0, dobIdx - 5); i < dobIdx; i++) {
                    if (isRelationLineFallback(lines[i]) || hasNonNameAnchorFallback(lines[i])) continue;
                    String cand = sanitizeNameFallback(lines[i]);
                    if (isSafeFallbackName(cand, false)) {
                        return cand;
                    }
                }
            } else {
                for (int i = dobIdx - 1; i >= Math.max(0, dobIdx - 6); i--) {
                    if (isRelationLineFallback(lines[i]) || hasNonNameAnchorFallback(lines[i])) continue;
                    String cand = sanitizeNameFallback(lines[i]);
                    if (isSafeFallbackName(cand, false)) {
                        return cand;
                    }
                }
            }
        }

        for (String raw : lines) {
            if (isRelationLineFallback(raw) || hasNonNameAnchorFallback(raw)) continue;
            String cand = sanitizeNameFallback(raw);
            if (isSafeFallbackName(cand, false)) {
                if (!TextUtils.isEmpty(extractedAddress)
                        && !"Not Detected".equals(extractedAddress)
                        && extractedAddress.toUpperCase(Locale.ROOT).contains(cand.toUpperCase(Locale.ROOT))) {
                    continue;
                }
                return cand;
            }
        }

        return "";
    }

    private String sanitizeNameFallback(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String s = raw.trim();

        s = s.replaceFirst("(?i)\\b(DOB|D\\.O\\.B|DATE\\s+OF\\s+BIRTH|YEAR\\s+OF\\s+BIRTH|YOB|GENDER|SEX|MALE|FEMALE|TRANSGENDER|S/O|D/O|W/O|C/O|S/D/W|S/W/D|ADDRESS|ADD\\s*:|BLOOD\\s*GROUP)\\b.*$", "");
        s = s.replaceFirst("\\s*\\b\\d{2}[-/.]\\d{2}[-/.]\\d{4}\\b.*$", "");

        s = s.replaceFirst("(?i)^(?:\\d+[.)\\-]\\s*)?(?:(?:HOLDER'?S?|ELECTOR'?S?|FULL|CARDHOLDER'?S?|GIVEN|APPLICANT'?S?)?\\s*NAME(?:\\(S\\)|S)?|SURNAME)(?:\\s+OF\\s+(?:THE\\s+)?(?:HOLDER|APPLICANT|ELECTOR|CARDHOLDER))?\\s*[:\\-=|]?\\s*", "");
        s = s.replaceFirst("(?i)^TO\\s*[:,]\\s*", "");

        if (s.contains("/") || s.contains("|") || s.contains(";")) {
            String[] parts = s.split("[/|;]");
            String best = "";
            for (String part : parts) {
                String cleanedPart = part.replaceAll("[^A-Za-z.'\\-\\s]", " ")
                        .replaceAll("\\s+", " ")
                        .trim();
                if (cleanedPart.replaceAll("[^A-Za-z]", "").length()
                        > best.replaceAll("[^A-Za-z]", "").length()) {
                    best = cleanedPart;
                }
            }
            s = best;
        }

        s = s.replace(',', ' ').replace('_', ' ');
        return s.replaceAll("^[^A-Za-z]+", "")
                .replaceAll("[^A-Za-z.]+$", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private boolean isRelationLineFallback(String raw) {
        if (TextUtils.isEmpty(raw)) return false;
        String upper = raw.toUpperCase(Locale.ROOT);
        return upper.contains("FATHER")
                || upper.contains("MOTHER")
                || upper.contains("HUSBAND")
                || upper.contains("SPOUSE")
                || upper.contains("RELATIVE")
                || upper.contains("GUARDIAN")
                || upper.contains("SON/DAUGHTER")
                || upper.contains("S/D/W")
                || upper.contains("S/W/D")
                || upper.contains("W/D/S")
                || FALLBACK_RELATION_LINE_PATTERN.matcher(upper).find();
    }

    private boolean hasNonNameAnchorFallback(String raw) {
        if (TextUtils.isEmpty(raw)) return true;
        String upper = raw.toUpperCase(Locale.ROOT);
        if (upper.contains("DOB") || upper.contains("D.O.B") || upper.contains("BIRTH")
                || upper.contains("YOB") || upper.contains("ADDRESS")
                || upper.contains("ENROLMENT") || upper.contains("ENROLLMENT")
                || upper.contains("VALID") || upper.contains("EXPIR")
                || upper.contains("ISSUE") || upper.contains("DOWNLOAD")
                || upper.contains("SIGN") || upper.contains("HELP@")
                || upper.contains("WWW.")) {
            return true;
        }
        if (PIN_CODE_PATTERN.matcher(raw).find() || FALLBACK_LONG_DIGITS_PATTERN.matcher(raw).find()) {
            return true;
        }
        return !TextUtils.isEmpty(unmaskedDocNumber)
                && raw.replaceAll("\\s+", "").contains(unmaskedDocNumber);
    }

    private boolean isSafeFallbackName(String candidate, boolean allowShort) {
        if (TextUtils.isEmpty(candidate) || candidate.length() > 50) return false;
        if (candidate.matches(".*\\d.*")) return false;
        if (!candidate.matches("[A-Za-z][A-Za-z.'\\-\\s]*")) return false;
        int letterCount = candidate.replaceAll("[^A-Za-z]", "").length();
        if (letterCount < (allowShort ? 2 : 3)) return false;
        if (!allowShort && isShortAllLowerNoise(candidate)) return false;

        String upper = candidate.toUpperCase(Locale.ROOT).replace("'", "");
        if (FALLBACK_BLOCKED_WORDS_PATTERN.matcher(upper).find()) {
            return false;
        }
        return !upper.equals("ID") && !upper.equals("NA") && !upper.equals("NONE");
    }

    private boolean hasPinCode(String line) {
        return !TextUtils.isEmpty(line) && PIN_CODE_PATTERN.matcher(line).find();
    }

    private String cleanPersonName(String rawLine) {
        if (TextUtils.isEmpty(rawLine)) return "";
        return rawLine.replaceAll("^[^A-Za-z]+", "")
                .replaceAll("[^A-Za-z\\s\\.\\-\\']+$", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private boolean isValidPersonName(String candidate, boolean isAadhaar) {
        if (TextUtils.isEmpty(candidate) || candidate.length() < 3 || candidate.length() > 45) {
            return false;
        }
        if (candidate.matches(".*\\d.*")) return false;
        if (!candidate.matches("[A-Za-z\\s\\.\\-\\']+")) return false;
        if (candidate.replaceAll("[^A-Za-z]", "").length() < 3) return false;
        return isAadhaar ? !isAadhaarBoilerplate(candidate) : !isDlHeaderLine(candidate);
    }

    private String extractAddressByPinAnchor(String[] lines, boolean isAadhaar) {
        for (int i = 0; i < lines.length; i++) {
            String cleanPinLine = lines[i].trim();
            String upperPinLine = cleanPinLine.toUpperCase(Locale.ROOT);
            if (cleanPinLine.replaceAll("\\s+", "").matches("\\d{12,}")) continue;
            if (upperPinLine.contains("ENROLMENT") || upperPinLine.contains("ENROLLMENT")
                    || upperPinLine.contains("VID") || upperPinLine.contains("HELP@")
                    || upperPinLine.contains("WWW.") || DL_NUMBER_PATTERN.matcher(upperPinLine).find()) {
                continue;
            }
            if (hasPinCode(cleanPinLine)) {
                List<String> addrLines = new ArrayList<>();
                int start = Math.max(0, i - 3);
                for (int j = start; j <= i; j++) {
                    String part = lines[j].trim();
                    if (TextUtils.isEmpty(part)) continue;
                    if (!TextUtils.isEmpty(extractedName) && part.equalsIgnoreCase(extractedName)) continue;
                    if (part.replaceAll("\\s+", "").matches("\\d{12,}")) continue;
                    String upperPart = part.toUpperCase(Locale.ROOT);
                    if (upperPart.contains("DOB") || upperPart.contains("BIRTH")) continue;
                    if (part.matches("(?i)^\\s*(MALE|FEMALE|TRANSGENDER)\\s*$")) continue;
                    boolean isPinLine = (j == i) && hasPinCode(part);
                    if (!isPinLine && (isAadhaar ? isAadhaarBoilerplate(part) : isDlHeaderLine(part))) continue;
                    addrLines.add(part);
                }
                String joined = cleanAddressString(TextUtils.join(", ", addrLines));
                if (joined.length() >= 6) {
                    return joined;
                }
            }
        }
        return "";
    }

    private String cleanAddressString(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        return raw.replaceAll("\\s*,\\s*", ", ")
                .replaceAll("(,\\s*)+", ", ")
                .replaceAll("^[,\\s]+|[,\\s]+$", "")
                .trim();
    }

    private boolean isAadhaarBoilerplate(String line) {
        String upper = line.toUpperCase(Locale.ROOT);
        return upper.contains("GOVERNMENT") || upper.contains("INDIA") || upper.contains("UNIQUE")
                || upper.contains("IDENTIFICATION") || upper.contains("AUTHORITY") || upper.contains("UIDAI")
                || upper.contains("AADHAAR") || upper.contains("AADHAR") || upper.equals("MALE")
                || upper.equals("FEMALE") || upper.equals("TRANSGENDER") || upper.contains("DOB")
                || upper.contains("YEAR OF BIRTH") || upper.contains("YOB") || upper.equals("ADDRESS")
                || upper.equals("TO") || upper.contains("HELP") || upper.contains("ENROLMENT")
                || upper.contains("ENROLLMENT") || upper.contains("ISSUED") || upper.contains("DOWNLOAD")
                || upper.contains("VID") || upper.contains("MERA") || upper.contains("PEHCHAN")
                || upper.contains("INFORMATION") || upper.contains("PROOF OF IDENTITY");
    }

    private boolean isDlHeaderLine(String line) {
        String upper = line.toUpperCase(Locale.ROOT);
        return upper.contains("INDIAN") || upper.contains("UNION") || upper.contains("DRIVING")
                || upper.contains("LICENCE") || upper.contains("LICENSE") || upper.contains("FORM")
                || upper.contains("STATE") || upper.contains("GOVERNMENT") || upper.contains("GOVT")
                || upper.contains("ISSUED") || upper.contains("TRANSPORT") || upper.contains("AUTHORITY")
                || upper.contains("AUTHORISATION") || upper.contains("LICENSING") || upper.contains("MOTOR")
                || upper.contains("VEHICLES") || upper.contains("VALID") || upper.contains("TILL")
                || upper.contains("ISSUE") || upper.contains("DOB") || upper.contains("BIRTH")
                || upper.contains("BLOOD") || upper.contains("GROUP") || upper.contains("ORGAN")
                || upper.contains("DONOR") || upper.contains("SIGN") || upper.contains("HOLDER")
                || upper.contains("CARD") || upper.contains("BADGE") || upper.contains("COV")
                || upper.contains("CLASS") || upper.contains("LMV") || upper.contains("MCWG")
                || upper.contains("MCWOG") || upper.contains("NON-TRANSPORT") || upper.contains("SON")
                || upper.contains("DAUGHTER") || upper.contains("WIFE") || upper.contains("S/D/W")
                || upper.contains("S/W/D") || upper.startsWith("S/O") || upper.startsWith("D/O")
                || upper.startsWith("W/O") || upper.equals("ADDRESS") || upper.contains("PERMANENT")
                || upper.contains("PRESENT") || upper.contains("EMERGENCY") || upper.contains("KARNATAKA")
                || upper.contains("MAHARASHTRA") || upper.contains("DELHI") || upper.contains("TAMIL")
                || upper.contains("KERALA") || upper.contains("TELANGANA") || upper.contains("ANDHRA")
                || upper.contains("GUJARAT") || upper.contains("RAJASTHAN") || upper.contains("REPUBLIC")
                || upper.contains("INDIA");
    }

    private void updateUIFields() {
        if (tvOcrName != null) tvOcrName.setText(extractedName);
        if (tvOcrDob != null) tvOcrDob.setText(extractedDob);
        if (tvOcrNumber != null) tvOcrNumber.setText(extractedDocNumber);
        if (tvOcrAddress != null) tvOcrAddress.setText(extractedAddress);
        if (tvRawOcrText != null) {
            String safeRaw = maskSensitiveDigitsForDisplay(rawOcrText);
            tvRawOcrText.setText(TextUtils.isEmpty(safeRaw) ? "No text recognized by OCR engines." : safeRaw);
        }

        if (layoutDynamicFields != null) {
            layoutDynamicFields.removeAllViews();
            String cleanExtra = VerificationExplainer.stripJsonFromExtras(extraFieldsText);
            if (!TextUtils.isEmpty(cleanExtra)) {
                TextView tvExtra = new TextView(this);
                tvExtra.setText(cleanExtra);
                tvExtra.setTextColor(getResources().getColor(R.color.text_primary, null));
                tvExtra.setTextSize(13.5f);
                layoutDynamicFields.addView(tvExtra);
                layoutDynamicFields.setVisibility(View.VISIBLE);
            } else {
                layoutDynamicFields.setVisibility(View.GONE);
            }
        }
    }

    private void saveResultsToDatabase() {
        if (activeUserId <= 0) return;

        String verificationStatusForDb;
        if (lastValidationResult != null) {
            if ("ACCEPTED".equalsIgnoreCase(lastValidationResult.status)) {
                verificationStatusForDb = "ACCEPTED";
            } else if ("NEEDS_MANUAL_REVIEW".equalsIgnoreCase(lastValidationResult.status)) {
                verificationStatusForDb = "NEEDS_MANUAL_REVIEW (" + lastValidationResult.reason + ")";
            } else {
                verificationStatusForDb = "REJECTED (" + lastValidationResult.reason + ")";
            }
        } else {
            verificationStatusForDb = "REJECTED (Verification Failed)";
        }

        String resolvedType = (lastValidationResult != null
                && !"Unknown Document".equalsIgnoreCase(lastValidationResult.detectedDocType))
                ? lastValidationResult.detectedDocType
                : docName;

        if (documentId == -1) {
            String now = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(new Date());
            String sessionId = getIntent().getStringExtra("SESSION_ID");
            String format = isPdfUri(imageUri) ? "PDF" : "IMAGE";
            documentId = databaseHelper.saveDocumentRecord(
                    activeUserId,
                    sessionId != null ? sessionId : "OCR_SESSION_" + System.currentTimeMillis(),
                    resolvedType,
                    imageUri != null ? imageUri.toString() : "",
                    format,
                    now,
                    "UPLOADED",
                    verificationStatusForDb
            );
        } else {
            databaseHelper.updateDocumentVerificationStatus(
                    documentId, activeUserId, resolvedType, verificationStatusForDb);
        }

        String ocrStatus = TextUtils.isEmpty(rawOcrText.trim()) ? "Failed" : "Success";
        String cleanExisting = VerificationExplainer.stripJsonFromExtras(extraFieldsText);
        StringBuilder extras = new StringBuilder();
        extras.append("Document Category: ").append(resolvedType)
                .append(" | Status: ").append(confidenceStatus);

        if (lastForgeryResult != null) {
            extras.append(" | AI: ")
                    .append(lastForgeryResult.success
                            ? lastForgeryResult.riskLevel + " - " + lastForgeryResult.message
                            : "Skipped (" + lastForgeryResult.message + ")");
        } else if (!TextUtils.isEmpty(cleanExisting) && cleanExisting.contains("| AI:")) {
            int start = cleanExisting.indexOf("| AI:");
            int end = cleanExisting.indexOf("| Tamper:", start);
            extras.append(" ").append((end > start
                    ? cleanExisting.substring(start, end)
                    : cleanExisting.substring(start)).trim());
        }

        if (lastTamperResult != null) {
            extras.append(" | Tamper: ")
                    .append(lastTamperResult.riskLevel).append(" - ").append(lastTamperResult.message);
        } else if (!TextUtils.isEmpty(cleanExisting) && cleanExisting.contains("| Tamper:")) {
            extras.append(" ").append(cleanExisting.substring(cleanExisting.indexOf("| Tamper:")).trim());
        }

        extraFieldsText = extras.toString();
        String extrasForDb = VerificationExplainer.attachJsonToExtras(
                extraFieldsText,
                lastExplanation != null ? lastExplanation.toJsonString() : ""
        );

        String maskedRawForDb = maskSensitiveDigitsForDisplay(rawOcrText);
        databaseHelper.saveOcrResult(
                documentId,
                maskedRawForDb,
                extractedName,
                extractedDob,
                extractedDocNumber,
                extractedAddress,
                extrasForDb,
                ocrStatus
        );
    }

    private void showEditDialog() {
        final String previousDocNumber = extractedDocNumber != null ? extractedDocNumber.trim() : "";

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Edit Extracted Details (" + docName + ")");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = 40;
        layout.setPadding(padding, padding, padding, padding);

        final EditText etName = new EditText(this);
        etName.setHint("Full Name");
        etName.setText(extractedName);
        layout.addView(etName);

        final EditText etDob = new EditText(this);
        etDob.setHint("Date of Birth / Details");
        etDob.setText(extractedDob);
        layout.addView(etDob);

        final EditText etNumber = new EditText(this);
        etNumber.setHint("Document Number");
        etNumber.setText(extractedDocNumber);
        layout.addView(etNumber);

        final EditText etAddress = new EditText(this);
        etAddress.setHint("Address / Extra Info");
        etAddress.setText(extractedAddress);
        layout.addView(etAddress);

        builder.setView(layout);

        builder.setPositiveButton("Save", (dialog, which) -> {
            extractedName = etName.getText().toString().trim();
            extractedDob = etDob.getText().toString().trim();
            String updatedDocNumber = etNumber.getText().toString().trim();
            extractedAddress = etAddress.getText().toString().trim();

            if (!updatedDocNumber.equalsIgnoreCase(previousDocNumber)) {
                manuallyEditedDocNumber = true;
                if (!updatedDocNumber.toUpperCase(Locale.ROOT).contains("XXXX")) {
                    unmaskedDocNumber = updatedDocNumber;
                }
            }
            extractedDocNumber = updatedDocNumber;

            evaluateQrOcrMismatch();
            runGovernmentValidation();
            updateUIFields();
            saveResultsToDatabase();
            Toast.makeText(this, "Details updated & re-validated", Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ioExecutor != null && !ioExecutor.isShutdown()) {
            ioExecutor.shutdownNow();
        }
        if (ocrManager != null) {
            ocrManager.release();
        }
    }
}