package com.example.verifyid;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.TextUtils;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class SessionManager {
    private static final String PREF_NAME = "VerifyIdSession";

    // Encrypted keys
    private static final String KEY_ENC_IS_LOGGED_IN = "enc_isLoggedIn";
    private static final String KEY_ENC_USER_ID = "enc_userId";
    private static final String KEY_ENC_FULL_NAME = "enc_fullName";
    private static final String KEY_ENC_EMAIL = "enc_email";
    private static final String KEY_ENC_MOBILE = "enc_mobile";

    // Legacy plaintext keys (cleaned up on login/logout)
    private static final String LEGACY_IS_LOGGED_IN = "isLoggedIn";
    private static final String LEGACY_USER_ID = "userId";
    private static final String LEGACY_FULL_NAME = "fullName";
    private static final String LEGACY_EMAIL = "email";
    private static final String LEGACY_MOBILE = "mobile";

    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "VerifyIdSessionAesKey";
    private static final String AES_GCM_TRANSFORM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final String ENC_PREFIX = "enc:v1:";
    private static final Object KEYSTORE_LOCK = new Object();

    private final SharedPreferences prefs;

    public SessionManager(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void createLoginSession(long userId, String fullName, String email, String mobile) {
        SharedPreferences.Editor editor = prefs.edit();
        removeLegacyKeys(editor);
        editor.putString(KEY_ENC_IS_LOGGED_IN, encryptForStorage("true"));
        editor.putString(KEY_ENC_USER_ID, encryptForStorage(String.valueOf(userId)));
        editor.putString(KEY_ENC_FULL_NAME, encryptForStorage(safe(fullName)));
        editor.putString(KEY_ENC_EMAIL, encryptForStorage(safe(email)));
        editor.putString(KEY_ENC_MOBILE, encryptForStorage(safe(mobile)));
        editor.apply();
    }

    public boolean isLoggedIn() {
        String raw = prefs.getString(KEY_ENC_IS_LOGGED_IN, null);
        if (TextUtils.isEmpty(raw)) {
            return false;
        }
        String decrypted = decryptFromStorage(raw);
        return "true".equals(decrypted) && getUserId() > 0;
    }

    public String getUserName() {
        String raw = prefs.getString(KEY_ENC_FULL_NAME, null);
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        String decrypted = decryptFromStorage(raw);
        return decrypted != null ? decrypted : "";
    }

    public String getUserEmail() {
        String raw = prefs.getString(KEY_ENC_EMAIL, null);
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        String decrypted = decryptFromStorage(raw);
        return decrypted != null ? decrypted : "";
    }

    public String getUserMobile() {
        String raw = prefs.getString(KEY_ENC_MOBILE, null);
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        String decrypted = decryptFromStorage(raw);
        return decrypted != null ? decrypted : "";
    }

    public long getUserId() {
        String raw = prefs.getString(KEY_ENC_USER_ID, null);
        if (TextUtils.isEmpty(raw)) {
            return -1L;
        }
        String decrypted = decryptFromStorage(raw);
        if (TextUtils.isEmpty(decrypted)) {
            return -1L;
        }
        try {
            long id = Long.parseLong(decrypted);
            return id > 0 ? id : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public void logout() {
        prefs.edit().clear().apply();
    }

    private void removeLegacyKeys(SharedPreferences.Editor editor) {
        editor.remove(LEGACY_IS_LOGGED_IN);
        editor.remove(LEGACY_USER_ID);
        editor.remove(LEGACY_FULL_NAME);
        editor.remove(LEGACY_EMAIL);
        editor.remove(LEGACY_MOBILE);
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }

    public static String encryptForStorage(String plaintext) {
        if (TextUtils.isEmpty(plaintext)) {
            return plaintext;
        }
        if (plaintext.startsWith(ENC_PREFIX)) {
            return plaintext;
        }
        try {
            SecretKey key = getOrCreateSecretKey();
            Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            String ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP);
            String ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP);
            return ENC_PREFIX + ivB64 + ":" + ctB64;
        } catch (Exception e) {
            throw new IllegalStateException("Secure local encryption unavailable", e);
        }
    }

    public static String decryptFromStorage(String stored) {
        if (TextUtils.isEmpty(stored) || !stored.startsWith(ENC_PREFIX)) {
            // Backward compatibility for legacy unencrypted rows/values.
            return stored;
        }
        String[] parts = stored.split(":");
        if (parts.length != 4) {
            return "";
        }
        try {
            byte[] iv = Base64.decode(parts[2], Base64.NO_WRAP);
            byte[] ciphertext = Base64.decode(parts[3], Base64.NO_WRAP);
            SecretKey key = getOrCreateSecretKey();
            Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] plainBytes = cipher.doFinal(ciphertext);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static SecretKey getOrCreateSecretKey() throws Exception {
        synchronized (KEYSTORE_LOCK) {
            KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) {
                KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
                if (entry instanceof KeyStore.SecretKeyEntry) {
                    return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
                }
            }
            KeyGenerator keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build();
            keyGenerator.init(spec);
            return keyGenerator.generateKey();
        }
    }
}