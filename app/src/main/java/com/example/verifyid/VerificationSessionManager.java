package com.example.verifyid;

import android.graphics.Bitmap;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class VerificationSessionManager {

    private static final int MAX_ACTIVE_SESSIONS = 3;
    private static final Object LOCK = new Object();

    public static class SessionData {
        public String sessionId;
        public long ownerUserId = -1L;
        public long documentId = -1L;
        public String docName = "Document";
        public String imageUriStr = "";
        public volatile Bitmap docBitmap = null;
        public volatile Bitmap liveFaceBitmap = null;
        public DatabaseHelper.OcrRecordModel ocrRecord = null;
        public ForgeryAnalysisResult forgeryResult = null;
        public AuthenticityVerificationResult authResult = null;
        public FaceMatchingManager.FaceVerificationResult faceResult = null;
        public CrossVerificationResult crossResult = null;
        public RiskScoringManager.RiskScoreResult riskResult = null;
        public XAIExplanationManager.XAIReport xaiReport = null;
        public volatile boolean livenessPassed = false;

        public boolean qrVerified = false;
        public boolean qrCryptoVerified = false;
        public String qrRawPayload = "";
        public boolean hasValidationExtra = false;
        public boolean isDocumentValid = false;
        public String validationStatus = "";
        public String validationReason = "";
        public long createdAtMs = System.currentTimeMillis();
    }

    private static final LinkedHashMap<String, SessionData> activeSessions =
            new LinkedHashMap<>(8, 0.75f, true);

    public static boolean isPlaceholderSessionId(String sessionId) {
        if (TextUtils.isEmpty(sessionId)) {
            return true;
        }
        String upper = sessionId.trim().toUpperCase(Locale.ROOT);
        return "OCR_SESSION".equals(upper)
                || "DEFAULT".equals(upper)
                || "UNKNOWN".equals(upper)
                || "NONE".equals(upper);
    }

    public static SessionData getSession(String sessionId) {
        if (TextUtils.isEmpty(sessionId)) {
            return null;
        }
        synchronized (LOCK) {
            return activeSessions.get(sessionId);
        }
    }

    public static SessionData getSession(String sessionId, long expectedOwnerUserId) {
        if (TextUtils.isEmpty(sessionId) || expectedOwnerUserId <= 0) {
            return null;
        }
        synchronized (LOCK) {
            SessionData data = activeSessions.get(sessionId);
            if (data == null || data.ownerUserId != expectedOwnerUserId) {
                return null;
            }
            return data;
        }
    }

    public static SessionData createOrGetSession(String sessionId) {
        return createOrGetSession(sessionId, -1L);
    }

    public static SessionData createOrGetSession(String sessionId, long ownerUserId) {
        String safeId = !TextUtils.isEmpty(sessionId)
                ? sessionId
                : "session_" + UUID.randomUUID();
        synchronized (LOCK) {
            SessionData data = activeSessions.get(safeId);
            if (data != null && ownerUserId > 0 && data.ownerUserId > 0 && data.ownerUserId != ownerUserId) {
                // Never share session state across different signed-in users
                activeSessions.remove(safeId);
                data = null;
            }
            if (data == null) {
                data = new SessionData();
                data.sessionId = safeId;
                data.ownerUserId = ownerUserId;
                activeSessions.put(safeId, data);
                evictOldestIfNeeded();
            } else if (ownerUserId > 0 && data.ownerUserId <= 0) {
                data.ownerUserId = ownerUserId;
            }
            return data;
        }
    }

    public static void clearSession(String sessionId) {
        if (TextUtils.isEmpty(sessionId)) {
            return;
        }
        synchronized (LOCK) {
            activeSessions.remove(sessionId);
        }
    }

    public static void clearSessionsForUser(long userId) {
        if (userId <= 0) {
            return;
        }
        synchronized (LOCK) {
            List<String> keysToRemove = new ArrayList<>();
            for (Map.Entry<String, SessionData> entry : activeSessions.entrySet()) {
                SessionData data = entry.getValue();
                if (data == null || data.ownerUserId == userId) {
                    keysToRemove.add(entry.getKey());
                }
            }
            for (String key : keysToRemove) {
                activeSessions.remove(key);
            }
        }
    }

    public static void clearAllSessions() {
        synchronized (LOCK) {
            activeSessions.clear();
        }
    }

    private static void evictOldestIfNeeded() {
        if (activeSessions.size() <= MAX_ACTIVE_SESSIONS) {
            return;
        }
        List<String> keysToDrop = new ArrayList<>();
        int excess = activeSessions.size() - MAX_ACTIVE_SESSIONS;
        for (String key : activeSessions.keySet()) {
            if (excess <= 0) {
                break;
            }
            keysToDrop.add(key);
            excess--;
        }
        for (String key : keysToDrop) {
            activeSessions.remove(key);
        }
    }
}