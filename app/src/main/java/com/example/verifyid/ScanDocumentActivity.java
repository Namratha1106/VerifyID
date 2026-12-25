package com.example.verifyid;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class ScanDocumentActivity extends AppCompatActivity {

    private static final long MAX_FILE_SIZE_BYTES = 25L * 1024L * 1024L;
    private static final int MAX_PREVIEW_DIMENSION_PX = 1280;

    private static final String STATE_TEMP_URI = "state_temp_uri";
    private static final String STATE_TEMP_PATH = "state_temp_path";
    private static final String STATE_CURRENT_URI = "state_current_uri";
    private static final String STATE_FILE_NAME = "state_file_name";
    private static final String STATE_FILE_FORMAT = "state_file_format";
    private static final String STATE_FILE_SIZE = "state_file_size";
    private static final String STATE_SESSION_ID = "state_session_id";
    private static final String STATE_DOC_NAME = "state_doc_name";

    private String docName = "Document";
    private String sessionId = "";
    private ImageView ivPreviewImage;
    private TextView tvDocTitle;
    private TextView tvFileInfo;
    private LinearLayout layoutFileInfo;
    private Button btnContinueScan;
    private View controlBar;
    private View confirmationBar;

    private Uri currentFileUri;
    private String fileFormat = "JPG";
    private String fileName = "";
    private long fileSize = 0L;
    private Bitmap currentPreviewBitmap;

    private Uri tempCameraImageUri;
    private String tempCameraFilePath;
    private boolean isUploading = false;
    private final AtomicInteger selectionGeneration = new AtomicInteger(0);

    private ActivityResultLauncher<String[]> documentPickerLauncher;
    private ActivityResultLauncher<Uri> cameraLauncher;
    private ActivityResultLauncher<String> requestPermissionLauncher;

    private DatabaseHelper databaseHelper;
    private SessionManager sessionManager;
    private ExecutorService ioExecutor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        setContentView(R.layout.activity_scan_document);
        applyEdgeToEdgeInsets();

        databaseHelper = DatabaseHelper.getInstance(this);
        ioExecutor = Executors.newSingleThreadExecutor();

        if (savedInstanceState != null) {
            String restoredTempUri = savedInstanceState.getString(STATE_TEMP_URI);
            String restoredTempPath = savedInstanceState.getString(STATE_TEMP_PATH);
            synchronized (this) {
                tempCameraImageUri = !TextUtils.isEmpty(restoredTempUri) ? Uri.parse(restoredTempUri) : null;
                tempCameraFilePath = restoredTempPath;
            }
            String restoredCurrentUri = savedInstanceState.getString(STATE_CURRENT_URI);
            currentFileUri = !TextUtils.isEmpty(restoredCurrentUri) ? Uri.parse(restoredCurrentUri) : null;
            String restoredFileName = savedInstanceState.getString(STATE_FILE_NAME);
            fileName = restoredFileName != null ? restoredFileName : "";
            String restoredFormat = savedInstanceState.getString(STATE_FILE_FORMAT);
            fileFormat = !TextUtils.isEmpty(restoredFormat) ? restoredFormat : "JPG";
            fileSize = savedInstanceState.getLong(STATE_FILE_SIZE, 0L);

            String restoredSession = savedInstanceState.getString(STATE_SESSION_ID);
            if (!TextUtils.isEmpty(restoredSession)) {
                sessionId = restoredSession;
            }
            String restoredDocName = savedInstanceState.getString(STATE_DOC_NAME);
            if (!TextUtils.isEmpty(restoredDocName)) {
                docName = restoredDocName;
            }
        } else {
            String extraDocName = getIntent().getStringExtra("DOCUMENT_NAME");
            if (!TextUtils.isEmpty(extraDocName)) {
                docName = extraDocName;
            }
            String extraSessionId = getIntent().getStringExtra("SESSION_ID");
            if (!TextUtils.isEmpty(extraSessionId)) {
                sessionId = extraSessionId;
            }
        }
        if (TextUtils.isEmpty(sessionId)) {
            sessionId = "session_" + UUID.randomUUID();
        }

        tvDocTitle = findViewById(R.id.tvDocTitle);
        if (tvDocTitle != null) {
            tvDocTitle.setText("Scan " + docName);
        }

        ivPreviewImage = findViewById(R.id.ivPreviewImage);
        tvFileInfo = findViewById(R.id.tvFileInfo);
        layoutFileInfo = findViewById(R.id.layoutFileInfo);
        btnContinueScan = findViewById(R.id.btnContinueScan);
        controlBar = findViewById(R.id.controlBar);
        confirmationBar = findViewById(R.id.confirmationBar);

        // Restore selected file preview and confirmation bar after rotation
        if (currentFileUri != null) {
            showSelectedFileUi(
                    currentFileUri,
                    fileName,
                    fileFormat,
                    fileSize,
                    selectionGeneration.incrementAndGet()
            );
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        documentPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri == null || isFinishing() || isDestroyed()) {
                        return;
                    }
                    try {
                        getContentResolver().takePersistableUriPermission(
                                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        );
                    } catch (Exception ignored) {
                    }
                    String mimeType = getContentResolver().getType(uri);
                    String formatVal = "JPG";
                    if (mimeType != null) {
                        String lowerMime = mimeType.toLowerCase(Locale.ROOT);
                        if (lowerMime.contains("pdf")) {
                            formatVal = "PDF";
                        } else if (lowerMime.contains("png")) {
                            formatVal = "PNG";
                        } else if (lowerMime.contains("jpeg") || lowerMime.contains("jpg")) {
                            formatVal = "JPEG";
                        }
                    }
                    String name = getFileName(uri);
                    long size = getFileSize(uri);

                    if (size > MAX_FILE_SIZE_BYTES) {
                        Toast.makeText(this, "File size exceeds 25MB limit", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    deleteTempCameraFileIfPresent();
                    handleFileSelected(uri, name, formatVal, size);
                }
        );

        cameraLauncher = registerForActivityResult(
                new ActivityResultContracts.TakePicture(),
                success -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    final Uri capturedUri;
                    final String capturedPath;
                    synchronized (this) {
                        capturedUri = tempCameraImageUri;
                        capturedPath = tempCameraFilePath;
                    }
                    if (success && capturedUri != null) {
                        long size = getFileSize(capturedUri);
                        if (size <= 0L && !TextUtils.isEmpty(capturedPath)) {
                            File f = new File(capturedPath);
                            if (f.exists()) {
                                size = f.length();
                            }
                        }
                        if (size > MAX_FILE_SIZE_BYTES) {
                            deleteTempCameraFileIfPresent();
                            Toast.makeText(this, "Captured image exceeds 25MB limit", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        handleFileSelected(
                                capturedUri,
                                "Camera_Capture_" + UUID.randomUUID().toString().substring(0, 8) + ".jpg",
                                "JPG",
                                size
                        );
                    } else {
                        deleteTempCameraFileIfPresent();
                    }
                }
        );

        requestPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isGranted -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (isGranted) {
                        launchCamera();
                    } else if (!ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.CAMERA)) {
                        new AlertDialog.Builder(this)
                                .setTitle("Camera Permission Required")
                                .setMessage("Camera permission is permanently denied. Please enable it in App Settings to scan documents.")
                                .setPositiveButton("Open Settings", (dialog, which) -> {
                                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                    intent.setData(Uri.fromParts("package", getPackageName(), null));
                                    startActivity(intent);
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Camera Permission Required")
                                .setMessage("Camera permission is required to scan documents. Please grant permission to continue.")
                                .setPositiveButton("Grant", (dialog, which) ->
                                        requestPermissionLauncher.launch(Manifest.permission.CAMERA))
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                }
        );

        View btnFlash = findViewById(R.id.btnFlash);
        if (btnFlash != null) {
            btnFlash.setOnClickListener(v ->
                    Toast.makeText(this, "Use the flash control inside the camera screen.", Toast.LENGTH_SHORT).show()
            );
        }

        View btnCapture = findViewById(R.id.btnCapture);
        if (btnCapture != null) {
            btnCapture.setOnClickListener(v -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                    launchCamera();
                } else {
                    requestPermissionLauncher.launch(Manifest.permission.CAMERA);
                }
            });
        }

        View btnUploadGallery = findViewById(R.id.btnUploadGallery);
        if (btnUploadGallery != null) {
            btnUploadGallery.setOnClickListener(v ->
                    documentPickerLauncher.launch(new String[]{"image/*", "application/pdf"})
            );
        }

        View btnRetake = findViewById(R.id.btnRetake);
        if (btnRetake != null) {
            btnRetake.setOnClickListener(v -> resetSelection());
        }

        View btnRemove = findViewById(R.id.btnRemove);
        if (btnRemove != null) {
            btnRemove.setOnClickListener(v -> resetSelection());
        }

        if (btnContinueScan != null) {
            btnContinueScan.setOnClickListener(v -> uploadAndProceed());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ensureAuthenticated()) {
            return;
        }
        isUploading = false;
        if (btnContinueScan != null) {
            btnContinueScan.setEnabled(true);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        synchronized (this) {
            if (tempCameraImageUri != null) {
                outState.putString(STATE_TEMP_URI, tempCameraImageUri.toString());
            }
            if (tempCameraFilePath != null) {
                outState.putString(STATE_TEMP_PATH, tempCameraFilePath);
            }
        }
        if (currentFileUri != null) {
            outState.putString(STATE_CURRENT_URI, currentFileUri.toString());
        }
        outState.putString(STATE_FILE_NAME, fileName);
        outState.putString(STATE_FILE_FORMAT, fileFormat);
        outState.putLong(STATE_FILE_SIZE, fileSize);
        outState.putString(STATE_SESSION_ID, sessionId);
        outState.putString(STATE_DOC_NAME, docName);
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(ScanDocumentActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        return true;
    }

    private void applyEdgeToEdgeInsets() {
        ViewGroup content = findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) {
            return;
        }
        View root = content.getChildAt(0);
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    baseLeft + systemBars.left,
                    baseTop + systemBars.top,
                    baseRight + systemBars.right,
                    baseBottom + systemBars.bottom
            );
            return insets;
        });
    }

    private void launchCamera() {
        try {
            deleteTempCameraFileIfPresent();
            File photoFile = new File(getCacheDir(), "capture_" + UUID.randomUUID() + ".jpg");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", photoFile);
            synchronized (this) {
                tempCameraFilePath = photoFile.getAbsolutePath();
                tempCameraImageUri = uri;
            }
            cameraLauncher.launch(uri);
        } catch (Exception e) {
            deleteTempCameraFileIfPresent();
            Toast.makeText(this, "Unable to open camera.", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleFileSelected(Uri uri, String name, String format, long size) {
        currentFileUri = uri;
        fileName = name;
        fileFormat = format;
        fileSize = size;

        showSelectedFileUi(uri, name, format, size, selectionGeneration.incrementAndGet());
        Toast.makeText(this, "Document loaded successfully!", Toast.LENGTH_SHORT).show();
    }

    private void showSelectedFileUi(Uri uri, String name, String format, long size, int gen) {
        if (ivPreviewImage != null) {
            if ("PDF".equals(format)) {
                clearPreviewBitmap();
                ivPreviewImage.setImageResource(android.R.drawable.ic_menu_agenda);
            } else {
                loadPreviewAsync(uri, gen);
            }
        }

        if (layoutFileInfo != null) {
            layoutFileInfo.setVisibility(View.VISIBLE);
        }
        if (tvFileInfo != null) {
            String sizeStr = size > 0L ? (size / 1024L) + " KB" : "Unknown size";
            tvFileInfo.setText(name + " (" + format + ") • " + sizeStr);
        }

        if (controlBar != null) {
            controlBar.setVisibility(View.GONE);
        }
        if (confirmationBar != null) {
            confirmationBar.setVisibility(View.VISIBLE);
        }
    }

    private void loadPreviewAsync(Uri uri, int gen) {
        if (ioExecutor == null || ioExecutor.isShutdown()) {
            return;
        }
        final String cameraPath;
        synchronized (this) {
            cameraPath = (tempCameraImageUri != null && tempCameraImageUri.equals(uri))
                    ? tempCameraFilePath
                    : null;
        }

        ioExecutor.execute(() -> {
            Bitmap preview = decodePreviewBitmap(uri, cameraPath);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()
                        || gen != selectionGeneration.get()
                        || ivPreviewImage == null) {
                    if (preview != null && !preview.isRecycled()) {
                        preview.recycle();
                    }
                    return;
                }
                Bitmap old = currentPreviewBitmap;
                currentPreviewBitmap = preview;
                if (preview != null) {
                    ivPreviewImage.setImageBitmap(preview);
                } else {
                    ivPreviewImage.setImageResource(android.R.drawable.ic_menu_report_image);
                }
                if (old != null && old != preview && !old.isRecycled()) {
                    old.recycle();
                }
            });
        });
    }

    private Bitmap decodePreviewBitmap(Uri uri, String exifFilePath) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    return null;
                }
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int inSampleSize = 1;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            while ((maxSide / inSampleSize) > MAX_PREVIEW_DIMENSION_PX) {
                inSampleSize *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = inSampleSize;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;

            Bitmap bmp;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    return null;
                }
                bmp = BitmapFactory.decodeStream(is, null, opts);
            }
            if (bmp == null) {
                return null;
            }

            int orientation = getExifOrientation(uri, exifFilePath);
            float degrees = 0f;
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                degrees = 90f;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                degrees = 180f;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                degrees = 270f;
            }
            if (degrees != 0f) {
                Matrix matrix = new Matrix();
                matrix.postRotate(degrees);
                Bitmap rotated = Bitmap.createBitmap(
                        bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), matrix, true
                );
                if (rotated != bmp) {
                    bmp.recycle();
                }
                bmp = rotated;
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    private int getExifOrientation(Uri uri, String exifFilePath) {
        try {
            if (!TextUtils.isEmpty(exifFilePath)) {
                ExifInterface exif = new ExifInterface(exifFilePath);
                return exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                );
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is != null) {
                        ExifInterface exif = new ExifInterface(is);
                        return exif.getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL
                        );
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return ExifInterface.ORIENTATION_NORMAL;
    }

    private void resetSelection() {
        selectionGeneration.incrementAndGet();
        currentFileUri = null;
        fileName = "";
        fileSize = 0L;
        clearPreviewBitmap();
        deleteTempCameraFileIfPresent();

        if (layoutFileInfo != null) {
            layoutFileInfo.setVisibility(View.GONE);
        }
        if (controlBar != null) {
            controlBar.setVisibility(View.VISIBLE);
        }
        if (confirmationBar != null) {
            confirmationBar.setVisibility(View.GONE);
        }
        Toast.makeText(this, "Document removed. Please capture or select again.", Toast.LENGTH_SHORT).show();
    }

    private void clearPreviewBitmap() {
        if (ivPreviewImage != null) {
            ivPreviewImage.setImageDrawable(null);
        }
        if (currentPreviewBitmap != null && !currentPreviewBitmap.isRecycled()) {
            currentPreviewBitmap.recycle();
        }
        currentPreviewBitmap = null;
    }

    private void uploadAndProceed() {
        if (isUploading) {
            return;
        }
        if (currentFileUri == null) {
            Toast.makeText(this, "Please select or capture a document first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ensureAuthenticated()) {
            return;
        }

        final long userId = sessionManager.getUserId();
        final Uri sourceUri = currentFileUri;
        final String formatSnapshot = fileFormat;
        final String sessionSnapshot = sessionId;
        final String docNameSnapshot = docName;
        final String uploadDate = DateFormat
                .getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
                .format(new Date());

        if (ioExecutor == null || ioExecutor.isShutdown()) {
            return;
        }

        isUploading = true;
        if (btnContinueScan != null) {
            btnContinueScan.setEnabled(false);
        }

        ioExecutor.execute(() -> {
            File savedFile = copyToInternalStorage(sourceUri, formatSnapshot);
            if (savedFile == null) {
                runOnUiThread(() -> {
                    isUploading = false;
                    if (!isFinishing() && !isDestroyed()) {
                        if (btnContinueScan != null) {
                            btnContinueScan.setEnabled(true);
                        }
                        Toast.makeText(
                                this,
                                "Unable to save document (missing, unreadable, or exceeds 25MB).",
                                Toast.LENGTH_LONG
                        ).show();
                    }
                });
                return;
            }

            String durableFileRef = Uri.fromFile(savedFile).toString();
            long recordId = -1L;
            try {
                recordId = databaseHelper.saveDocumentRecord(
                        userId,
                        sessionSnapshot,
                        docNameSnapshot,
                        durableFileRef,
                        formatSnapshot,
                        uploadDate,
                        "Uploaded Successful",
                        "Pending"
                );
            } catch (Exception ignored) {
            }

            if (recordId == -1L) {
                savedFile.delete();
                runOnUiThread(() -> {
                    isUploading = false;
                    if (!isFinishing() && !isDestroyed()) {
                        if (btnContinueScan != null) {
                            btnContinueScan.setEnabled(true);
                        }
                        Toast.makeText(this, "Upload failed. Please try again.", Toast.LENGTH_SHORT).show();
                    }
                });
                return;
            }

            deleteTempCameraFileIfPresent();

            final long finalRecordId = recordId;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                Toast.makeText(this, "Document Uploaded Successfully!", Toast.LENGTH_SHORT).show();
                Intent intent = new Intent(ScanDocumentActivity.this, OcrAnalysisActivity.class);
                intent.putExtra("DOCUMENT_NAME", docNameSnapshot);
                intent.putExtra("IMAGE_URI", durableFileRef);
                intent.putExtra("DOCUMENT_ID", finalRecordId);
                intent.putExtra("SESSION_ID", sessionSnapshot);
                startActivity(intent);
            });
        });
    }

    private File copyToInternalStorage(Uri sourceUri, String format) {
        String mimeType = null;
        try {
            mimeType = getContentResolver().getType(sourceUri);
        } catch (Exception ignored) {
        }
        String ext = ".jpg";
        if ("PDF".equalsIgnoreCase(format)
                || (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("pdf"))) {
            ext = ".pdf";
        } else if ("PNG".equalsIgnoreCase(format)
                || (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("png"))) {
            ext = ".png";
        }

        File destFile = new File(getFilesDir(), "doc_secure_" + UUID.randomUUID() + ext);
        long totalBytes = 0L;
        boolean copyOk = false;

        try (InputStream inputStream = getContentResolver().openInputStream(sourceUri);
             FileOutputStream fos = new FileOutputStream(destFile)) {
            if (inputStream == null) {
                return null;
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                totalBytes += read;
                if (totalBytes > MAX_FILE_SIZE_BYTES) {
                    return null;
                }
                fos.write(buffer, 0, read);
            }
            fos.flush();
            copyOk = totalBytes > 0L;
        } catch (Exception e) {
            copyOk = false;
        } finally {
            if (!copyOk && destFile.exists()) {
                destFile.delete();
            }
        }
        return copyOk ? destFile : null;
    }

    private void deleteTempCameraFileIfPresent() {
        final String path;
        synchronized (this) {
            path = tempCameraFilePath;
            tempCameraFilePath = null;
            tempCameraImageUri = null;
        }
        if (TextUtils.isEmpty(path)) {
            return;
        }
        try {
            File target = new File(path);
            String canonicalTarget = target.getCanonicalPath();
            String cacheRoot = getCacheDir().getCanonicalPath() + File.separator;
            if (canonicalTarget.startsWith(cacheRoot) && target.exists()) {
                target.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private String getFileName(Uri uri) {
        String result = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (nameIndex != -1) {
                        result = cursor.getString(nameIndex);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (result == null) {
            result = uri.getPath();
            int cut = result != null ? result.lastIndexOf('/') : -1;
            if (cut != -1) {
                result = result.substring(cut + 1);
            }
        }
        return !TextUtils.isEmpty(result) ? result : "document_file";
    }

    private long getFileSize(Uri uri) {
        long size = 0L;
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIndex != -1) {
                    size = cursor.getLong(sizeIndex);
                }
            }
        } catch (Exception ignored) {
        }
        return size;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clearPreviewBitmap();
        if (isFinishing()) {
            deleteTempCameraFileIfPresent();
        }
        if (ioExecutor != null && !ioExecutor.isShutdown()) {
            ioExecutor.shutdown();
        }
    }
}