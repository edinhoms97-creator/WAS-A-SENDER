package com.wasasender.keygen;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Online plan labels and product-scoped key formats accepted by Supabase. */
public final class OnlineLicensePlans {
    private static final String[] CODES = {"T7", "M1", "M3", "M6", "M12"};
    private static final String[] LABELS = {"T7", "M1", "M3", "M6", "M12"};
    private static final String[] PRODUCT_CODES = {"was", "macrodiv"};
    private static final String[] PRODUCT_LABELS = {"WAS A SENDER", "Macrodiv"};
    private static final String KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private OnlineLicensePlans() { }

    public static int count() {
        return CODES.length;
    }

    public static String[] labels() {
        return LABELS.clone();
    }

    public static String labelAt(int index) {
        checkIndex(index);
        return LABELS[index];
    }

    public static String codeAt(int index) {
        checkIndex(index);
        return CODES[index];
    }

    public static String labelForCode(String code) {
        if (code != null) {
            for (int i = 0; i < CODES.length; i++) {
                if (CODES[i].equals(code)) return LABELS[i];
            }
        }
        throw new IllegalArgumentException("Selecione um plano online válido.");
    }

    public static int productCount() {
        return PRODUCT_CODES.length;
    }

    public static String productCodeAt(int index) {
        if (index < 0 || index >= PRODUCT_CODES.length) {
            throw new IllegalArgumentException("Selecione um produto válido.");
        }
        return PRODUCT_CODES[index];
    }

    public static String productLabelAt(int index) {
        if (index < 0 || index >= PRODUCT_LABELS.length) {
            throw new IllegalArgumentException("Selecione um produto válido.");
        }
        return PRODUCT_LABELS[index];
    }

    public static String productLabelForCode(String productCode) {
        for (int i = 0; i < PRODUCT_CODES.length; i++) {
            if (PRODUCT_CODES[i].equals(productCode)) return PRODUCT_LABELS[i];
        }
        throw new IllegalArgumentException("Selecione um produto válido.");
    }

    public static boolean isProductSupported(String productCode) {
        if (productCode == null) return false;
        for (String supported : PRODUCT_CODES) {
            if (supported.equals(productCode)) return true;
        }
        return false;
    }

    public static boolean isSupported(String code) {
        if (code == null) return false;
        for (String supported : CODES) {
            if (supported.equals(code)) return true;
        }
        return false;
    }

    /** Validate the canonical key returned by the server for the requested product and plan. */
    public static boolean isKeyForPlan(String key, String code) {
        return isKeyForPlan(key, code, "was");
    }

    public static boolean isKeyForPlan(String key, String code, String productCode) {
        if (key == null || !isSupported(code) || !isProductSupported(productCode)) return false;
        String prefix = keyPrefix(productCode) + code + "-";
        if (!key.startsWith(prefix)) return false;
        String[] groups = key.substring(prefix.length()).split("-", -1);
        if (groups.length != 4) return false;
        for (String group : groups) {
            if (group.length() != 5) return false;
            for (int i = 0; i < group.length(); i++) {
                if (KEY_ALPHABET.indexOf(group.charAt(i)) < 0) return false;
            }
        }
        return true;
    }

    /** Parse an operator-entered key after removing visual separators and normalizing case. */
    public static String planCodeForKey(String key, String productCode) {
        if (key == null || !isProductSupported(productCode)) return null;
        String normalized = normalizeKey(key);
        String productPrefix = productPrefix(productCode);
        for (String code : CODES) {
            String prefix = productPrefix + code;
            if (!normalized.startsWith(prefix) || normalized.length() != prefix.length() + 20) continue;
            boolean valid = true;
            for (int i = prefix.length(); i < normalized.length(); i++) {
                if (KEY_ALPHABET.indexOf(normalized.charAt(i)) < 0) {
                    valid = false;
                    break;
                }
            }
            if (valid) return code;
        }
        return null;
    }

    public static String normalizeKey(String key) {
        StringBuilder normalized = new StringBuilder(key == null ? 0 : key.length());
        if (key == null) return "";
        for (int i = 0; i < key.length(); i++) {
            char value = key.charAt(i);
            if (value == '-' || Character.isWhitespace(value)) continue;
            normalized.append(Character.toUpperCase(value));
        }
        return normalized.toString();
    }

    /** SHA-256 of the normalized key; callers validate product and plan before invoking. */
    public static String hashNormalizedKey(String key) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalizeKey(key).getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable.", e);
        }
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte value : digest) {
            hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        }
        java.util.Arrays.fill(digest, (byte) 0);
        return hex.toString();
    }

    private static String keyPrefix(String productCode) {
        return productPrefix(productCode) + "-";
    }

    private static String productPrefix(String productCode) {
        return "macrodiv".equals(productCode) ? "MCR" : "WAS";
    }

    private static void checkIndex(int index) {
        if (index < 0 || index >= CODES.length) {
            throw new IllegalArgumentException("Selecione um plano online válido.");
        }
    }
}
