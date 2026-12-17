package com.wasasender.keygen;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extrai e valida o lote de 2.000 chaves do WAS A SENDER a partir de:
 * - Keygen.exe (recurso embutido WasKeygen.Keys, sem executar o binario)
 * - arquivo .txt / .csv (uma chave por linha)
 * - arquivo .zip contendo Keygen.exe ou .txt (ex.: WAS-A-SENDER-MENSAGENS.zip)
 *
 * Nenhuma chave e incluida neste codigo ou exibida em mensagens de erro.
 */
public final class KeyParser {
    public static final int EXPECTED_COUNT = 2000;
    public static final int MAX_NON_ZIP_BYTES = 24 * 1024 * 1024;
    public static final int MAX_ZIP_ENTRY_BYTES = 16 * 1024 * 1024;
    public static final int MAX_ZIP_ENTRIES = 5000;

    // SHA-256 publico do binario Keygen.exe oficial (nao revela nenhuma chave).
    public static final String OFFICIAL_KEYGEN_SHA256 =
            "295495C75D47E5EBCFF03435516698DCB27E7F6CC1BE815C6A218D941D369B7D";

    public static final class Result {
        public final List<String> keys;
        public final boolean officialVerified;
        public final String sourceLabel;

        public Result(List<String> keys, boolean officialVerified, String sourceLabel) {
            this.keys = Collections.unmodifiableList(keys);
            this.officialVerified = officialVerified;
            this.sourceLabel = sourceLabel;
        }
    }

    private KeyParser() { }

    public static String normalize(String key) {
        if (key == null) return "";
        StringBuilder sb = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c == '-' || c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\uFEFF') {
                continue;
            }
            sb.append(Character.toUpperCase(c));
        }
        return sb.toString();
    }

    public static boolean isValidNormalized(String norm) {
        if (norm == null || norm.length() != 36) return false;
        if (!norm.startsWith("WAS1")) return false;
        for (int i = 4; i < 36; i++) {
            char c = norm.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    public static String formatCanonical(String norm) {
        if (!isValidNormalized(norm)) return norm == null ? "" : norm;
        StringBuilder sb = new StringBuilder(44);
        for (int i = 0; i < 36; i++) {
            if (i > 0 && (i % 4) == 0) sb.append('-');
            sb.append(norm.charAt(i));
        }
        return sb.toString();
    }

    public static byte[] readLimited(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int total = 0;
        int r;
        while ((r = in.read(buf)) != -1) {
            total += r;
            if (total > maxBytes) {
                throw new IOException("Arquivo muito grande (limite: " + (maxBytes / (1024 * 1024)) + " MB).");
            }
            out.write(buf, 0, r);
        }
        return out.toByteArray();
    }

    /**
     * Le diretamente de um InputStream sem carregar arquivos ZIP inteiros na RAM
     * (evita OutOfMemoryError em aparelhos com pouca memoria ao abrir ZIPs grandes).
     */
    public static Result parseStream(InputStream rawIn, String fileName) throws IOException {
        if (rawIn == null) throw new IOException("Arquivo vazio.");
        String safeName = (fileName == null || fileName.trim().isEmpty()) ? "arquivo" : fileName.trim();
        BufferedInputStream in = (rawIn instanceof BufferedInputStream)
                ? (BufferedInputStream) rawIn : new BufferedInputStream(rawIn, 32768);
        in.mark(4);
        byte[] head = new byte[4];
        int got = 0;
        while (got < 4) {
            int r = in.read(head, got, 4 - got);
            if (r == -1) break;
            got += r;
        }
        if (got == 0) throw new IOException("Arquivo vazio.");
        in.reset();
        if (got == 4 && isZip(head)) {
            return parseZipStream(in, safeName);
        }
        byte[] data = readLimited(in, MAX_NON_ZIP_BYTES);
        return parseBytes(data, safeName);
    }

    public static Result parseBytes(byte[] data, String fileName) throws IOException {
        if (data == null || data.length == 0) {
            throw new IOException("Arquivo vazio.");
        }
        String safeName = (fileName == null || fileName.trim().isEmpty()) ? "arquivo" : fileName.trim();

        // ZIP (PK\x03\x04)
        if (isZip(data)) {
            return parseZipStream(new ByteArrayInputStream(data), safeName);
        }

        // Executavel Windows PE (MZ)
        if (isPeExe(data)) {
            boolean official = OFFICIAL_KEYGEN_SHA256.equalsIgnoreCase(sha256Hex(data));
            LinkedHashMap<String, String> found = new LinkedHashMap<String, String>(EXPECTED_COUNT + 16);
            extractFromAsciiBytes(data, found);
            if (found.size() != EXPECTED_COUNT) {
                throw new IOException("Foram encontradas " + found.size()
                        + " chaves validas no executavel (esperado: " + EXPECTED_COUNT
                        + "). Selecione o Keygen.exe oficial.");
            }
            return new Result(new ArrayList<String>(found.values()), official, safeName);
        }

        // Texto (.txt / .csv / etc.)
        LinkedHashMap<String, String> found = new LinkedHashMap<String, String>(EXPECTED_COUNT + 16);
        extractFromText(decodeText(data), found);
        if (found.size() != EXPECTED_COUNT) {
            throw new IOException("Foram encontradas " + found.size()
                    + " chaves validas no arquivo (esperado: " + EXPECTED_COUNT + ").");
        }
        return new Result(new ArrayList<String>(found.values()), false, safeName);
    }

    /**
     * Extrai qualquer quantidade de chaves validas (usado para importar lista .txt de emitidas).
     * Retorna as chaves normalizadas (sem hifens, maiusculas), na ordem em que aparecem.
     */
    public static List<String> parseLooseNormalized(byte[] data) {
        if (data == null || data.length == 0) return Collections.emptyList();
        LinkedHashMap<String, String> found = new LinkedHashMap<String, String>();
        extractFromText(decodeText(data), found);
        if (found.isEmpty()) {
            extractFromAsciiBytes(data, found);
        }
        return new ArrayList<String>(found.keySet());
    }

    private static Result parseZipStream(InputStream zipIn, String zipName) throws IOException {
        byte[] keygenBytes = null;
        String keygenEntry = null;
        List<NamedBytes> otherCandidates = new ArrayList<NamedBytes>();
        int entries = 0;

        ZipInputStream zis = new ZipInputStream(zipIn);
        try {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ZIP_ENTRIES) break;
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.US);
                boolean isKeygen = lower.equals("keygen.exe") || lower.endsWith("/keygen.exe") || lower.endsWith("\\keygen.exe");
                boolean isExe = lower.endsWith(".exe");
                boolean isTxt = lower.endsWith(".txt") || lower.endsWith(".csv");
                if (!isKeygen && !isExe && !isTxt) {
                    zis.closeEntry();
                    continue;
                }
                long declared = entry.getSize();
                if (declared > MAX_ZIP_ENTRY_BYTES) {
                    zis.closeEntry();
                    continue;
                }
                byte[] bytes;
                try {
                    bytes = readLimited(zis, MAX_ZIP_ENTRY_BYTES);
                } catch (IOException ignored) {
                    zis.closeEntry();
                    continue;
                }
                if (isKeygen) {
                    keygenBytes = bytes;
                    keygenEntry = name;
                    break;
                } else if (otherCandidates.size() < 12) {
                    otherCandidates.add(new NamedBytes(name, bytes));
                }
                zis.closeEntry();
            }
        } finally {
            try { zis.close(); } catch (IOException ignored) { }
        }

        if (keygenBytes != null) {
            return parseBytes(keygenBytes, shortName(keygenEntry));
        }
        for (int i = 0; i < otherCandidates.size(); i++) {
            NamedBytes nb = otherCandidates.get(i);
            try {
                return parseBytes(nb.bytes, shortName(nb.name));
            } catch (IOException ignored) { }
        }
        throw new IOException("Nenhum Keygen.exe ou arquivo .txt com " + EXPECTED_COUNT
                + " chaves validas foi encontrado dentro de " + zipName
                + ". Se selecionou o pacote cliente, selecione o pacote original WAS-A-SENDER-MENSAGENS.zip ou o proprio Keygen.exe.");
    }

    private static final class NamedBytes {
        final String name;
        final byte[] bytes;
        NamedBytes(String name, byte[] bytes) { this.name = name; this.bytes = bytes; }
    }

    private static String shortName(String path) {
        if (path == null) return "arquivo";
        int a = path.lastIndexOf('/');
        int b = path.lastIndexOf('\\');
        int idx = Math.max(a, b);
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    private static boolean isZip(byte[] d) {
        return d.length >= 4 && d[0] == 0x50 && d[1] == 0x4B && d[2] == 0x03 && d[3] == 0x04;
    }

    private static boolean isPeExe(byte[] d) {
        return d.length >= 64 && d[0] == 0x4D && d[1] == 0x5A;
    }

    private static String decodeText(byte[] data) {
        int off = 0;
        Charset cs = StandardCharsets.UTF_8;
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            off = 3;
        } else if (data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            off = 2;
            cs = StandardCharsets.UTF_16LE;
        } else if (data.length >= 2 && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
            off = 2;
            cs = StandardCharsets.UTF_16BE;
        }
        return new String(data, off, data.length - off, cs);
    }

    private static void extractFromText(String text, Map<String, String> out) {
        int n = text.length();
        int i = 0;
        while (i <= n - 36) {
            char ch = text.charAt(i);
            if ((ch == 'W' || ch == 'w') && (i == 0 || !isAsciiAlnum(text.charAt(i - 1)))) {
                if (regionMatchesIgnoreCase(text, i, "WAS1")) {
                    StringBuilder raw = new StringBuilder(48);
                    StringBuilder norm = new StringBuilder(36);
                    raw.append("WAS1");
                    norm.append("WAS1");
                    int j = i + 4;
                    int hex = 0;
                    int sep = 0;
                    boolean ok = true;
                    while (j < n && hex < 32 && (j - i) < 80) {
                        char c = text.charAt(j);
                        if (isAsciiHex(c)) {
                            char uc = Character.toUpperCase(c);
                            raw.append(uc);
                            norm.append(uc);
                            hex++;
                            sep = 0;
                            j++;
                        } else if ((c == '-' || c == ' ') && sep == 0) {
                            raw.append(c);
                            sep++;
                            j++;
                        } else {
                            ok = false;
                            break;
                        }
                    }
                    if (ok && hex == 32 && (j >= n || !isAsciiAlnum(text.charAt(j)))) {
                        String keyNorm = norm.toString();
                        if (!out.containsKey(keyNorm)) {
                            out.put(keyNorm, raw.toString().trim());
                        }
                        i = j;
                        continue;
                    }
                }
            }
            i++;
        }
    }

    private static void extractFromAsciiBytes(byte[] data, Map<String, String> out) {
        int n = data.length;
        int i = 0;
        while (i <= n - 36) {
            int b = data[i] & 0xFF;
            if ((b == 'W' || b == 'w') && (i == 0 || !isAsciiAlnum(data[i - 1] & 0xFF))) {
                if (matchAsciiIgnoreCase(data, i, "WAS1")) {
                    StringBuilder raw = new StringBuilder(48);
                    StringBuilder norm = new StringBuilder(36);
                    raw.append("WAS1");
                    norm.append("WAS1");
                    int j = i + 4;
                    int hex = 0;
                    int sep = 0;
                    boolean ok = true;
                    while (j < n && hex < 32 && (j - i) < 80) {
                        int c = data[j] & 0xFF;
                        if (isAsciiHex(c)) {
                            char uc = (char) (c >= 'a' ? (c - 32) : c);
                            raw.append(uc);
                            norm.append(uc);
                            hex++;
                            sep = 0;
                            j++;
                        } else if ((c == '-' || c == ' ') && sep == 0) {
                            raw.append((char) c);
                            sep++;
                            j++;
                        } else {
                            ok = false;
                            break;
                        }
                    }
                    if (ok && hex == 32 && (j >= n || !isAsciiAlnum(data[j] & 0xFF))) {
                        String keyNorm = norm.toString();
                        if (!out.containsKey(keyNorm)) {
                            out.put(keyNorm, raw.toString().trim());
                        }
                        i = j;
                        continue;
                    }
                }
            }
            i++;
        }
    }

    private static boolean matchAsciiIgnoreCase(byte[] d, int off, String lit) {
        if (off + lit.length() > d.length) return false;
        for (int k = 0; k < lit.length(); k++) {
            int b = d[off + k] & 0xFF;
            if (b >= 'a' && b <= 'z') b -= 32;
            if (b != lit.charAt(k)) return false;
        }
        return true;
    }

    private static boolean regionMatchesIgnoreCase(String s, int off, String lit) {
        return s.regionMatches(true, off, lit, 0, lit.length());
    }

    private static boolean isAsciiHex(int c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F') || (c >= 'a' && c <= 'f');
    }

    private static boolean isAsciiAlnum(int c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(data);
            return PinStore.toHex(dig);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
