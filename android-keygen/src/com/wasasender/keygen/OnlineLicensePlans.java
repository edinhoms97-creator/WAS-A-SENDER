package com.wasasender.keygen;

/** Online plan labels shown in the Android Keygen and codes accepted by Supabase. */
public final class OnlineLicensePlans {
    private static final String[] CODES = {"T7", "M1", "M3", "M6", "M12"};
    private static final String[] LABELS = {"Teste", "1m", "3m", "6m", "12m"};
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

    public static boolean isSupported(String code) {
        if (code == null) return false;
        for (String supported : CODES) {
            if (supported.equals(code)) return true;
        }
        return false;
    }

    /** Validate the canonical one-time key returned for the requested plan. */
    public static boolean isKeyForPlan(String key, String code) {
        if (key == null || !isSupported(code)) return false;
        String prefix = "WAS-" + code + "-";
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

    private static void checkIndex(int index) {
        if (index < 0 || index >= CODES.length) {
            throw new IllegalArgumentException("Selecione um plano online válido.");
        }
    }
}
