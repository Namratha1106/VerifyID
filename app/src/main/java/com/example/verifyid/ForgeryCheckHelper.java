package com.example.verifyid;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.TextUtils;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class ForgeryCheckHelper {

    private static final String ENDPOINT = "https://api.sightengine.com/1.0/check.json";
    private static final int MAX_UPLOAD_BYTES = 8 * 1024 * 1024;
    private static final int MAX_BITMAP_SIDE = 1600;

    public static class Result {
        public final boolean success;
        public final double aiGeneratedScore; // 0.0 (likely real) to 1.0 (likely AI-generated/edited)
        public final String riskLevel;        // LOW, MEDIUM, HIGH, or ERROR
        public final String message;

        public Result(boolean success, double aiGeneratedScore, String riskLevel, String message) {
            this.success = success;
            this.aiGeneratedScore = aiGeneratedScore;
            this.riskLevel = riskLevel;
            this.message = message;
        }
    }

    public static Result checkAiGeneratedImage(
            Context context,
            Uri imageUri,
            Bitmap fallbackBitmap,
            String apiUser,
            String apiSecret
    ) {
        if (TextUtils.isEmpty(apiUser) || TextUtils.isEmpty(apiSecret)) {
            return new Result(false, -1, "ERROR", "Sightengine keys missing in local.properties");
        }

        try {
            if (imageUri != null) {
                String mime = context.getContentResolver().getType(imageUri);
                if (isSupportedImageMime(mime)) {
                    byte[] rawBytes = readUriBytes(context, imageUri, MAX_UPLOAD_BYTES);
                    if (rawBytes != null && rawBytes.length > 0) {
                        String ext = extensionForMime(mime);
                        return postToSightengine(rawBytes, "document." + ext, mime, apiUser, apiSecret);
                    }
                }
            }
        } catch (IOException ignored) {
            // Fall through to JPEG-compressed bitmap if URI stream is unreadable or > 8 MB
        }

        if (fallbackBitmap != null && !fallbackBitmap.isRecycled()) {
            return checkAiGeneratedBitmap(fallbackBitmap, apiUser, apiSecret);
        }

        return new Result(false, -1, "ERROR", "Could not read image bytes");
    }

    public static Result checkAiGeneratedBitmap(Bitmap bitmap, String apiUser, String apiSecret) {
        if (TextUtils.isEmpty(apiUser) || TextUtils.isEmpty(apiSecret)) {
            return new Result(false, -1, "ERROR", "Sightengine keys missing in local.properties");
        }
        if (bitmap == null || bitmap.isRecycled()) {
            return new Result(false, -1, "ERROR", "No image frame available");
        }
        if (bitmap.getWidth() < 8 || bitmap.getHeight() < 8) {
            return new Result(false, -1, "ERROR", "Image too small for Sightengine");
        }

        Bitmap scaled = bitmap;
        boolean createdScaled = false;
        try {
            int maxSide = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (maxSide > MAX_BITMAP_SIDE) {
                float ratio = MAX_BITMAP_SIDE / (float) maxSide;
                int w = Math.max(1, Math.round(bitmap.getWidth() * ratio));
                int h = Math.max(1, Math.round(bitmap.getHeight() * ratio));
                scaled = Bitmap.createScaledBitmap(bitmap, w, h, true);
                createdScaled = (scaled != bitmap);
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 92, baos)) {
                return new Result(false, -1, "ERROR", "Failed to compress document image");
            }
            return postToSightengine(baos.toByteArray(), "document.jpg", "image/jpeg", apiUser, apiSecret);
        } catch (Exception e) {
            return new Result(false, -1, "ERROR", e.getMessage() != null ? e.getMessage() : "Encoding error");
        } finally {
            if (createdScaled && scaled != null && !scaled.isRecycled()) {
                scaled.recycle();
            }
        }
    }

    private static Result postToSightengine(
            byte[] imageBytes,
            String fileName,
            String mimeType,
            String apiUser,
            String apiSecret
    ) {
        String boundary = "----VerifyIdBoundary" + System.currentTimeMillis();
        HttpURLConnection conn = null;

        try {
            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

            try (DataOutputStream out = new DataOutputStream(conn.getOutputStream())) {
                writeFormField(out, boundary, "models", "genai");
                writeFormField(out, boundary, "api_user", apiUser);
                writeFormField(out, boundary, "api_secret", apiSecret);
                writeFileField(out, boundary, "media", fileName, mimeType, imageBytes);
                out.writeBytes("--" + boundary + "--\r\n");
                out.flush();
            }

            int code = conn.getResponseCode();
            InputStream stream = (code >= 200 && code < 300)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String body = readStream(stream);

            if (code == 429) {
                return new Result(false, -1, "ERROR", "Sightengine rate limit hit (HTTP 429). Wait a second and retry.");
            }
            if (code < 200 || code >= 300) {
                String apiMsg = extractErrorMessage(body);
                return new Result(false, -1, "ERROR",
                        !TextUtils.isEmpty(apiMsg) ? apiMsg : ("HTTP " + code));
            }

            JSONObject json = new JSONObject(body);
            if (!"success".equalsIgnoreCase(json.optString("status", ""))) {
                String apiMsg = extractErrorMessage(body);
                return new Result(false, -1, "ERROR",
                        !TextUtils.isEmpty(apiMsg) ? apiMsg : "Sightengine returned failure");
            }

            JSONObject typeObj = json.optJSONObject("type");
            if (typeObj == null || !typeObj.has("ai_generated")) {
                return new Result(false, -1, "ERROR", "Missing ai_generated score in response");
            }

            double score = typeObj.getDouble("ai_generated");
            int pct = (int) Math.round(score * 100.0);

            if (score >= 0.70) {
                return new Result(true, score, "HIGH", "Likely AI-generated/edited (" + pct + "%)");
            } else if (score >= 0.40) {
                return new Result(true, score, "MEDIUM", "Suspicious AI signal (" + pct + "%)");
            } else {
                return new Result(true, score, "LOW", "Clean — low AI signal (" + pct + "%)");
            }

        } catch (Exception e) {
            return new Result(false, -1, "ERROR",
                    e.getMessage() != null ? e.getMessage() : "Network error");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean isSupportedImageMime(String mime) {
        if (TextUtils.isEmpty(mime)) return false;
        String lower = mime.toLowerCase(Locale.ROOT);
        return lower.equals("image/jpeg")
                || lower.equals("image/png")
                || lower.equals("image/webp")
                || lower.equals("image/bmp");
    }

    private static String extensionForMime(String mime) {
        if (mime == null) return "jpg";
        switch (mime.toLowerCase(Locale.ROOT)) {
            case "image/png":
                return "png";
            case "image/webp":
                return "webp";
            case "image/bmp":
                return "bmp";
            default:
                return "jpg";
        }
    }

    private static String extractErrorMessage(String body) {
        if (TextUtils.isEmpty(body)) return "";
        try {
            JSONObject obj = new JSONObject(body);
            JSONObject err = obj.optJSONObject("error");
            if (err != null) {
                return err.optString("message", "");
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static void writeFormField(DataOutputStream out, String boundary, String name, String value)
            throws IOException {
        out.writeBytes("--" + boundary + "\r\n");
        out.writeBytes("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n");
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.writeBytes("\r\n");
    }

    private static void writeFileField(
            DataOutputStream out, String boundary, String fieldName,
            String fileName, String mimeType, byte[] data
    ) throws IOException {
        out.writeBytes("--" + boundary + "\r\n");
        out.writeBytes("Content-Disposition: form-data; name=\"" + fieldName
                + "\"; filename=\"" + fileName + "\"\r\n");
        out.writeBytes("Content-Type: " + mimeType + "\r\n\r\n");
        out.write(data);
        out.writeBytes("\r\n");
    }

    private static byte[] readUriBytes(Context context, Uri uri, int maxBytes) throws IOException {
        try (InputStream is = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            if (is == null) return null;
            byte[] chunk = new byte[8192];
            int total = 0;
            int read;
            while ((read = is.read(chunk)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Image exceeds upload limit");
                }
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    private static String readStream(InputStream is) throws IOException {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }
}