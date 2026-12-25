package com.example.verifyid;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.util.Log;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class OcrManager {
    private static final String TAG = "OcrManager";
    private static final long ML_KIT_TIMEOUT_SECONDS = 15L;
    private static final long TESS_READY_WAIT_SECONDS = 10L;
    private static final long MIN_REMOTE_TRAINED_DATA_BYTES = 100_000L;

    // Optional: set lowercase hex SHA-256 of your trusted eng.traineddata to enforce strict pinning.
    private static final String EXPECTED_ENG_TRAINEDDATA_SHA256 = "";

    private final Context context;
    private final TextRecognizer mlKitRecognizer;
    private final ExecutorService executorService;
    private final CountDownLatch tessReadyLatch = new CountDownLatch(1);
    private final AtomicBoolean released = new AtomicBoolean(false);
    private final AtomicBoolean mlKitClosed = new AtomicBoolean(false);
    private final AtomicInteger activeJobs = new AtomicInteger(0);
    private volatile boolean tessDataReady = false;

    public interface OcrCallback {
        void onSuccess(String combinedText);
        void onError(String error);
    }

    public OcrManager(Context context) {
        this.context = context.getApplicationContext();
        this.mlKitRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        this.executorService = Executors.newFixedThreadPool(2);
        prepareTessDataAsync();
    }

    private void prepareTessDataAsync() {
        try {
            executorService.execute(() -> {
                HttpURLConnection conn = null;
                File tmpFile = null;
                try {
                    File baseDir = context.getExternalFilesDir(null);
                    if (baseDir == null) {
                        return;
                    }
                    File dir = new File(baseDir, "tesseract/tessdata");
                    if (!dir.exists() && !dir.mkdirs()) {
                        Log.e(TAG, "Unable to create tessdata directory");
                        return;
                    }

                    File finalFile = new File(dir, "eng.traineddata");
                    if (finalFile.exists() && isValidExistingFile(finalFile)) {
                        tessDataReady = true;
                        return;
                    }
                    if (finalFile.exists() && !finalFile.delete()) {
                        Log.w(TAG, "Unable to delete invalid eng.traineddata");
                    }

                    tmpFile = new File(dir, "eng.traineddata.tmp");
                    if (tmpFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        tmpFile.delete();
                    }

                    // 1. Prefer bundled asset
                    try (InputStream in = context.getAssets().open("tesseract/tessdata/eng.traineddata")) {
                        String digest = copyStreamAndSha256(in, tmpFile);
                        if (digest != null && isDigestAcceptable(digest) && tmpFile.length() > 0) {
                            if (atomicReplace(tmpFile, finalFile)) {
                                tessDataReady = true;
                                Log.d(TAG, "Successfully installed eng.traineddata from assets");
                                return;
                            }
                        } else {
                            //noinspection ResultOfMethodCallIgnored
                            tmpFile.delete();
                        }
                    } catch (Exception assetEx) {
                        Log.w(TAG, "Asset eng.traineddata not found, attempting remote download...");
                        //noinspection ResultOfMethodCallIgnored
                        tmpFile.delete();
                    }

                    // 2. Fallback remote download written atomically to .tmp
                    URL url = new URL("https://github.com/tesseract-ocr/tessdata_fast/raw/main/eng.traineddata");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    conn.setInstanceFollowRedirects(true);
                    conn.connect();

                    if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                        long expectedLen = conn.getContentLengthLong();
                        String digest;
                        try (InputStream in = conn.getInputStream()) {
                            digest = copyStreamAndSha256(in, tmpFile);
                        }
                        long actualLen = tmpFile.length();
                        boolean sizeOk = actualLen >= MIN_REMOTE_TRAINED_DATA_BYTES
                                && (expectedLen <= 0 || actualLen == expectedLen);
                        boolean hashOk = digest != null && isDigestAcceptable(digest);

                        if (sizeOk && hashOk) {
                            if (TextUtils.isEmpty(EXPECTED_ENG_TRAINEDDATA_SHA256)) {
                                Log.w(TAG, "eng.traineddata downloaded without pinned SHA-256 verification");
                            }
                            if (atomicReplace(tmpFile, finalFile)) {
                                tessDataReady = true;
                                Log.d(TAG, "Successfully downloaded eng.traineddata");
                            }
                        } else {
                            Log.e(TAG, "Downloaded eng.traineddata failed integrity check (sizeOk="
                                    + sizeOk + ", hashOk=" + hashOk + ")");
                            //noinspection ResultOfMethodCallIgnored
                            tmpFile.delete();
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error preparing eng.traineddata: " + e.getMessage());
                    if (tmpFile != null && tmpFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        tmpFile.delete();
                    }
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                    tessReadyLatch.countDown();
                }
            });
        } catch (RejectedExecutionException e) {
            tessReadyLatch.countDown();
        }
    }

    private boolean isValidExistingFile(File file) {
        if (file.length() < MIN_REMOTE_TRAINED_DATA_BYTES && TextUtils.isEmpty(EXPECTED_ENG_TRAINEDDATA_SHA256)) {
            return false;
        }
        if (file.length() <= 0) {
            return false;
        }
        if (TextUtils.isEmpty(EXPECTED_ENG_TRAINEDDATA_SHA256)) {
            return true;
        }
        String actual = computeFileSha256(file);
        return actual != null && actual.equalsIgnoreCase(EXPECTED_ENG_TRAINEDDATA_SHA256.trim());
    }

    private boolean isDigestAcceptable(String actualHex) {
        if (TextUtils.isEmpty(EXPECTED_ENG_TRAINEDDATA_SHA256)) {
            return true;
        }
        return actualHex.equalsIgnoreCase(EXPECTED_ENG_TRAINEDDATA_SHA256.trim());
    }

    private String copyStreamAndSha256(InputStream in, File dest) {
        try (FileOutputStream out = new FileOutputStream(dest)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                md.update(buffer, 0, read);
            }
            out.getFD().sync();
            return bytesToHex(md.digest());
        } catch (Exception e) {
            Log.e(TAG, "Failed writing stream: " + e.getMessage());
            return null;
        }
    }

    private String computeFileSha256(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                md.update(buffer, 0, read);
            }
            return bytesToHex(md.digest());
        } catch (Exception e) {
            return null;
        }
    }

    private boolean atomicReplace(File tmpFile, File finalFile) {
        if (finalFile.exists() && !finalFile.delete()) {
            Log.w(TAG, "Could not remove old traineddata before rename");
        }
        boolean renamed = tmpFile.renameTo(finalFile);
        if (!renamed && tmpFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
        }
        return renamed;
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) sb.append('0');
            sb.append(hex);
        }
        return sb.toString();
    }

    public void recognizeText(Bitmap bitmap, OcrCallback callback) {
        if (callback == null) {
            return;
        }
        if (bitmap == null || bitmap.isRecycled()) {
            callback.onError("Bitmap is null or recycled");
            return;
        }
        if (released.get()) {
            callback.onError("OCR engine has been released");
            return;
        }

        activeJobs.incrementAndGet();
        try {
            executorService.execute(() -> {
                try {
                    if (released.get() || bitmap.isRecycled()) {
                        callback.onError("OCR request cancelled");
                        return;
                    }

                    InputImage image = InputImage.fromBitmap(bitmap, 0);
                    Task<Text> mlKitTask = mlKitRecognizer.process(image);
                    Text mlKitResult = null;
                    try {
                        mlKitResult = Tasks.await(mlKitTask, ML_KIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        Log.w(TAG, "ML Kit execution failed or timed out: " + e.getMessage());
                    }

                    String mlKitText = (mlKitResult != null) ? mlKitResult.getText() : "";
                    Log.d(TAG, "ML Kit text length: " + mlKitText.length());

                    String tessText = (!released.get() && !bitmap.isRecycled()) ? runTesseract(bitmap) : "";
                    String combined = combineText(mlKitText, tessText);

                    if (TextUtils.isEmpty(combined.trim())) {
                        callback.onError("No text could be recognized from the document.");
                    } else {
                        callback.onSuccess(combined);
                    }
                } catch (Exception e) {
                    callback.onError(e.getMessage() != null ? e.getMessage() : "OCR error");
                } finally {
                    if (activeJobs.decrementAndGet() == 0 && released.get()) {
                        closeMlKitOnce();
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            if (activeJobs.decrementAndGet() == 0 && released.get()) {
                closeMlKitOnce();
            }
            callback.onError("OCR engine shutting down");
        }
    }

    private String runTesseract(Bitmap bitmap) {
        TessBaseAPI tessBaseAPI = null;
        try {
            tessReadyLatch.await(TESS_READY_WAIT_SECONDS, TimeUnit.SECONDS);
            if (!tessDataReady || released.get() || bitmap.isRecycled()) {
                return "";
            }
            File baseDir = context.getExternalFilesDir(null);
            if (baseDir == null) return "";
            File tessDir = new File(baseDir, "tesseract");
            File trainedData = new File(tessDir, "tessdata/eng.traineddata");
            if (!trainedData.exists() || trainedData.length() == 0) {
                return "";
            }

            String dataPath = tessDir.getAbsolutePath() + "/";
            tessBaseAPI = new TessBaseAPI();
            boolean initSuccess = tessBaseAPI.init(dataPath, "eng");
            if (!initSuccess) {
                Log.e(TAG, "Tesseract initialization failed");
                return "";
            }

            tessBaseAPI.setImage(bitmap);
            String text = tessBaseAPI.getUTF8Text();
            return text != null ? text : "";
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return "";
        } catch (Exception e) {
            Log.e(TAG, "Tesseract error: " + e.getMessage());
            return "";
        } finally {
            if (tessBaseAPI != null) {
                try {
                    tessBaseAPI.end();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private String combineText(String mlKit, String tess) {
        if (TextUtils.isEmpty(mlKit)) return tess != null ? tess : "";
        if (TextUtils.isEmpty(tess)) return mlKit;

        Set<String> seen = new HashSet<>();
        for (String line : mlKit.split("\\r?\\n")) {
            String key = line.trim().toLowerCase(Locale.ROOT);
            if (!key.isEmpty()) {
                seen.add(key);
            }
        }

        StringBuilder sb = new StringBuilder(mlKit);
        for (String line : tess.split("\\r?\\n")) {
            String trimmed = line.trim();
            String key = trimmed.toLowerCase(Locale.ROOT);
            if (!key.isEmpty() && seen.add(key)) {
                sb.append("\n").append(trimmed);
            }
        }
        return sb.toString();
    }

    private void closeMlKitOnce() {
        if (mlKitClosed.compareAndSet(false, true)) {
            try {
                mlKitRecognizer.close();
            } catch (Exception ignored) {
            }
        }
    }

    public void release() {
        released.set(true);
        if (!executorService.isShutdown()) {
            executorService.shutdown();
        }
        if (activeJobs.get() == 0) {
            closeMlKitOnce();
        }
    }
}