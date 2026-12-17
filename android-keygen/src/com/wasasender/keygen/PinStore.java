package com.wasasender.keygen;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Validacao de PIN usando PBKDF2-HMAC-SHA256 implementado sobre HmacSHA256
 * (compativel com Android API 23+ e JVM padrao).
 * O PIN padrao e armazenado apenas como hash com salt aleatorio.
 */
public final class PinStore {
    public static final int ITERATIONS = 100000;
    public static final int HASH_BYTES = 32;
    public static final int SALT_BYTES = 16;
    public static final int DEFAULT_PIN_LENGTH = 4;
    public static final int MIN_PIN_LENGTH = 4;
    public static final int MAX_PIN_LENGTH = 6;
    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final long LOCKOUT_MS = 30000L;

    public static final String DEFAULT_SALT_HEX = "59022844cd90d99d0d7ee5a20b416148";
    public static final String DEFAULT_HASH_HEX = "8a79315297af9eb5b5b6b078b8287b994c2abc051979a9a7843e3ba9576045d7";

    private PinStore() { }

    public static final class PinRecord {
        public final String saltHex;
        public final String hashHex;
        public final int length;
        public final int iterations;

        public PinRecord(String saltHex, String hashHex, int length, int iterations) {
            this.saltHex = saltHex;
            this.hashHex = hashHex;
            this.length = length;
            this.iterations = iterations;
        }
    }

    public static PinRecord defaultRecord() {
        return new PinRecord(DEFAULT_SALT_HEX, DEFAULT_HASH_HEX, DEFAULT_PIN_LENGTH, ITERATIONS);
    }

    public static boolean isValidPinFormat(String pin) {
        if (pin == null) return false;
        int len = pin.length();
        if (len < MIN_PIN_LENGTH || len > MAX_PIN_LENGTH) return false;
        for (int i = 0; i < len; i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    public static PinRecord createRecord(String pin) {
        if (!isValidPinFormat(pin)) {
            throw new IllegalArgumentException("PIN deve ter entre 4 e 6 digitos numericos.");
        }
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        byte[] hash = pbkdf2HmacSha256(pin.getBytes(StandardCharsets.UTF_8), salt, ITERATIONS, HASH_BYTES);
        try {
            return new PinRecord(toHex(salt), toHex(hash), pin.length(), ITERATIONS);
        } finally {
            Arrays.fill(hash, (byte) 0);
        }
    }

    public static boolean verify(String pin, PinRecord record) {
        if (pin == null || record == null || record.saltHex == null || record.hashHex == null) return false;
        if (record.iterations < 1000) return false;
        byte[] salt = fromHex(record.saltHex);
        byte[] expected = fromHex(record.hashHex);
        if (salt == null || expected == null || expected.length == 0) return false;
        byte[] actual = pbkdf2HmacSha256(pin.getBytes(StandardCharsets.UTF_8), salt, record.iterations, expected.length);
        try {
            return constantTimeEquals(actual, expected);
        } finally {
            Arrays.fill(actual, (byte) 0);
            Arrays.fill(expected, (byte) 0);
        }
    }

    public static byte[] pbkdf2HmacSha256(byte[] password, byte[] salt, int iterations, int dkLen) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(password, "HmacSHA256"));
            int hLen = mac.getMacLength();
            int l = (dkLen + hLen - 1) / hLen;
            byte[] dk = new byte[dkLen];
            byte[] u = new byte[hLen];
            byte[] t = new byte[hLen];
            byte[] blockIndex = new byte[4];
            for (int i = 1; i <= l; i++) {
                blockIndex[0] = (byte) (i >>> 24);
                blockIndex[1] = (byte) (i >>> 16);
                blockIndex[2] = (byte) (i >>> 8);
                blockIndex[3] = (byte) i;
                mac.reset();
                mac.update(salt);
                mac.update(blockIndex);
                mac.doFinal(u, 0);
                System.arraycopy(u, 0, t, 0, hLen);
                for (int c = 2; c <= iterations; c++) {
                    mac.reset();
                    mac.update(u);
                    mac.doFinal(u, 0);
                    for (int k = 0; k < hLen; k++) {
                        t[k] ^= u[k];
                    }
                }
                int destPos = (i - 1) * hLen;
                int copyLen = Math.min(hLen, dkLen - destPos);
                System.arraycopy(t, 0, dk, destPos, copyLen);
            }
            Arrays.fill(u, (byte) 0);
            Arrays.fill(t, (byte) 0);
            return dk;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= (a[i] ^ b[i]);
        }
        return diff == 0;
    }

    public static String toHex(byte[] bytes) {
        final char[] hex = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }

    public static byte[] fromHex(String s) {
        if (s == null || (s.length() & 1) != 0) return null;
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
