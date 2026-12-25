package com.example.verifyid;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Build;
import android.text.TextUtils;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "verifyid.db";
    private static final int DATABASE_VERSION = 6;

    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int PBKDF2_SALT_BYTES = 16;
    private static final int PBKDF2_KEY_BITS = 256;

    public static final String TABLE_HISTORY = "history";
    public static final String COLUMN_ID = "id";
    public static final String COLUMN_DOCUMENT = "document";
    public static final String COLUMN_DATE = "date";
    public static final String COLUMN_SCORE = "score";
    public static final String COLUMN_STATUS = "status";

    public static final String TABLE_USERS = "users";
    public static final String COLUMN_USER_ID = "user_id";
    public static final String COLUMN_USER_NAME = "full_name";
    public static final String COLUMN_USER_EMAIL = "email";
    public static final String COLUMN_USER_MOBILE = "mobile";
    public static final String COLUMN_USER_PASSWORD = "password_hash";

    public static final String TABLE_DOCUMENTS = "documents";
    public static final String COLUMN_DOC_ID = "document_id";
    public static final String COLUMN_DOC_USER_ID = "user_id";
    public static final String COLUMN_DOC_SESSION_ID = "session_id";
    public static final String COLUMN_DOC_TYPE = "document_type";
    public static final String COLUMN_DOC_FILE_REF = "file_reference";
    public static final String COLUMN_DOC_FILE_FORMAT = "file_format";
    public static final String COLUMN_DOC_DATE = "upload_date";
    public static final String COLUMN_DOC_UPLOAD_STATUS = "upload_status";
    public static final String COLUMN_DOC_VERIFICATION_STATUS = "verification_status";
    public static final String COLUMN_DOC_RISK_SCORE = "risk_score";
    public static final String COLUMN_DOC_RISK_LABEL = "risk_label";

    public static final String TABLE_OCR = "document_ocr";
    public static final String COLUMN_OCR_ID = "ocr_id";
    public static final String COLUMN_OCR_DOC_ID = "document_id";
    public static final String COLUMN_OCR_RAW_TEXT = "raw_text";
    public static final String COLUMN_OCR_NAME = "extracted_name";
    public static final String COLUMN_OCR_DOB = "extracted_dob";
    public static final String COLUMN_OCR_DOC_NUMBER = "extracted_doc_number";
    public static final String COLUMN_OCR_ADDRESS = "extracted_address";
    public static final String COLUMN_OCR_EXTRAS = "extracted_extras";
    public static final String COLUMN_OCR_STATUS = "ocr_status";

    private static volatile DatabaseHelper instance;
    private final Context appContext;

    public static DatabaseHelper getInstance(Context context) {
        if (instance == null) {
            synchronized (DatabaseHelper.class) {
                if (instance == null) {
                    instance = new DatabaseHelper(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public static class HistoryRecord {
        public long id;
        public String document;
        public String date;
        public int score;
        public String status;

        public HistoryRecord(long id, String document, String date, int score, String status) {
            this.id = id;
            this.document = document;
            this.date = date;
            this.score = score;
            this.status = status;
        }
    }

    public static class ScannedDocumentSummary {
        public final long documentId;
        public final String documentType;
        public final String holderName;
        public final String uploadDate;
        public final String verificationStatus;
        public final String ocrStatus;
        public final int riskScore; // -1 if not yet scored
        public final String riskLabel;

        public ScannedDocumentSummary(long documentId, String documentType, String holderName,
                                      String uploadDate, String verificationStatus, String ocrStatus) {
            this(documentId, documentType, holderName, uploadDate, verificationStatus, ocrStatus, -1, null);
        }

        public ScannedDocumentSummary(long documentId, String documentType, String holderName,
                                      String uploadDate, String verificationStatus, String ocrStatus,
                                      int riskScore, String riskLabel) {
            this.documentId = documentId;
            this.documentType = documentType;
            this.holderName = holderName;
            this.uploadDate = uploadDate;
            this.verificationStatus = verificationStatus;
            this.ocrStatus = ocrStatus;
            this.riskScore = riskScore;
            this.riskLabel = riskLabel;
        }
    }

    public static class UserRecordModel {
        public long id;
        public String fullName;
        public String email;
        public String mobile;

        public UserRecordModel(long id, String fullName, String email, String mobile) {
            this.id = id;
            this.fullName = fullName;
            this.email = email;
            this.mobile = mobile;
        }
    }

    public static class DocumentRecordModel {
        public long documentId;
        public long userId;
        public String sessionId;
        public String documentType;
        public String fileReference;
        public String fileFormat;
        public String uploadDate;
        public String uploadStatus;
        public String verificationStatus;
        public int riskScore; // -1 if not yet scored
        public String riskLabel;

        public DocumentRecordModel(long documentId, long userId, String sessionId, String documentType,
                                   String fileReference, String fileFormat, String uploadDate,
                                   String uploadStatus, String verificationStatus) {
            this(documentId, userId, sessionId, documentType, fileReference, fileFormat,
                    uploadDate, uploadStatus, verificationStatus, -1, null);
        }

        public DocumentRecordModel(long documentId, long userId, String sessionId, String documentType,
                                   String fileReference, String fileFormat, String uploadDate,
                                   String uploadStatus, String verificationStatus,
                                   int riskScore, String riskLabel) {
            this.documentId = documentId;
            this.userId = userId;
            this.sessionId = sessionId;
            this.documentType = documentType;
            this.fileReference = fileReference;
            this.fileFormat = fileFormat;
            this.uploadDate = uploadDate;
            this.uploadStatus = uploadStatus;
            this.verificationStatus = verificationStatus;
            this.riskScore = riskScore;
            this.riskLabel = riskLabel;
        }
    }

    public static class OcrRecordModel {
        public long ocrId;
        public long documentId;
        public String rawText;
        public String extractedName;
        public String extractedDob;
        public String extractedDocNumber;
        public String extractedAddress;
        public String extractedExtras;
        public String ocrStatus;

        public OcrRecordModel(long ocrId, long documentId, String rawText, String extractedName,
                              String extractedDob, String extractedDocNumber, String extractedAddress,
                              String extractedExtras, String ocrStatus) {
            this.ocrId = ocrId;
            this.documentId = documentId;
            this.rawText = rawText;
            this.extractedName = extractedName;
            this.extractedDob = extractedDob;
            this.extractedDocNumber = extractedDocNumber;
            this.extractedAddress = extractedAddress;
            this.extractedExtras = extractedExtras;
            this.ocrStatus = ocrStatus;
        }
    }

    public DatabaseHelper(Context context) {
        super(context.getApplicationContext(), DATABASE_NAME, null, DATABASE_VERSION);
        this.appContext = context.getApplicationContext();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_HISTORY + " (" +
                COLUMN_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COLUMN_DOCUMENT + " TEXT, " +
                COLUMN_DATE + " TEXT, " +
                COLUMN_SCORE + " INTEGER, " +
                COLUMN_STATUS + " TEXT)");

        db.execSQL("CREATE TABLE " + TABLE_USERS + " (" +
                COLUMN_USER_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COLUMN_USER_NAME + " TEXT, " +
                COLUMN_USER_EMAIL + " TEXT UNIQUE, " +
                COLUMN_USER_MOBILE + " TEXT UNIQUE, " +
                COLUMN_USER_PASSWORD + " TEXT)");

        db.execSQL("CREATE TABLE " + TABLE_DOCUMENTS + " (" +
                COLUMN_DOC_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COLUMN_DOC_USER_ID + " INTEGER, " +
                COLUMN_DOC_SESSION_ID + " TEXT, " +
                COLUMN_DOC_TYPE + " TEXT, " +
                COLUMN_DOC_FILE_REF + " TEXT, " +
                COLUMN_DOC_FILE_FORMAT + " TEXT, " +
                COLUMN_DOC_DATE + " TEXT, " +
                COLUMN_DOC_UPLOAD_STATUS + " TEXT, " +
                COLUMN_DOC_VERIFICATION_STATUS + " TEXT, " +
                COLUMN_DOC_RISK_SCORE + " INTEGER DEFAULT -1, " +
                COLUMN_DOC_RISK_LABEL + " TEXT)");

        db.execSQL("CREATE TABLE " + TABLE_OCR + " (" +
                COLUMN_OCR_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COLUMN_OCR_DOC_ID + " INTEGER, " +
                COLUMN_OCR_RAW_TEXT + " TEXT, " +
                COLUMN_OCR_NAME + " TEXT, " +
                COLUMN_OCR_DOB + " TEXT, " +
                COLUMN_OCR_DOC_NUMBER + " TEXT, " +
                COLUMN_OCR_ADDRESS + " TEXT, " +
                COLUMN_OCR_EXTRAS + " TEXT, " +
                COLUMN_OCR_STATUS + " TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 5) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_DOCUMENTS + " (" +
                    COLUMN_DOC_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    COLUMN_DOC_USER_ID + " INTEGER, " +
                    COLUMN_DOC_SESSION_ID + " TEXT, " +
                    COLUMN_DOC_TYPE + " TEXT, " +
                    COLUMN_DOC_FILE_REF + " TEXT, " +
                    COLUMN_DOC_FILE_FORMAT + " TEXT, " +
                    COLUMN_DOC_DATE + " TEXT, " +
                    COLUMN_DOC_UPLOAD_STATUS + " TEXT, " +
                    COLUMN_DOC_VERIFICATION_STATUS + " TEXT)");
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_OCR + " (" +
                    COLUMN_OCR_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    COLUMN_OCR_DOC_ID + " INTEGER, " +
                    COLUMN_OCR_RAW_TEXT + " TEXT, " +
                    COLUMN_OCR_NAME + " TEXT, " +
                    COLUMN_OCR_DOB + " TEXT, " +
                    COLUMN_OCR_DOC_NUMBER + " TEXT, " +
                    COLUMN_OCR_ADDRESS + " TEXT, " +
                    COLUMN_OCR_EXTRAS + " TEXT, " +
                    COLUMN_OCR_STATUS + " TEXT)");
            addColumnIfMissing(db, TABLE_DOCUMENTS, COLUMN_DOC_SESSION_ID, "TEXT");
        }
        if (oldVersion < 6) {
            addColumnIfMissing(db, TABLE_DOCUMENTS, COLUMN_DOC_RISK_SCORE, "INTEGER DEFAULT -1");
            addColumnIfMissing(db, TABLE_DOCUMENTS, COLUMN_DOC_RISK_LABEL, "TEXT");
        }
    }

    private void addColumnIfMissing(SQLiteDatabase db, String table, String column, String columnDef) {
        boolean exists = false;
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            int nameIdx = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (nameIdx != -1 && column.equalsIgnoreCase(cursor.getString(nameIdx))) {
                    exists = true;
                    break;
                }
            }
        }
        if (!exists) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + columnDef);
        }
    }

    // -------------------------------------------------------------------------
    // PASSWORD HASHING (Salted PBKDF2, zero plaintext fallback)
    // -------------------------------------------------------------------------
    public static String hashPassword(String password) {
        if (TextUtils.isEmpty(password)) {
            throw new IllegalArgumentException("Password cannot be empty");
        }
        try {
            String algo = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    ? "PBKDF2WithHmacSHA256"
                    : "PBKDF2WithHmacSHA1";
            byte[] salt = new byte[PBKDF2_SALT_BYTES];
            new SecureRandom().nextBytes(salt);

            PBEKeySpec spec = new PBEKeySpec(
                    password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS);
            byte[] hash = SecretKeyFactory.getInstance(algo).generateSecret(spec).getEncoded();
            spec.clearPassword();

            return algo + "$" + PBKDF2_ITERATIONS + "$"
                    + Base64.encodeToString(salt, Base64.NO_WRAP) + "$"
                    + Base64.encodeToString(hash, Base64.NO_WRAP);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Secure password hashing unavailable", e);
        }
    }

    public static boolean verifyPassword(String password, String storedHash) {
        if (TextUtils.isEmpty(password) || TextUtils.isEmpty(storedHash)) {
            return false;
        }
        String[] parts = storedHash.split("\\$");
        if (parts.length != 4) {
            return false;
        }
        String algo = parts[0];
        if (!"PBKDF2WithHmacSHA256".equals(algo) && !"PBKDF2WithHmacSHA1".equals(algo)) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            if (iterations <= 0 || iterations > 1_000_000) {
                return false;
            }
            byte[] salt = Base64.decode(parts[2], Base64.NO_WRAP);
            byte[] expected = Base64.decode(parts[3], Base64.NO_WRAP);

            PBEKeySpec spec = new PBEKeySpec(
                    password.toCharArray(), salt, iterations, expected.length * 8);
            byte[] actual = SecretKeyFactory.getInstance(algo).generateSecret(spec).getEncoded();
            spec.clearPassword();
            return MessageDigest.isEqual(actual, expected);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isLegacyUnsaltedSha256Match(String password, String storedHash) {
        if (TextUtils.isEmpty(password) || TextUtils.isEmpty(storedHash)) {
            return false;
        }
        if (!storedHash.matches("^[0-9a-fA-F]{64}$")) {
            return false;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(password.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder(64);
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return MessageDigest.isEqual(
                    hexString.toString().getBytes(StandardCharsets.UTF_8),
                    storedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            return false;
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeMobile(String mobile) {
        return mobile == null ? "" : mobile.trim();
    }

    // -------------------------------------------------------------------------
    // USERS
    // -------------------------------------------------------------------------
    public boolean registerUser(String fullName, String email, String mobile, String password) {
        if (TextUtils.isEmpty(fullName) || TextUtils.isEmpty(email)
                || TextUtils.isEmpty(mobile) || TextUtils.isEmpty(password)) {
            return false;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COLUMN_USER_NAME, fullName.trim());
        values.put(COLUMN_USER_EMAIL, normalizeEmail(email));
        values.put(COLUMN_USER_MOBILE, normalizeMobile(mobile));
        values.put(COLUMN_USER_PASSWORD, hashPassword(password));
        long result = db.insert(TABLE_USERS, null, values);
        return result != -1;
    }

    public boolean isEmailExists(String email) {
        if (TextUtils.isEmpty(email)) return false;
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT 1 FROM " + TABLE_USERS + " WHERE LOWER(" + COLUMN_USER_EMAIL + ") = ? LIMIT 1",
                new String[]{normalizeEmail(email)})) {
            return cursor.moveToFirst();
        }
    }

    public boolean isMobileExists(String mobile) {
        if (TextUtils.isEmpty(mobile)) return false;
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT 1 FROM " + TABLE_USERS + " WHERE " + COLUMN_USER_MOBILE + " = ? LIMIT 1",
                new String[]{normalizeMobile(mobile)})) {
            return cursor.moveToFirst();
        }
    }

    public boolean checkAccountExists(String emailOrMobile) {
        if (TextUtils.isEmpty(emailOrMobile)) return false;
        String trimmed = emailOrMobile.trim();
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT 1 FROM " + TABLE_USERS + " WHERE LOWER(" + COLUMN_USER_EMAIL + ") = ? OR " +
                        COLUMN_USER_MOBILE + " = ? LIMIT 1",
                new String[]{normalizeEmail(trimmed), trimmed})) {
            return cursor.moveToFirst();
        }
    }

    public UserRecordModel authenticateUser(String emailOrMobile, String password) {
        if (TextUtils.isEmpty(emailOrMobile) || TextUtils.isEmpty(password)) {
            return null;
        }
        String trimmed = emailOrMobile.trim();
        String normalizedEmail = normalizeEmail(trimmed);

        long id = -1;
        String name = null;
        String email = null;
        String mobile = null;
        String storedHash = null;

        SQLiteDatabase readDb = this.getReadableDatabase();
        try (Cursor cursor = readDb.rawQuery(
                "SELECT " + COLUMN_USER_ID + ", " + COLUMN_USER_NAME + ", " +
                        COLUMN_USER_EMAIL + ", " + COLUMN_USER_MOBILE + ", " + COLUMN_USER_PASSWORD +
                        " FROM " + TABLE_USERS +
                        " WHERE LOWER(" + COLUMN_USER_EMAIL + ") = ? OR " + COLUMN_USER_MOBILE + " = ? LIMIT 1",
                new String[]{normalizedEmail, trimmed})) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            id = cursor.getLong(0);
            name = cursor.getString(1);
            email = cursor.getString(2);
            mobile = cursor.getString(3);
            storedHash = cursor.getString(4);
        }

        if (verifyPassword(password, storedHash)) {
            return new UserRecordModel(id, name, email, mobile);
        }

        // Seamless one-time upgrade from legacy unsalted SHA-256 hashes.
        if (isLegacyUnsaltedSha256Match(password, storedHash)) {
            ContentValues upgrade = new ContentValues();
            upgrade.put(COLUMN_USER_PASSWORD, hashPassword(password));
            getWritableDatabase().update(TABLE_USERS, upgrade, COLUMN_USER_ID + " = ?",
                    new String[]{String.valueOf(id)});
            return new UserRecordModel(id, name, email, mobile);
        }

        return null;
    }

    // -------------------------------------------------------------------------
    // DOCUMENTS
    // -------------------------------------------------------------------------
    public long saveDocumentRecord(long userId, String sessionId, String docType, String fileRef,
                                   String fileFormat, String uploadDate, String uploadStatus,
                                   String verificationStatus) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COLUMN_DOC_USER_ID, userId);
        values.put(COLUMN_DOC_SESSION_ID, sessionId);
        values.put(COLUMN_DOC_TYPE, docType);
        values.put(COLUMN_DOC_FILE_REF, fileRef);
        values.put(COLUMN_DOC_FILE_FORMAT, fileFormat);
        values.put(COLUMN_DOC_DATE, uploadDate);
        values.put(COLUMN_DOC_UPLOAD_STATUS, uploadStatus);
        values.put(COLUMN_DOC_VERIFICATION_STATUS, verificationStatus);
        values.put(COLUMN_DOC_RISK_SCORE, -1);
        return db.insert(TABLE_DOCUMENTS, null, values);
    }

    public void updateDocumentVerificationStatus(long documentId, String resolvedDocType,
                                                 String verificationStatus) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        if (!TextUtils.isEmpty(resolvedDocType) && !"Unknown Document".equalsIgnoreCase(resolvedDocType)) {
            values.put(COLUMN_DOC_TYPE, resolvedDocType);
        }
        values.put(COLUMN_DOC_VERIFICATION_STATUS, verificationStatus);
        db.update(TABLE_DOCUMENTS, values, COLUMN_DOC_ID + " = ?",
                new String[]{String.valueOf(documentId)});
    }

    public int updateDocumentVerificationStatus(long documentId, long userId,
                                                String resolvedDocType, String verificationStatus) {
        if (userId <= 0) return 0;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        if (!TextUtils.isEmpty(resolvedDocType) && !"Unknown Document".equalsIgnoreCase(resolvedDocType)) {
            values.put(COLUMN_DOC_TYPE, resolvedDocType);
        }
        values.put(COLUMN_DOC_VERIFICATION_STATUS, verificationStatus);
        return db.update(TABLE_DOCUMENTS, values,
                COLUMN_DOC_ID + " = ? AND " + COLUMN_DOC_USER_ID + " = ?",
                new String[]{String.valueOf(documentId), String.valueOf(userId)});
    }

    public int updateDocumentVerificationResult(long documentId, long userId, String resolvedDocType,
                                                String verificationStatus, int riskScore, String riskLabel) {
        if (userId <= 0) return 0;
        int clampedScore = Math.max(-1, Math.min(100, riskScore));
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        if (!TextUtils.isEmpty(resolvedDocType) && !"Unknown Document".equalsIgnoreCase(resolvedDocType)) {
            values.put(COLUMN_DOC_TYPE, resolvedDocType);
        }
        values.put(COLUMN_DOC_VERIFICATION_STATUS, verificationStatus);
        values.put(COLUMN_DOC_RISK_SCORE, clampedScore);
        values.put(COLUMN_DOC_RISK_LABEL, riskLabel);
        return db.update(TABLE_DOCUMENTS, values,
                COLUMN_DOC_ID + " = ? AND " + COLUMN_DOC_USER_ID + " = ?",
                new String[]{String.valueOf(documentId), String.valueOf(userId)});
    }

    /**
     * Scopes automatically to the active session user to eliminate cross-user data leaks
     * for older callers until DashboardActivity and HistoryActivity pass userId explicitly.
     */
    @Deprecated
    public List<ScannedDocumentSummary> getAllScannedDocuments() {
        long activeUserId = new SessionManager(appContext).getUserId();
        return getAllScannedDocuments(activeUserId);
    }

    public List<ScannedDocumentSummary> getAllScannedDocuments(long userId) {
        List<ScannedDocumentSummary> list = new ArrayList<>();
        if (userId <= 0) {
            return list;
        }
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT d." + COLUMN_DOC_ID + ", " +
                "d." + COLUMN_DOC_TYPE + ", " +
                "d." + COLUMN_DOC_DATE + ", " +
                "d." + COLUMN_DOC_VERIFICATION_STATUS + ", " +
                "o." + COLUMN_OCR_NAME + ", " +
                "o." + COLUMN_OCR_STATUS + ", " +
                "d." + COLUMN_DOC_RISK_SCORE + ", " +
                "d." + COLUMN_DOC_RISK_LABEL +
                " FROM " + TABLE_DOCUMENTS + " d " +
                " LEFT JOIN " + TABLE_OCR + " o ON d." + COLUMN_DOC_ID + " = o." + COLUMN_OCR_DOC_ID +
                " WHERE d." + COLUMN_DOC_USER_ID + " = ?" +
                " ORDER BY d." + COLUMN_DOC_ID + " DESC";

        try (Cursor cursor = db.rawQuery(query, new String[]{String.valueOf(userId)})) {
            while (cursor.moveToNext()) {
                long docId = cursor.getLong(0);
                String docType = cursor.getString(1);
                String date = cursor.getString(2);
                String verStatus = cursor.getString(3);
                String holderName = cursor.getString(4);
                String ocrStatus = cursor.getString(5);
                int riskScore = cursor.isNull(6) ? -1 : cursor.getInt(6);
                String riskLabel = cursor.getString(7);
                list.add(new ScannedDocumentSummary(
                        docId, docType, holderName, date, verStatus, ocrStatus, riskScore, riskLabel));
            }
        }
        return list;
    }

    public boolean deleteDocumentById(long documentId) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_OCR, COLUMN_OCR_DOC_ID + " = ?", new String[]{String.valueOf(documentId)});
            int rowsDeleted = db.delete(TABLE_DOCUMENTS, COLUMN_DOC_ID + " = ?",
                    new String[]{String.valueOf(documentId)});
            db.setTransactionSuccessful();
            return rowsDeleted > 0;
        } finally {
            db.endTransaction();
        }
    }

    public boolean deleteDocumentById(long documentId, long userId) {
        if (userId <= 0) return false;
        SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            int rowsDeleted = db.delete(TABLE_DOCUMENTS,
                    COLUMN_DOC_ID + " = ? AND " + COLUMN_DOC_USER_ID + " = ?",
                    new String[]{String.valueOf(documentId), String.valueOf(userId)});
            if (rowsDeleted > 0) {
                db.delete(TABLE_OCR, COLUMN_OCR_DOC_ID + " = ?",
                        new String[]{String.valueOf(documentId)});
            }
            db.setTransactionSuccessful();
            return rowsDeleted > 0;
        } finally {
            db.endTransaction();
        }
    }

    public List<DocumentRecordModel> getDocumentsForUser(long userId) {
        List<DocumentRecordModel> list = new ArrayList<>();
        if (userId <= 0) return list;
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_DOCUMENTS + " WHERE " + COLUMN_DOC_USER_ID +
                        " = ? ORDER BY " + COLUMN_DOC_ID + " DESC",
                new String[]{String.valueOf(userId)})) {
            while (cursor.moveToNext()) {
                list.add(readDocumentRow(cursor));
            }
        }
        return list;
    }

    public List<DocumentRecordModel> getDocumentsForSession(String sessionId) {
        List<DocumentRecordModel> list = new ArrayList<>();
        if (TextUtils.isEmpty(sessionId)) return list;
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_DOCUMENTS + " WHERE " + COLUMN_DOC_SESSION_ID +
                        " = ? ORDER BY " + COLUMN_DOC_ID + " DESC",
                new String[]{sessionId})) {
            while (cursor.moveToNext()) {
                list.add(readDocumentRow(cursor));
            }
        }
        return list;
    }

    public List<DocumentRecordModel> getDocumentsForSession(String sessionId, long userId) {
        List<DocumentRecordModel> list = new ArrayList<>();
        if (TextUtils.isEmpty(sessionId) || userId <= 0) return list;
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_DOCUMENTS +
                        " WHERE " + COLUMN_DOC_SESSION_ID + " = ? AND " + COLUMN_DOC_USER_ID + " = ?" +
                        " ORDER BY " + COLUMN_DOC_ID + " DESC",
                new String[]{sessionId, String.valueOf(userId)})) {
            while (cursor.moveToNext()) {
                list.add(readDocumentRow(cursor));
            }
        }
        return list;
    }

    public DocumentRecordModel getDocumentById(long documentId) {
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_DOCUMENTS + " WHERE " + COLUMN_DOC_ID + " = ? LIMIT 1",
                new String[]{String.valueOf(documentId)})) {
            if (cursor.moveToFirst()) {
                return readDocumentRow(cursor);
            }
        }
        return null;
    }

    public DocumentRecordModel getDocumentById(long documentId, long userId) {
        if (userId <= 0) return null;
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_DOCUMENTS +
                        " WHERE " + COLUMN_DOC_ID + " = ? AND " + COLUMN_DOC_USER_ID + " = ? LIMIT 1",
                new String[]{String.valueOf(documentId), String.valueOf(userId)})) {
            if (cursor.moveToFirst()) {
                return readDocumentRow(cursor);
            }
        }
        return null;
    }

    private DocumentRecordModel readDocumentRow(Cursor cursor) {
        long docId = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_DOC_ID));
        long uId = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_DOC_USER_ID));
        String sId = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_SESSION_ID));
        String type = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_TYPE));
        String ref = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_FILE_REF));
        String format = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_FILE_FORMAT));
        String date = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_DATE));
        String uploadStatus = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_UPLOAD_STATUS));
        String verificationStatus = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOC_VERIFICATION_STATUS));
        int scoreIdx = cursor.getColumnIndex(COLUMN_DOC_RISK_SCORE);
        int riskScore = (scoreIdx != -1 && !cursor.isNull(scoreIdx)) ? cursor.getInt(scoreIdx) : -1;
        int labelIdx = cursor.getColumnIndex(COLUMN_DOC_RISK_LABEL);
        String riskLabel = (labelIdx != -1) ? cursor.getString(labelIdx) : null;
        return new DocumentRecordModel(
                docId, uId, sId, type, ref, format, date, uploadStatus, verificationStatus, riskScore, riskLabel);
    }

    // -------------------------------------------------------------------------
    // OCR RESULTS (sensitive text encrypted at rest)
    // -------------------------------------------------------------------------
    public long saveOcrResult(long documentId, String rawText, String name, String dob,
                              String docNumber, String address, String extras, String status) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            long ocrId = -1;
            try (Cursor cursor = db.rawQuery(
                    "SELECT " + COLUMN_OCR_ID + " FROM " + TABLE_OCR +
                            " WHERE " + COLUMN_OCR_DOC_ID + " = ? LIMIT 1",
                    new String[]{String.valueOf(documentId)})) {
                if (cursor.moveToFirst()) {
                    ocrId = cursor.getLong(0);
                }
            }

            ContentValues values = new ContentValues();
            values.put(COLUMN_OCR_DOC_ID, documentId);
            values.put(COLUMN_OCR_RAW_TEXT, SessionManager.encryptForStorage(rawText));
            values.put(COLUMN_OCR_NAME, name);
            values.put(COLUMN_OCR_DOB, dob);
            values.put(COLUMN_OCR_DOC_NUMBER, SessionManager.encryptForStorage(docNumber));
            values.put(COLUMN_OCR_ADDRESS, address);
            values.put(COLUMN_OCR_EXTRAS, extras);
            values.put(COLUMN_OCR_STATUS, status);

            long resultId;
            if (ocrId != -1) {
                db.update(TABLE_OCR, values, COLUMN_OCR_ID + " = ?",
                        new String[]{String.valueOf(ocrId)});
                resultId = ocrId;
            } else {
                resultId = db.insert(TABLE_OCR, null, values);
            }
            db.setTransactionSuccessful();
            return resultId;
        } finally {
            db.endTransaction();
        }
    }

    public OcrRecordModel getOcrResultForDocument(long documentId) {
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_OCR + " WHERE " + COLUMN_OCR_DOC_ID + " = ? LIMIT 1",
                new String[]{String.valueOf(documentId)})) {
            if (cursor.moveToFirst()) {
                return readOcrRow(cursor);
            }
        }
        return null;
    }

    public OcrRecordModel getOcrResultForDocument(long documentId, long userId) {
        if (userId <= 0) return null;
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT o.* FROM " + TABLE_OCR + " o " +
                "INNER JOIN " + TABLE_DOCUMENTS + " d ON d." + COLUMN_DOC_ID + " = o." + COLUMN_OCR_DOC_ID +
                " WHERE o." + COLUMN_OCR_DOC_ID + " = ? AND d." + COLUMN_DOC_USER_ID + " = ? LIMIT 1";
        try (Cursor cursor = db.rawQuery(query,
                new String[]{String.valueOf(documentId), String.valueOf(userId)})) {
            if (cursor.moveToFirst()) {
                return readOcrRow(cursor);
            }
        }
        return null;
    }

    private OcrRecordModel readOcrRow(Cursor cursor) {
        long ocrId = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_OCR_ID));
        long docId = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_OCR_DOC_ID));
        String raw = SessionManager.decryptFromStorage(
                cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_RAW_TEXT)));
        String name = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_NAME));
        String dob = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_DOB));
        String docNum = SessionManager.decryptFromStorage(
                cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_DOC_NUMBER)));
        String address = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_ADDRESS));
        String extras = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_EXTRAS));
        String status = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_OCR_STATUS));
        return new OcrRecordModel(ocrId, docId, raw, name, dob, docNum, address, extras, status);
    }

    // -------------------------------------------------------------------------
    // LEGACY HISTORY TABLE (retained temporarily until remaining batches checked)
    // -------------------------------------------------------------------------
    @Deprecated
    public long addVerification(String document, String date, int score, String status) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COLUMN_DOCUMENT, document);
        values.put(COLUMN_DATE, date);
        values.put(COLUMN_SCORE, score);
        values.put(COLUMN_STATUS, status);
        return db.insert(TABLE_HISTORY, null, values);
    }

    @Deprecated
    public List<HistoryRecord> getAllHistory() {
        List<HistoryRecord> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery(
                "SELECT * FROM " + TABLE_HISTORY + " ORDER BY " + COLUMN_ID + " DESC", null)) {
            while (cursor.moveToNext()) {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_ID));
                String doc = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DOCUMENT));
                String date = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_DATE));
                int score = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_SCORE));
                String status = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_STATUS));
                list.add(new HistoryRecord(id, doc, date, score, status));
            }
        }
        return list;
    }
}