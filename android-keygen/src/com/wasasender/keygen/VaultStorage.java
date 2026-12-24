package com.wasasender.keygen;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Persistencia privada no dispositivo:
 * - Cofre de chaves salvo em filesDir/vault.dat (MODE_PRIVATE), criptografado com
 *   AES-256-GCM via AndroidKeyStore quando disponivel (fallback privado V1P apenas se o
 *   Keystore da ROM falhar na inicializacao).
 * - PIN (salt + hash PBKDF2) e contador de tentativas em SharedPreferences privado.
 */
public final class VaultStorage {
    private static final String PREFS = "was_keygen_prefs";
    private static final String KEY_SALT = "pin_salt";
    private static final String KEY_HASH = "pin_hash";
    private static final String KEY_LEN = "pin_len";
    private static final String KEY_ITER = "pin_iter";
    private static final String KEY_FAILS = "pin_fails";
    private static final String KEY_LOCK_UNTIL = "pin_lock_until_elapsed";
    private static final String KEY_LAST_ELAPSED = "pin_last_elapsed";

    private static final String VAULT_FILE = "vault.dat";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "was_keygen_vault_aes_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private final Context appCtx;
    private final SharedPreferences prefs;

    public VaultStorage(Context context) {
        this.appCtx = context.getApplicationContext();
        this.prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public PinStore.PinRecord loadPin() {
        String salt = prefs.getString(KEY_SALT, null);
        String hash = prefs.getString(KEY_HASH, null);
        if (salt == null || hash == null) {
            return PinStore.defaultRecord();
        }
        int len = prefs.getInt(KEY_LEN, PinStore.DEFAULT_PIN_LENGTH);
        int iter = prefs.getInt(KEY_ITER, PinStore.ITERATIONS);
        return new PinStore.PinRecord(salt, hash, len, iter);
    }

    public void savePin(PinStore.PinRecord rec) {
        prefs.edit()
                .putString(KEY_SALT, rec.saltHex)
                .putString(KEY_HASH, rec.hashHex)
                .putInt(KEY_LEN, rec.length)
                .putInt(KEY_ITER, rec.iterations)
                .commit();
    }

    public long remainingLockoutMs() {
        long now = SystemClock.elapsedRealtime();
        long last = prefs.getLong(KEY_LAST_ELAPSED, 0L);
        long until = prefs.getLong(KEY_LOCK_UNTIL, 0L);
        // Se o aparelho reiniciou, elapsedRealtime volta a 0
        if (now < last) {
            clearFailures();
            return 0L;
        }
        if (until > now) return until - now;
        return 0L;
    }

    public int recordFailure() {
        int fails = prefs.getInt(KEY_FAILS, 0) + 1;
        long now = SystemClock.elapsedRealtime();
        SharedPreferences.Editor ed = prefs.edit()
                .putInt(KEY_FAILS, fails)
                .putLong(KEY_LAST_ELAPSED, now);
        if (fails >= PinStore.MAX_FAILED_ATTEMPTS) {
            ed.putLong(KEY_LOCK_UNTIL, now + PinStore.LOCKOUT_MS);
        }
        ed.commit();
        return fails;
    }

    public void clearFailures() {
        prefs.edit().putInt(KEY_FAILS, 0).putLong(KEY_LOCK_UNTIL, 0L).commit();
    }

    public VaultModel loadVault() throws IOException {
        File f = new File(appCtx.getFilesDir(), VAULT_FILE);
        if (!f.exists()) return new VaultModel();
        byte[] raw = readFile(f);
        if (raw.length < 4) throw new IOException("Arquivo do cofre corrompido.");
        if (raw[0] == 'V' && raw[1] == '1' && raw[2] == 'G') {
            int ivLen = raw[3] & 0xFF;
            if (ivLen < 8 || 4 + ivLen >= raw.length) throw new IOException("Cabecalho GCM invalido.");
            byte[] iv = new byte[ivLen];
            System.arraycopy(raw, 4, iv, 0, ivLen);
            try {
                SecretKey key = getOrCreateKey(false);
                if (key == null) throw new IOException("Chave do AndroidKeyStore indisponivel.");
                Cipher cipher = Cipher.getInstance(TRANSFORMATION);
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                byte[] plain = cipher.doFinal(raw, 4 + ivLen, raw.length - 4 - ivLen);
                return VaultModel.fromVaultJson(new String(plain, StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("Nao foi possivel descriptografar o cofre local: " + e.getMessage());
            }
        } else if (raw[0] == 'V' && raw[1] == '1' && raw[2] == 'P') {
            String json = new String(raw, 3, raw.length - 3, StandardCharsets.UTF_8);
            return VaultModel.fromVaultJson(json);
        }
        throw new IOException("Formato de cofre desconhecido.");
    }

    public void saveVault(VaultModel model) throws IOException {
        byte[] plain = model.toVaultJson().getBytes(StandardCharsets.UTF_8);
        byte[] payload = null;
        try {
            SecretKey key = getOrCreateKey(true);
            if (key != null) {
                Cipher cipher = Cipher.getInstance(TRANSFORMATION);
                cipher.init(Cipher.ENCRYPT_MODE, key);
                byte[] iv = cipher.getIV();
                byte[] ct = cipher.doFinal(plain);
                if (iv != null && iv.length <= 255) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream(4 + iv.length + ct.length);
                    out.write('V');
                    out.write('1');
                    out.write('G');
                    out.write(iv.length & 0xFF);
                    out.write(iv);
                    out.write(ct);
                    payload = out.toByteArray();
                }
            }
        } catch (Exception ignored) {
            payload = null;
        }
        if (payload == null) {
            // Fallback seguro apenas em ROMs sem AndroidKeyStore funcional (arquivo segue MODE_PRIVATE).
            payload = new byte[3 + plain.length];
            payload[0] = 'V';
            payload[1] = '1';
            payload[2] = 'P';
            System.arraycopy(plain, 0, payload, 3, plain.length);
        }
        File target = new File(appCtx.getFilesDir(), VAULT_FILE);
        File tmp = new File(appCtx.getFilesDir(), VAULT_FILE + ".tmp");
        FileOutputStream fos = new FileOutputStream(tmp);
        try {
            fos.write(payload);
            fos.getFD().sync();
        } finally {
            try { fos.close(); } catch (IOException ignored) { }
        }
        if (!tmp.renameTo(target)) {
            if (target.exists() && !target.delete()) {
                throw new IOException("Nao foi possivel substituir o cofre.");
            }
            if (!tmp.renameTo(target)) {
                throw new IOException("Nao foi possivel salvar o cofre.");
            }
        }
    }

    public void deleteVault() {
        File target = new File(appCtx.getFilesDir(), VAULT_FILE);
        if (target.exists()) target.delete();
        File tmp = new File(appCtx.getFilesDir(), VAULT_FILE + ".tmp");
        if (tmp.exists()) tmp.delete();
    }

    private SecretKey getOrCreateKey(boolean create) throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        if (!create) return null;
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        kg.init(spec);
        return kg.generateKey();
    }

    private static byte[] readFile(File f) throws IOException {
        FileInputStream fis = new FileInputStream(f);
        try {
            return KeyParser.readLimited(fis, 32 * 1024 * 1024);
        } finally {
            try { fis.close(); } catch (IOException ignored) { }
        }
    }
}
