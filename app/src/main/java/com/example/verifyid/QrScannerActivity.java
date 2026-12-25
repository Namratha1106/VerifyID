package com.example.verifyid;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import com.google.mlkit.vision.common.InputImage;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.InvertedLuminanceSource;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.StringReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;

public class QrScannerActivity extends AppCompatActivity {

    private static final int MAX_QR_BITMAP_DIM = 2000;
    private static final int MAX_IMAGE_DIM = 2200;
    private static final int MAX_INFLATED_BYTES = 128 * 1024;
    private static final int UIDAI_RSA_SIGNATURE_BYTES = 256;
    private static final long ML_KIT_BARCODE_TIMEOUT_SECONDS = 10L;
    private static final String UIDAI_CERT_ASSET_PATH = "uidai_public_cert.cer";

    private TextView tvScanHint;
    private TextView tvQrFormatBadge;
    private TextView tvExtractedQrContent;
    private Button btnCopyQrData;

    private SessionManager sessionManager;
    private DatabaseHelper databaseHelper;
    private long activeUserId = -1L;

    private GmsBarcodeScanner googleCodeScanner;
    private BarcodeScanner galleryMlKitScanner;
    private ExecutorService bgExecutor;

    private String extractedRawData = "";
    private long savedDocumentId = -1;
    private String savedDocType = "Identity Document";
    private String savedSessionId = "";
    private boolean lastQrVerified = false;
    private boolean lastQrCryptoVerified = false;
    private String lastQrRawPayload = "";

    private Uri cameraCaptureUri = null;
    private String pendingDlNumber = "";
    private String pendingDlDob = "";
    private String pendingRawPayload = "";

    private ActivityResultLauncher<String[]> galleryOrPdfLauncher;
    private ActivityResultLauncher<String> frontCardGalleryLauncher;
    private ActivityResultLauncher<Uri> frontCardCameraLauncher;

    private static class SecureQrData {
        String maskedId = "Not Detected";
        String name = "Not Detected";
        String dob = "Not Detected";
        String gender = "";
        String address = "Not Detected";
        String refId = "";
        boolean cryptoVerified = false;
        String formattedDisplay = "";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_qr_scanner);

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
        bgExecutor = Executors.newSingleThreadExecutor();

        View container = findViewById(R.id.qrScannerContainer);
        if (container != null) {
            ViewCompat.setOnApplyWindowInsetsListener(container, (v, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(0, bars.top, 0, bars.bottom);
                return insets;
            });
        }

        tvScanHint = findViewById(R.id.tvScanHint);
        tvQrFormatBadge = findViewById(R.id.tvQrFormatBadge);
        tvExtractedQrContent = findViewById(R.id.tvExtractedQrContent);
        btnCopyQrData = findViewById(R.id.btnCopyQrData);

        Button btnCaptureScan = findViewById(R.id.btnCaptureScan);
        Button btnPickQrImage = findViewById(R.id.btnPickQrImage);
        Button btnRescanQr = findViewById(R.id.btnRescanQr);
        Button btnToggleTorch = findViewById(R.id.btnToggleTorch);
        ImageView ivBackQr = findViewById(R.id.ivBackQr);

        if (btnToggleTorch != null) btnToggleTorch.setVisibility(View.GONE);
        if (btnCaptureScan != null) btnCaptureScan.setText("Open Google QR Scanner");
        if (btnPickQrImage != null) btnPickQrImage.setText("Pick Image / e-PDF");
        if (ivBackQr != null) ivBackQr.setOnClickListener(v -> finish());

        GmsBarcodeScannerOptions gmsOptions = new GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                .enableAutoZoom()
                .build();
        googleCodeScanner = GmsBarcodeScanning.getClient(this, gmsOptions);

        galleryMlKitScanner = BarcodeScanning.getClient(
                new BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                        .build()
        );

        galleryOrPdfLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) scanGalleryFile(uri);
                }
        );

        frontCardGalleryLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null) {
                        forwardImageToOcrAnalysis("Driving Licence", uri,
                                pendingDlNumber, pendingDlDob, "", "", pendingRawPayload, false);
                    }
                }
        );

        frontCardCameraLauncher = registerForActivityResult(
                new ActivityResultContracts.TakePicture(),
                success -> {
                    if (success && cameraCaptureUri != null) {
                        forwardImageToOcrAnalysis("Driving Licence", cameraCaptureUri,
                                pendingDlNumber, pendingDlDob, "", "", pendingRawPayload, false);
                    }
                }
        );

        if (btnCaptureScan != null) btnCaptureScan.setOnClickListener(v -> launchGoogleScanner());
        if (btnRescanQr != null) btnRescanQr.setOnClickListener(v -> launchGoogleScanner());
        if (btnPickQrImage != null) {
            btnPickQrImage.setOnClickListener(v ->
                    galleryOrPdfLauncher.launch(new String[]{"image/*", "application/pdf"}));
        }

        if (btnCopyQrData != null) {
            btnCopyQrData.setText("Continue to Verification →");
            btnCopyQrData.setOnClickListener(v -> {
                if (savedDocumentId != -1) {
                    launchNextVerificationStep();
                } else if (!TextUtils.isEmpty(extractedRawData)) {
                    processAndForwardQr(extractedRawData, "QR / Barcode", null);
                }
            });
        }

        launchGoogleScanner();
    }

    private void launchGoogleScanner() {
        tvQrFormatBadge.setText("Opening Google Scanner...");
        tvScanHint.setText("Scan physical card QR or e-QR on screen, or pick Image / e-PDF");

        googleCodeScanner.startScan()
                .addOnSuccessListener(barcode -> {
                    String payload = extractPayload(barcode);
                    if (!TextUtils.isEmpty(payload)) {
                        processAndForwardQr(payload, "QR / Barcode", null);
                    } else {
                        tvQrFormatBadge.setText("Empty Barcode Data");
                        tvExtractedQrContent.setText("A code was detected, but it contained no readable text.");
                    }
                })
                .addOnCanceledListener(() -> {
                    tvQrFormatBadge.setText("Scanner Closed");
                    tvScanHint.setText("Tap 'Open Google QR Scanner' to scan again, or pick Image / e-PDF.");
                })
                .addOnFailureListener(e -> {
                    tvQrFormatBadge.setText("Google Scanner Error");
                    tvExtractedQrContent.setText(
                            "Could not start Google Code Scanner:\n" + e.getMessage() +
                                    "\n\nYou can also pick an e-Aadhaar / e-DL screenshot or PDF using 'Pick Image / e-PDF'."
                    );
                });
    }

    private void scanGalleryFile(Uri uri) {
        tvQrFormatBadge.setText("Scanning e-Document / Image...");
        String mime = getContentResolver().getType(uri);
        boolean isPdf = (mime != null && mime.contains("pdf"))
                || uri.toString().toLowerCase(Locale.ROOT).endsWith(".pdf");

        if (isPdf) {
            scanPdfForQr(uri);
        } else {
            scanImageBitmapForQr(uri);
        }
    }

    private void scanPdfForQr(Uri pdfUri) {
        if (bgExecutor == null || bgExecutor.isShutdown()) return;
        bgExecutor.execute(() -> {
            PdfRenderer renderer = null;
            String foundPayload = null;
            int foundPage = -1;
            String errorMsg = null;

            try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(pdfUri, "r")) {
                if (pfd == null) {
                    errorMsg = "Could not open PDF file.";
                } else {
                    renderer = new PdfRenderer(pfd);
                    int pageCount = renderer.getPageCount();
                    if (pageCount == 0) {
                        errorMsg = "PDF document has no pages.";
                    } else {
                        for (int i = 0; i < pageCount; i++) {
                            if (Thread.currentThread().isInterrupted()) {
                                return;
                            }
                            Bitmap rawPage = null;
                            Bitmap padded = null;
                            PdfRenderer.Page page = null;
                            try {
                                page = renderer.openPage(i);
                                float maxSide = Math.max(page.getWidth(), page.getHeight());
                                float scale = Math.min(3.0f, MAX_QR_BITMAP_DIM / Math.max(1f, maxSide));
                                int targetW = Math.max(1, Math.round(page.getWidth() * scale));
                                int targetH = Math.max(1, Math.round(page.getHeight() * scale));

                                rawPage = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
                                Canvas canvas = new Canvas(rawPage);
                                canvas.drawColor(Color.WHITE);
                                page.render(rawPage, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                            } finally {
                                if (page != null) {
                                    page.close();
                                }
                            }

                            try {
                                padded = addQuietZoneBorder(rawPage, 48);
                                if (padded != rawPage && rawPage != null && !rawPage.isRecycled()) {
                                    rawPage.recycle();
                                    rawPage = null;
                                }
                                String decoded = decodeBitmapSync(padded);
                                if (!TextUtils.isEmpty(decoded)) {
                                    foundPayload = decoded;
                                    foundPage = i + 1;
                                    break;
                                }
                            } finally {
                                if (rawPage != null && !rawPage.isRecycled()) rawPage.recycle();
                                if (padded != null && !padded.isRecycled()) padded.recycle();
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

            final String payloadResult = foundPayload;
            final int pageResult = foundPage;
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalError != null) {
                    tvQrFormatBadge.setText("PDF Scan Error");
                    tvExtractedQrContent.setText("Failed to read PDF: " + finalError);
                } else if (!TextUtils.isEmpty(payloadResult)) {
                    processAndForwardQr(payloadResult,
                            "e-Document PDF QR (Page " + pageResult + ")", pdfUri);
                } else {
                    showNoQrFoundMessage();
                }
            });
        });
    }

    private void scanImageBitmapForQr(Uri uri) {
        if (bgExecutor == null || bgExecutor.isShutdown()) return;
        bgExecutor.execute(() -> {
            Bitmap original = null;
            Bitmap scaled = null;
            Bitmap padded = null;
            String decoded = null;
            String errorMsg = null;

            try {
                original = decodeSampledBitmap(uri, MAX_IMAGE_DIM);
                if (original == null) {
                    errorMsg = "Could not decode image.";
                } else {
                    scaled = original;
                    int minSide = Math.min(original.getWidth(), original.getHeight());
                    int maxSide = Math.max(original.getWidth(), original.getHeight());
                    if (minSide < 600) {
                        float scale = Math.min(900f / Math.max(1, minSide),
                                (float) MAX_IMAGE_DIM / Math.max(1, maxSide));
                        if (scale > 1.05f) {
                            scaled = Bitmap.createScaledBitmap(
                                    original,
                                    Math.max(1, Math.round(original.getWidth() * scale)),
                                    Math.max(1, Math.round(original.getHeight() * scale)),
                                    false
                            );
                            if (scaled != original && !original.isRecycled()) {
                                original.recycle();
                                original = null;
                            }
                        }
                    }

                    padded = addQuietZoneBorder(scaled, 48);
                    if (padded != scaled && scaled != null && !scaled.isRecycled()) {
                        scaled.recycle();
                        scaled = null;
                    }
                    decoded = decodeBitmapSync(padded);
                }
            } catch (Exception e) {
                errorMsg = e.getMessage();
            } finally {
                if (original != null && !original.isRecycled()) original.recycle();
                if (scaled != null && !scaled.isRecycled()) scaled.recycle();
                if (padded != null && !padded.isRecycled()) padded.recycle();
            }

            final String payloadResult = decoded;
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalError != null) {
                    tvQrFormatBadge.setText("Image Load Error");
                    tvExtractedQrContent.setText("Failed to open image: " + finalError);
                } else if (!TextUtils.isEmpty(payloadResult)) {
                    processAndForwardQr(payloadResult, "e-QR Image", uri);
                } else {
                    showNoQrFoundMessage();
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
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sampleSize = 1;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxSide / sampleSize > maxDim) {
                sampleSize *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                return BitmapFactory.decodeStream(is, null, opts);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap addQuietZoneBorder(Bitmap src, int borderPx) {
        Bitmap output = Bitmap.createBitmap(
                src.getWidth() + borderPx * 2,
                src.getHeight() + borderPx * 2,
                Bitmap.Config.ARGB_8888
        );
        Canvas canvas = new Canvas(output);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(src, borderPx, borderPx, null);
        return output;
    }

    private String decodeBitmapSync(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return "";

        // 1. ML Kit barcode scan (bounded wait)
        try {
            InputImage inputImage = InputImage.fromBitmap(bitmap, 0);
            List<Barcode> barcodes = Tasks.await(
                    galleryMlKitScanner.process(inputImage),
                    ML_KIT_BARCODE_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS
            );
            if (barcodes != null) {
                for (Barcode b : barcodes) {
                    String payload = extractPayload(b);
                    if (!TextUtils.isEmpty(payload)) {
                        return payload;
                    }
                }
            }
        } catch (Exception ignored) {
        }

        // 2. ZXing multi-pass fallback
        return runZxingMultiPassFallbackSync(bitmap);
    }

    private String runZxingMultiPassFallbackSync(Bitmap bmp) {
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int[] pixels = new int[w * h];
            bmp.getPixels(pixels, 0, w, 0, 0, w, h);

            LuminanceSource source = new RGBLuminanceSource(w, h, pixels);
            MultiFormatReader reader = new MultiFormatReader();

            // Pass 1: QR-focused TRY_HARDER
            Map<DecodeHintType, Object> qrHints = new EnumMap<>(DecodeHintType.class);
            qrHints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            qrHints.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.QR_CODE));
            qrHints.put(DecodeHintType.CHARACTER_SET, "ISO-8859-1");

            try {
                Result res = reader.decode(new BinaryBitmap(new HybridBinarizer(source)), qrHints);
                if (res != null && !TextUtils.isEmpty(res.getText())) {
                    return res.getText();
                }
            } catch (Exception ignored) {
            }

            // Pass 2: Inverted luminance (dark-mode screenshots)
            try {
                Result invRes = reader.decode(
                        new BinaryBitmap(new HybridBinarizer(new InvertedLuminanceSource(source))), qrHints);
                if (invRes != null && !TextUtils.isEmpty(invRes.getText())) {
                    return invRes.getText();
                }
            } catch (Exception ignored) {
            }

            // Pass 3: All formats fallback
            Map<DecodeHintType, Object> allHints = new EnumMap<>(DecodeHintType.class);
            allHints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            allHints.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.allOf(BarcodeFormat.class));
            Result anyRes = reader.decode(new BinaryBitmap(new HybridBinarizer(source)), allHints);
            if (anyRes != null && !TextUtils.isEmpty(anyRes.getText())) {
                return anyRes.getText();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void showNoQrFoundMessage() {
        tvQrFormatBadge.setText("No Readable QR Found");
        tvExtractedQrContent.setText(
                "Could not decode QR from this file.\n\n" +
                        "Tip: For e-Aadhaar or e-DL, upload the original downloaded PDF or a clear, un-glared screenshot of the QR code."
        );
    }

    private String extractPayload(Barcode barcode) {
        if (barcode == null) return "";
        String val = barcode.getRawValue();
        if (TextUtils.isEmpty(val)) val = barcode.getDisplayValue();
        if (TextUtils.isEmpty(val) && barcode.getRawBytes() != null) {
            val = new String(barcode.getRawBytes(), StandardCharsets.ISO_8859_1);
        }
        return val == null ? "" : val;
    }

    private void processAndForwardQr(String rawPayload, String sourceLabel, Uri sourceImageUri) {
        extractedRawData = rawPayload;
        String trimmed = rawPayload.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);

        // Structured path for e-Aadhaar / mAadhaar Secure Numeric QR (Bug #3 fix)
        if (trimmed.matches("[0-9]{100,}")) {
            SecureQrData secureQr = parseSecureAadhaarQr(trimmed);
            if (secureQr != null) {
                tvQrFormatBadge.setText(secureQr.cryptoVerified
                        ? "✓ " + sourceLabel + " (RSA Verified)"
                        : "✓ " + sourceLabel + " Decoded (Unverified Signature)");
                tvExtractedQrContent.setText(secureQr.formattedDisplay);
                if (btnCopyQrData != null) {
                    btnCopyQrData.setEnabled(true);
                    btnCopyQrData.setText("Continue to Verification →");
                }
                if (sourceImageUri != null && "Not Detected".equals(secureQr.name)) {
                    forwardImageToOcrAnalysis("Aadhaar Card", sourceImageUri,
                            secureQr.maskedId, secureQr.dob, secureQr.name, secureQr.address,
                            trimmed, secureQr.cryptoVerified);
                    return;
                }
                saveQrOnlyAndLaunch("Aadhaar Card", secureQr.formattedDisplay,
                        secureQr.name, secureQr.dob, secureQr.maskedId, secureQr.address,
                        trimmed, sourceLabel, true, secureQr.cryptoVerified);
                return;
            }
        }

        String formattedDisplay = formatPayload(trimmed);

        tvQrFormatBadge.setText("✓ " + sourceLabel + " Decoded");
        tvExtractedQrContent.setText(formattedDisplay);
        if (btnCopyQrData != null) {
            btnCopyQrData.setEnabled(true);
            btnCopyQrData.setText("Continue to Verification →");
        }

        String detectedType = "Identity Document";
        String extractedNumber = "Not Detected";
        String extractedName = "Not Detected";
        String extractedDob = "Not Detected";
        String extractedAddress = "Not Detected";
        boolean isQrStructurallyValid = false;

        // 1. Official Sarathi Parivahan URL e-QR / Physical QR
        if (upper.contains("PARIVAHAN.GOV.IN") || upper.contains("SARATHI") || upper.contains("DLQRESULT")) {
            detectedType = "Driving Licence";
            String[] sarathiData = parseSarathiUrlPayload(trimmed);
            if (!TextUtils.isEmpty(sarathiData[0])) extractedNumber = sarathiData[0];
            if (!TextUtils.isEmpty(sarathiData[1])) extractedDob = sarathiData[1];

            if (sourceImageUri != null) {
                forwardImageToOcrAnalysis(detectedType, sourceImageUri,
                        extractedNumber, extractedDob, "", "", trimmed, false);
                return;
            } else {
                pendingDlNumber = extractedNumber;
                pendingDlDob = extractedDob;
                pendingRawPayload = trimmed;
                promptForFrontCardPhoto(formattedDisplay);
                return;
            }
        } else if (DocumentValidator.isSarathiEncryptedDlQr(trimmed)) {
            detectedType = "Driving Licence";
            if (sourceImageUri != null) {
                forwardImageToOcrAnalysis(detectedType, sourceImageUri, "", "", "", "", trimmed, false);
                return;
            } else {
                pendingDlNumber = "";
                pendingDlDob = "";
                pendingRawPayload = trimmed;
                promptForFrontCardPhoto(formattedDisplay);
                return;
            }
        }

        // 2. DigiLocker JWT (eyJ...) or JSON e-QR payload
        if ((trimmed.startsWith("eyJ") && trimmed.split("\\.").length >= 2)
                || (trimmed.startsWith("{") && trimmed.endsWith("}"))) {
            String[] jwtFields = extractFieldsFromDecodedText(formattedDisplay);
            detectedType = jwtFields[0];
            extractedName = jwtFields[1];
            extractedDob = jwtFields[2];
            extractedNumber = jwtFields[3];
            extractedAddress = jwtFields[4];
            isQrStructurallyValid = !"Not Detected".equals(extractedNumber);

            if (sourceImageUri != null
                    && ("Not Detected".equals(extractedName) || "Not Detected".equals(extractedAddress))) {
                forwardImageToOcrAnalysis(detectedType, sourceImageUri,
                        extractedNumber, extractedDob, extractedName, extractedAddress, trimmed, false);
                return;
            }
            saveQrOnlyAndLaunch(detectedType, formattedDisplay,
                    extractedName, extractedDob, extractedNumber, extractedAddress,
                    rawPayload, sourceLabel, isQrStructurallyValid, false);
            return;
        }

        // 3. Legacy Aadhaar XML QR, Driving Licence, PAN, or Voter ID
        Matcher dlMatcher = Pattern
                .compile("\\b([A-Z]{2}[\\s-]?[0-9]{2}[\\s-]?(19|20)[0-9]{2}[\\s-]?[0-9]{7})\\b")
                .matcher(upper);

        if (dlMatcher.find() || upper.contains("DRIVING") || upper.contains("DL NO")
                || upper.contains("DLNO") || upper.contains("LICENCE") || upper.contains("LICENSE")
                || upper.contains("COV")) {
            detectedType = "Driving Licence";
            if (dlMatcher.find(0)) {
                extractedNumber = dlMatcher.group(1).replaceAll("\\s+", "");
                isQrStructurallyValid = true;
            }
        } else if (upper.contains("PRINTLETTERBARCODEDATA")) {
            detectedType = "Aadhaar Card";
            Matcher uidMatcher = Pattern.compile("uid\\s*=\\s*[\"']([0-9Xx*\\s-]{12,})[\"']").matcher(trimmed);
            if (uidMatcher.find()) {
                String normUid = DocumentFormatRules.normalize(uidMatcher.group(1));
                if (normUid.length() >= 4) {
                    extractedNumber = "XXXX XXXX " + normUid.substring(normUid.length() - 4);
                    isQrStructurallyValid = DocumentFormatRules.isMaskedAadhaar(extractedNumber);
                }
            }
        } else if (upper.contains("INCOME TAX")
                || Pattern.compile("\\b[A-Z]{3}[PCHFATBLJG][A-Z][0-9]{4}[A-Z]\\b").matcher(upper).find()) {
            detectedType = "PAN Card";
            Matcher panMatcher = Pattern.compile("\\b[A-Z]{3}[PCHFATBLJG][A-Z][0-9]{4}[A-Z]\\b").matcher(upper);
            if (panMatcher.find()) {
                extractedNumber = panMatcher.group();
                isQrStructurallyValid = true;
            }
        } else if (upper.contains("ELECTION")
                || Pattern.compile("\\b[A-Z]{3}[0-9]{7}\\b").matcher(upper).find()) {
            detectedType = "Voter ID";
            Matcher epicMatcher = Pattern.compile("\\b[A-Z]{3}[0-9]{7}\\b").matcher(upper);
            if (epicMatcher.find()) {
                extractedNumber = epicMatcher.group();
                isQrStructurallyValid = true;
            }
        }

        StringBuilder addrParts = new StringBuilder();
        String[] lines = formattedDisplay.split("\\r?\\n");
        for (String line : lines) {
            String clean = line.replace("•", "").trim();
            String lineUpper = clean.toUpperCase(Locale.ROOT);
            if (lineUpper.startsWith("HTTP://") || lineUpper.startsWith("HTTPS://")) {
                continue;
            }

            String value = "";
            if (clean.contains(":")) {
                value = clean.substring(clean.indexOf(':') + 1).trim();
            } else if (clean.contains("=")) {
                value = clean.substring(clean.indexOf('=') + 1).replace("\"", "").trim();
            }

            if (!TextUtils.isEmpty(value)) {
                if ((lineUpper.startsWith("NAME") || lineUpper.startsWith("HOLDER"))
                        && "Not Detected".equals(extractedName)) {
                    extractedName = value;
                } else if ((lineUpper.contains("DOB") || lineUpper.contains("BIRTH") || lineUpper.startsWith("YOB"))
                        && "Not Detected".equals(extractedDob)) {
                    extractedDob = value;
                } else if (lineUpper.startsWith("ADDRESS") || lineUpper.startsWith("CARE OF") || lineUpper.startsWith("CO:")
                        || lineUpper.startsWith("HOUSE") || lineUpper.startsWith("STREET") || lineUpper.startsWith("LOC")
                        || lineUpper.startsWith("VTC") || lineUpper.startsWith("POST") || lineUpper.startsWith("SUBDIST")
                        || lineUpper.startsWith("DIST") || lineUpper.startsWith("STATE") || lineUpper.startsWith("PC")
                        || lineUpper.startsWith("PIN")) {
                    if (addrParts.length() > 0) addrParts.append(", ");
                    addrParts.append(value);
                }
            }
        }
        if (addrParts.length() > 0) {
            extractedAddress = addrParts.toString();
        }

        if ("Not Detected".equals(extractedDob)) {
            Matcher dobMatcher = Pattern
                    .compile("\\b(0[1-9]|[12][0-9]|3[01])[-/](0[1-9]|1[0-2])[-/](19|20)\\d{2}\\b")
                    .matcher(formattedDisplay);
            if (dobMatcher.find()) {
                extractedDob = dobMatcher.group();
            }
        }

        if (sourceImageUri != null
                && ("Not Detected".equals(extractedName) || "Not Detected".equals(extractedAddress))) {
            forwardImageToOcrAnalysis(detectedType, sourceImageUri,
                    extractedNumber, extractedDob, extractedName, extractedAddress, trimmed, false);
            return;
        }

        saveQrOnlyAndLaunch(detectedType, formattedDisplay,
                extractedName, extractedDob, extractedNumber, extractedAddress,
                rawPayload, sourceLabel, isQrStructurallyValid, false);
    }

    private SecureQrData parseSecureAadhaarQr(String numericPayload) {
        try {
            byte[] rawBytes = new BigInteger(numericPayload).toByteArray();
            byte[] compressed;
            if (rawBytes.length > 1 && rawBytes[0] == 0x00) {
                compressed = new byte[rawBytes.length - 1];
                System.arraycopy(rawBytes, 1, compressed, 0, compressed.length);
            } else {
                compressed = rawBytes;
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
                byte[] buf = new byte[1024];
                int len;
                int total = 0;
                while ((len = iis.read(buf)) != -1) {
                    total += len;
                    if (total > MAX_INFLATED_BYTES) {
                        return null; // Reject suspicious oversized stream
                    }
                    baos.write(buf, 0, len);
                }
            }

            byte[] data = baos.toByteArray();
            if (data.length < 16) return null;

            // Parse text header fields sequentially, stopping before binary photo/hash/signature bytes.
            List<String> fields = new ArrayList<>();
            int start = 0;
            int maxTextFields = 17;
            for (int i = 0; i < data.length && fields.size() < maxTextFields; i++) {
                if (data[i] == (byte) 0xFF) {
                    String field = new String(data, start, i - start, StandardCharsets.ISO_8859_1);
                    if (fields.isEmpty() && !field.matches("V\\d+")) {
                        maxTextFields = 16; // unversioned V1 layout
                    }
                    fields.add(field);
                    start = i + 1;
                }
            }

            if (fields.size() < 6) return null;

            int off = fields.get(0).matches("V\\d+") ? 1 : 0;
            SecureQrData result = new SecureQrData();
            if (fields.size() > off + 1) {
                result.refId = fields.get(off + 1).trim();
                String digits = result.refId.replaceAll("\\D", "");
                if (digits.length() >= 4) {
                    result.maskedId = "XXXX XXXX " + digits.substring(0, 4);
                }
            }
            if (fields.size() > off + 2 && !TextUtils.isEmpty(fields.get(off + 2).trim())) {
                result.name = fields.get(off + 2).trim();
            }
            if (fields.size() > off + 3 && !TextUtils.isEmpty(fields.get(off + 3).trim())) {
                result.dob = fields.get(off + 3).trim();
            }
            if (fields.size() > off + 4 && !TextUtils.isEmpty(fields.get(off + 4).trim())) {
                result.gender = fields.get(off + 4).trim();
            }

            List<String> addrList = new ArrayList<>();
            int[] addrIndexes = new int[]{
                    off + 5, off + 8, off + 13, off + 7, off + 9,
                    off + 15, off + 11, off + 14, off + 6, off + 12, off + 10
            };
            for (int idx : addrIndexes) {
                if (fields.size() > idx && !TextUtils.isEmpty(fields.get(idx).trim())) {
                    addrList.add(fields.get(idx).trim());
                }
            }
            if (!addrList.isEmpty()) {
                result.address = TextUtils.join(", ", addrList);
            }

            result.cryptoVerified = verifyUidaiSignature(data);

            StringBuilder sb = new StringBuilder("Extracted e-Aadhaar Secure QR Data:\n");
            sb.append("• ID Reference: ").append(result.maskedId).append("\n");
            sb.append("• Name: ").append(result.name).append("\n");
            sb.append("• DOB: ").append(result.dob).append("\n");
            if (!TextUtils.isEmpty(result.gender)) {
                sb.append("• Gender: ").append(result.gender).append("\n");
            }
            if (!"Not Detected".equals(result.address)) {
                sb.append("• Address: ").append(result.address).append("\n");
            }
            sb.append("• Signature Check: ")
                    .append(result.cryptoVerified
                            ? "RSA-2048 Verified"
                            : "Unverified (bundle " + UIDAI_CERT_ASSET_PATH + " in assets to verify)");
            result.formattedDisplay = sb.toString();
            return result;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Verifies the trailing 256-byte RSA-2048 signature against UIDAI's official X.509 certificate
     * if bundled at assets/uidai_public_cert.cer. Returns false when missing or invalid.
     */
    private boolean verifyUidaiSignature(byte[] decompressedData) {
        if (decompressedData == null || decompressedData.length <= UIDAI_RSA_SIGNATURE_BYTES) {
            return false;
        }
        try (InputStream certStream = getAssets().open(UIDAI_CERT_ASSET_PATH)) {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) cf.generateCertificate(certStream);
            PublicKey publicKey = cert.getPublicKey();

            int signedLen = decompressedData.length - UIDAI_RSA_SIGNATURE_BYTES;
            byte[] sigBytes = new byte[UIDAI_RSA_SIGNATURE_BYTES];
            System.arraycopy(decompressedData, signedLen, sigBytes, 0, UIDAI_RSA_SIGNATURE_BYTES);

            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(publicKey);
            verifier.update(decompressedData, 0, signedLen);
            return verifier.verify(sigBytes);
        } catch (Exception e) {
            return false;
        }
    }

    private String[] extractFieldsFromDecodedText(String decodedText) {
        String docType = "Identity Document";
        String name = "Not Detected";
        String dob = "Not Detected";
        String number = "Not Detected";
        String address = "Not Detected";

        String upper = decodedText.toUpperCase(Locale.ROOT);
        if (upper.contains("DRIVING") || upper.contains("DL_") || upper.contains("DLNO")) {
            docType = "Driving Licence";
        } else if (upper.contains("AADHAAR") || upper.contains("UID")) {
            docType = "Aadhaar Card";
        } else if (upper.contains("PAN")) {
            docType = "PAN Card";
        }

        for (String line : decodedText.split("\\r?\\n")) {
            String clean = line.replace("•", "").trim();
            if (!clean.contains(":")) continue;
            String key = clean.substring(0, clean.indexOf(':')).trim().toUpperCase(Locale.ROOT);
            String val = clean.substring(clean.indexOf(':') + 1).trim();
            if (TextUtils.isEmpty(val)) continue;

            if (key.contains("NAME") && "Not Detected".equals(name)) {
                name = val;
            } else if ((key.contains("DOB") || key.contains("BIRTH")) && "Not Detected".equals(dob)) {
                dob = val;
            } else if ((key.contains("DL") || key.contains("LICEN") || key.contains("ID")
                    || key.contains("NUMBER") || key.contains("PAN")) && "Not Detected".equals(number)) {
                number = val;
            } else if (key.contains("ADDR") && "Not Detected".equals(address)) {
                address = val;
            }
        }
        return new String[]{docType, name, dob, number, address};
    }

    private void promptForFrontCardPhoto(String formattedDisplay) {
        new AlertDialog.Builder(this)
                .setTitle("Driving Licence QR Decoded")
                .setMessage("Licence No: " + (TextUtils.isEmpty(pendingDlNumber) ? "Verified" : pendingDlNumber) +
                        "\nDOB: " + (TextUtils.isEmpty(pendingDlDob) ? "Verified" : pendingDlDob) +
                        "\n\nThis Sarathi QR only encodes Licence No & DOB. Capture or pick the e-DL / card image to extract Full Name & Address:")
                .setCancelable(false)
                .setPositiveButton("Capture Front Card", (dialog, which) -> launchFrontCardCamera())
                .setNeutralButton("Pick Image / Screenshot", (dialog, which) -> frontCardGalleryLauncher.launch("image/*"))
                .setNegativeButton("Continue (QR Only)", (dialog, which) ->
                        saveQrOnlyAndLaunch("Driving Licence", formattedDisplay, "Not Detected",
                                TextUtils.isEmpty(pendingDlDob) ? "Not Detected" : pendingDlDob,
                                TextUtils.isEmpty(pendingDlNumber) ? "Not Detected" : pendingDlNumber,
                                "Not Detected", pendingRawPayload, "QR Scanner", true, false))
                .show();
    }

    private void launchFrontCardCamera() {
        try {
            File imageDir = new File(getCacheDir(), "scanned_docs");
            if (!imageDir.exists()) imageDir.mkdirs();
            File photoFile = new File(imageDir, "dl_front_" + System.currentTimeMillis() + ".jpg");
            cameraCaptureUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    photoFile
            );
            frontCardCameraLauncher.launch(cameraCaptureUri);
        } catch (Exception e) {
            frontCardGalleryLauncher.launch("image/*");
        }
    }

    private void saveQrOnlyAndLaunch(String detectedType, String formattedDisplay,
                                     String name, String dob, String number, String address,
                                     String rawPayload, String sourceLabel,
                                     boolean isQrValidated, boolean isCryptoVerified) {
        String normalizedText = detectedType.toUpperCase(Locale.ROOT) + " QR VERIFICATION\n" + formattedDisplay;
        String idForValidation = ("Not Detected".equals(number) || number.startsWith("Sarathi")) ? null : number;

        DocumentValidator.ValidationResult validation = DocumentValidator.validateDocument(
                detectedType,
                normalizedText,
                idForValidation,
                rawPayload,
                isQrValidated,
                isCryptoVerified
        );

        String dbStatus;
        if ("ACCEPTED".equalsIgnoreCase(validation.status)) {
            dbStatus = "ACCEPTED";
        } else if ("NEEDS_MANUAL_REVIEW".equalsIgnoreCase(validation.status)) {
            dbStatus = "NEEDS_MANUAL_REVIEW (" + validation.reason + ")";
        } else {
            dbStatus = "REJECTED (" + validation.reason + ")";
        }

        String now = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(new Date());
        savedSessionId = "QR_" + System.currentTimeMillis();
        savedDocType = !"Unknown Document".equalsIgnoreCase(validation.detectedDocType)
                ? validation.detectedDocType
                : detectedType;

        lastQrVerified = isQrValidated;
        lastQrCryptoVerified = isCryptoVerified;
        lastQrRawPayload = rawPayload != null ? rawPayload : "";

        savedDocumentId = databaseHelper.saveDocumentRecord(
                activeUserId,
                savedSessionId,
                savedDocType,
                "QR_CODE_SCAN",
                "QR",
                now,
                "UPLOADED",
                dbStatus
        );

        databaseHelper.saveOcrResult(
                savedDocumentId,
                normalizedText,
                name,
                dob,
                number,
                address,
                "Source: " + sourceLabel + " | Status: " + dbStatus,
                "Success"
        );

        launchNextVerificationStep();
    }

    private String[] parseSarathiUrlPayload(String urlStr) {
        String decodedDl = "";
        String decodedDob = "";
        List<String> dlKeys = Arrays.asList("dlnum", "dlno", "dl_no", "licno", "dlNumber");
        List<String> dobKeys = Arrays.asList("dob", "dateOfBirth", "birthDate");

        try {
            Uri uri = Uri.parse(urlStr.trim());
            for (String key : dlKeys) {
                String rawDl = uri.getQueryParameter(key);
                if (!TextUtils.isEmpty(rawDl)) {
                    decodedDl = decodeBase64OrPlain(rawDl.replace(' ', '+')).toUpperCase(Locale.ROOT).trim();
                    break;
                }
            }
            for (String key : dobKeys) {
                String rawDob = uri.getQueryParameter(key);
                if (!TextUtils.isEmpty(rawDob)) {
                    decodedDob = decodeBase64OrPlain(rawDob.replace(' ', '+')).trim();
                    break;
                }
            }
        } catch (Exception ignored) {
        }

        if (TextUtils.isEmpty(decodedDl)) {
            Matcher mDl = Pattern.compile("(?i)(?:dlnum|dlno|dl_no|licno)=([^&\\s]+)").matcher(urlStr);
            if (mDl.find()) {
                decodedDl = decodeBase64OrPlain(Uri.decode(mDl.group(1)).replace(' ', '+')).toUpperCase(Locale.ROOT).trim();
            }
        }
        if (TextUtils.isEmpty(decodedDob)) {
            Matcher mDob = Pattern.compile("(?i)(?:dob|dateOfBirth)=([^&\\s]+)").matcher(urlStr);
            if (mDob.find()) {
                decodedDob = decodeBase64OrPlain(Uri.decode(mDob.group(1)).replace(' ', '+')).trim();
            }
        }
        return new String[]{decodedDl, decodedDob};
    }

    private String decodeBase64OrPlain(String value) {
        if (TextUtils.isEmpty(value)) return "";
        String trimmed = value.trim();
        int[] flagsList = new int[]{Base64.DEFAULT, Base64.URL_SAFE | Base64.NO_WRAP};
        for (int flags : flagsList) {
            try {
                byte[] decodedBytes = Base64.decode(trimmed, flags);
                String decodedStr = new String(decodedBytes, StandardCharsets.UTF_8).trim();
                if (!decodedStr.isEmpty() && decodedStr.matches("[\\x20-\\x7E]+")) {
                    return decodedStr;
                }
            } catch (Exception ignored) {
            }
        }
        return trimmed;
    }

    private void forwardImageToOcrAnalysis(String docType, Uri imageUri,
                                           String prefilledNumber, String prefilledDob,
                                           String prefilledName, String prefilledAddress,
                                           String qrRawPayload, boolean isCryptoVerified) {
        String now = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(new Date());
        String sessionId = "QR_OCR_" + System.currentTimeMillis();
        String format = imageUri.toString().toLowerCase(Locale.ROOT).endsWith(".pdf") ? "PDF" : "IMAGE";

        long docId = databaseHelper.saveDocumentRecord(
                activeUserId,
                sessionId,
                docType,
                imageUri.toString(),
                format,
                now,
                "UPLOADED",
                "PENDING"
        );

        Intent intent = new Intent(QrScannerActivity.this, OcrAnalysisActivity.class);
        intent.putExtra("DOCUMENT_NAME", docType);
        intent.putExtra("DOCUMENT_ID", docId);
        intent.putExtra("SESSION_ID", sessionId);
        intent.putExtra("IMAGE_URI", imageUri.toString());
        intent.putExtra("QR_VERIFIED", true);
        intent.putExtra("QR_CRYPTO_VERIFIED", isCryptoVerified);
        intent.putExtra("QR_RAW_PAYLOAD", qrRawPayload);
        if (!TextUtils.isEmpty(prefilledNumber) && !"Not Detected".equals(prefilledNumber)) {
            intent.putExtra("PREFILLED_DOC_NUMBER", prefilledNumber);
        }
        if (!TextUtils.isEmpty(prefilledDob) && !"Not Detected".equals(prefilledDob)) {
            intent.putExtra("PREFILLED_DOB", prefilledDob);
        }
        if (!TextUtils.isEmpty(prefilledName) && !"Not Detected".equals(prefilledName)) {
            intent.putExtra("PREFILLED_NAME", prefilledName);
        }
        if (!TextUtils.isEmpty(prefilledAddress) && !"Not Detected".equals(prefilledAddress)) {
            intent.putExtra("PREFILLED_ADDRESS", prefilledAddress);
        }
        startActivity(intent);
        finish();
    }

    private void launchNextVerificationStep() {
        Intent intent = new Intent(QrScannerActivity.this, OcrAnalysisActivity.class);
        intent.putExtra("DOCUMENT_NAME", savedDocType);
        intent.putExtra("DOCUMENT_ID", savedDocumentId);
        intent.putExtra("SESSION_ID", savedSessionId);
        intent.putExtra("QR_VERIFIED", lastQrVerified);
        intent.putExtra("QR_CRYPTO_VERIFIED", lastQrCryptoVerified);
        intent.putExtra("QR_RAW_PAYLOAD", lastQrRawPayload);
        startActivity(intent);
        finish();
    }

    private String formatPayload(String raw) {
        String trimmed = raw.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);

        // 1. Parivahan / Sarathi e-DL URL QR
        if (upper.contains("PARIVAHAN.GOV.IN") || upper.contains("SARATHI") || upper.contains("DLQRESULT")) {
            String[] parsed = parseSarathiUrlPayload(trimmed);
            StringBuilder sb = new StringBuilder("Sarathi Parivahan Driving Licence QR:\n");
            if (!TextUtils.isEmpty(parsed[0])) {
                sb.append("• Licence Number: ").append(parsed[0]).append("\n");
            }
            if (!TextUtils.isEmpty(parsed[1])) {
                sb.append("• Date of Birth: ").append(parsed[1]).append("\n");
            }
            sb.append("• Issuing Portal: sarathi.parivahan.gov.in\n\n");
            sb.append("Raw QR URL:\n").append(trimmed);
            return sb.toString();
        }

        // 2. MoRTH / Sarathi 4.0 Encrypted QR
        if (DocumentValidator.isSarathiEncryptedDlQr(trimmed)) {
            return "Official MoRTH / Sarathi 4.0 Encrypted QR\n" +
                    "• Document Type: Indian Driving Licence (Service 5005)\n" +
                    "• Security: NIC Cryptographically Protected Payload\n\n" +
                    "Raw Envelope:\n" + trimmed;
        }

        // 3. DigiLocker JWT (eyJ...) or JSON e-QR
        if (trimmed.startsWith("eyJ") && trimmed.split("\\.").length >= 2) {
            try {
                String[] parts = trimmed.split("\\.");
                byte[] payloadBytes = Base64.decode(parts[1],
                        Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                String jsonStr = new String(payloadBytes, StandardCharsets.UTF_8);
                return formatJsonObject(new JSONObject(jsonStr), "DigiLocker Verified e-Document QR:\n");
            } catch (Exception ignored) {
            }
        }
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                return formatJsonObject(new JSONObject(trimmed), "Electronic Document QR:\n");
            } catch (Exception ignored) {
            }
        }

        // 4. Legacy Aadhaar XML QR (mask uid value in display output)
        if (trimmed.startsWith("<") && trimmed.endsWith(">")) {
            try {
                XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
                try {
                    factory.setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false);
                } catch (Exception ignored) {
                }
                XmlPullParser parser = factory.newPullParser();
                parser.setInput(new StringReader(trimmed));
                StringBuilder sb = new StringBuilder("Extracted Aadhaar XML QR Fields (Unsigned Legacy XML):\n");
                int event = parser.getEventType();
                boolean found = false;
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        for (int i = 0; i < parser.getAttributeCount(); i++) {
                            found = true;
                            String attrName = parser.getAttributeName(i);
                            String attrVal = parser.getAttributeValue(i);
                            if ("uid".equalsIgnoreCase(attrName) && attrVal != null) {
                                String norm = DocumentFormatRules.normalize(attrVal);
                                attrVal = norm.length() >= 4
                                        ? "XXXX XXXX " + norm.substring(norm.length() - 4)
                                        : "[REDACTED]";
                            }
                            sb.append("• ").append(attrName).append(": ").append(attrVal).append("\n");
                        }
                    }
                    event = parser.next();
                }
                if (found) return sb.toString();
            } catch (Exception ignored) {
            }
        }

        return trimmed;
    }

    private String formatJsonObject(JSONObject obj, String header) {
        StringBuilder sb = new StringBuilder(header);
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            Object v = obj.opt(k);
            if (v != null && !TextUtils.isEmpty(v.toString())) {
                String valueStr = v.toString();
                if ("uid".equalsIgnoreCase(k) || "aadhaar".equalsIgnoreCase(k)) {
                    String norm = DocumentFormatRules.normalize(valueStr);
                    valueStr = norm.length() >= 4
                            ? "XXXX XXXX " + norm.substring(norm.length() - 4)
                            : "[REDACTED]";
                }
                sb.append("• ").append(k).append(": ").append(valueStr).append("\n");
            }
        }
        return sb.toString();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (bgExecutor != null && !bgExecutor.isShutdown()) {
            bgExecutor.shutdownNow();
        }
        if (galleryMlKitScanner != null) {
            try {
                galleryMlKitScanner.close();
            } catch (Exception ignored) {
            }
        }
    }
}