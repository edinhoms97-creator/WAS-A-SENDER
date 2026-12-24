package com.wasasender.keygen;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Modelo puro em Java (sem dependencias Android) do cofre de chaves,
 * historico de emissoes, ordem configuravel e backup JSON/TXT.
 */
public final class VaultModel {
    public static final int MODE_REVERSE = 0;        // #2000 -> #1 (padrao para nao colidir com o PC)
    public static final int MODE_FORWARD = 1;        // #1 -> #2000 (mesma ordem do Keygen.exe)
    public static final int MODE_CUSTOM_UP = 2;      // a partir de customStart (1..2000) subindo
    public static final int MODE_CUSTOM_DOWN = 3;    // a partir de customStart (1..2000) descendo

    public static final class IssuedEntry {
        public final int index; // 0-based (exibicao = index + 1)
        public final long issuedAtMs;
        public final String note;

        public IssuedEntry(int index, long issuedAtMs, String note) {
            this.index = index;
            this.issuedAtMs = issuedAtMs;
            this.note = note == null ? "" : note.trim();
        }
    }

    public static final class IssueResult {
        public final int index;
        public final String key;
        public final long issuedAtMs;
        public final String note;

        public IssueResult(int index, String key, long issuedAtMs, String note) {
            this.index = index;
            this.key = key;
            this.issuedAtMs = issuedAtMs;
            this.note = note;
        }
    }

    public static final class BackupImportResult {
        public final int added;
        public final int updatedNotes;
        public final int ignoredUnknown;

        public BackupImportResult(int added, int updatedNotes, int ignoredUnknown) {
            this.added = added;
            this.updatedNotes = updatedNotes;
            this.ignoredUnknown = ignoredUnknown;
        }
    }

    private final List<String> keys = new ArrayList<String>();
    private final Map<String, Integer> normToIndex = new HashMap<String, Integer>();
    private final TreeMap<Integer, IssuedEntry> issued = new TreeMap<Integer, IssuedEntry>();

    public boolean officialVerified;
    public String sourceLabel = "";
    public int orderMode = MODE_REVERSE;
    public int customStartNumber = 1001; // 1-based
    public boolean secureScreen = true;
    public boolean whatsappTemplate = true;
    public int lastIssuedIndex = -1;

    public boolean hasKeys() {
        return !keys.isEmpty();
    }

    public int totalCount() {
        return keys.size();
    }

    public int issuedCount() {
        return issued.size();
    }

    public int remainingCount() {
        return Math.max(0, keys.size() - issued.size());
    }

    public String getKey(int index) {
        return keys.get(index);
    }

    public IssuedEntry getIssued(int index) {
        return issued.get(index);
    }

    public void loadBatch(List<String> newKeys, boolean verified, String source) {
        // Preserva emissoes que coincidam por chave normalizada caso o usuario reimporte o mesmo lote.
        Map<String, IssuedEntry> prevByNorm = new HashMap<String, IssuedEntry>();
        for (IssuedEntry e : issued.values()) {
            if (e.index >= 0 && e.index < keys.size()) {
                prevByNorm.put(KeyParser.normalize(keys.get(e.index)), e);
            }
        }
        String prevLastNorm = (lastIssuedIndex >= 0 && lastIssuedIndex < keys.size())
                ? KeyParser.normalize(keys.get(lastIssuedIndex)) : null;

        keys.clear();
        normToIndex.clear();
        issued.clear();
        lastIssuedIndex = -1;

        for (int i = 0; i < newKeys.size(); i++) {
            String k = newKeys.get(i);
            String norm = KeyParser.normalize(k);
            keys.add(k);
            normToIndex.put(norm, i);
            IssuedEntry prev = prevByNorm.get(norm);
            if (prev != null) {
                issued.put(i, new IssuedEntry(i, prev.issuedAtMs, prev.note));
            }
            if (prevLastNorm != null && prevLastNorm.equals(norm)) {
                lastIssuedIndex = i;
            }
        }
        this.officialVerified = verified;
        this.sourceLabel = source == null ? "" : source;
    }

    public void clearAll() {
        keys.clear();
        normToIndex.clear();
        issued.clear();
        officialVerified = false;
        sourceLabel = "";
        lastIssuedIndex = -1;
    }

    public int peekNextIndex() {
        int n = keys.size();
        if (n == 0 || issued.size() >= n) return -1;
        int start = Math.max(0, Math.min(n - 1, customStartNumber - 1));
        if (orderMode == MODE_FORWARD) {
            for (int i = 0; i < n; i++) if (!issued.containsKey(i)) return i;
            return -1;
        }
        if (orderMode == MODE_CUSTOM_UP) {
            for (int i = start; i < n; i++) if (!issued.containsKey(i)) return i;
            for (int i = 0; i < start; i++) if (!issued.containsKey(i)) return i;
            return -1;
        }
        if (orderMode == MODE_CUSTOM_DOWN) {
            for (int i = start; i >= 0; i--) if (!issued.containsKey(i)) return i;
            for (int i = n - 1; i > start; i--) if (!issued.containsKey(i)) return i;
            return -1;
        }
        // MODE_REVERSE (#2000 -> #1)
        for (int i = n - 1; i >= 0; i--) if (!issued.containsKey(i)) return i;
        return -1;
    }

    public IssueResult issueNext(String note, long nowMs) {
        int idx = peekNextIndex();
        if (idx < 0) return null;
        String cleanNote = note == null ? "" : note.trim();
        issued.put(idx, new IssuedEntry(idx, nowMs, cleanNote));
        lastIssuedIndex = idx;
        return new IssueResult(idx, keys.get(idx), nowMs, cleanNote);
    }

    public boolean unissue(int index) {
        IssuedEntry removed = issued.remove(index);
        if (removed != null && lastIssuedIndex == index) {
            lastIssuedIndex = findMostRecentIndex();
        }
        return removed != null;
    }

    public boolean updateNote(int index, String newNote) {
        IssuedEntry cur = issued.get(index);
        if (cur == null) return false;
        issued.put(index, new IssuedEntry(index, cur.issuedAtMs, newNote == null ? "" : newNote.trim()));
        return true;
    }

    /** Marca uma faixa 1-based [fromNum..toNum] como ja emitida (ex.: emitidas no PC). */
    public int markRangeIssued(int fromNum, int toNum, String note, long nowMs) {
        int n = keys.size();
        if (n == 0) return 0;
        int lo = Math.max(1, Math.min(fromNum, toNum));
        int hi = Math.min(n, Math.max(fromNum, toNum));
        if (lo > n || hi < 1) return 0;
        String label = (note == null || note.trim().isEmpty()) ? "Emitida no PC" : note.trim();
        int added = 0;
        for (int num = lo; num <= hi; num++) {
            int idx = num - 1;
            if (!issued.containsKey(idx)) {
                issued.put(idx, new IssuedEntry(idx, nowMs, label));
                added++;
            }
        }
        return added;
    }

    /** Retorna 0-based index se encontrada e marcada/atualizada, -1 se nao pertence ao lote. */
    public int markSpecificKey(String rawKey, String note, long nowMs) {
        String norm = KeyParser.normalize(rawKey);
        Integer idx = normToIndex.get(norm);
        if (idx == null) return -1;
        String clean = (note == null || note.trim().isEmpty()) ? "Marcada manualmente" : note.trim();
        if (!issued.containsKey(idx)) {
            issued.put(idx, new IssuedEntry(idx, nowMs, clean));
        } else {
            IssuedEntry cur = issued.get(idx);
            if (cur.note.isEmpty() && !clean.isEmpty()) {
                issued.put(idx, new IssuedEntry(idx, cur.issuedAtMs, clean));
            }
        }
        return idx;
    }

    public List<IssuedEntry> getHistorySorted(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        String qNorm = q.replace("-", "").replace(" ", "");
        List<IssuedEntry> list = new ArrayList<IssuedEntry>(issued.size());
        for (IssuedEntry e : issued.values()) {
            if (q.isEmpty()) {
                list.add(e);
            } else {
                String numStr = "#" + (e.index + 1);
                String keyLower = keys.get(e.index).toLowerCase(Locale.US);
                String keyNorm = keyLower.replace("-", "").replace(" ", "");
                String noteLower = e.note.toLowerCase(Locale.US);
                if (noteLower.contains(q) || keyLower.contains(q) || keyNorm.contains(qNorm) || numStr.contains(q)) {
                    list.add(e);
                }
            }
        }
        Collections.sort(list, new Comparator<IssuedEntry>() {
            @Override
            public int compare(IssuedEntry a, IssuedEntry b) {
                int c = Long.compare(b.issuedAtMs, a.issuedAtMs);
                if (c != 0) return c;
                return Integer.compare(b.index, a.index);
            }
        });
        return list;
    }

    public String describeOrderShort() {
        switch (orderMode) {
            case MODE_FORWARD: return "#1 ↑";
            case MODE_CUSTOM_UP: return "#" + customStartNumber + " ↑";
            case MODE_CUSTOM_DOWN: return "#" + customStartNumber + " ↓";
            default: return "#" + Math.max(1, totalCount()) + " ↓";
        }
    }

    private int findMostRecentIndex() {
        int best = -1;
        long bestTs = -1;
        for (IssuedEntry e : issued.values()) {
            if (e.issuedAtMs > bestTs || (e.issuedAtMs == bestTs && e.index > best)) {
                bestTs = e.issuedAtMs;
                best = e.index;
            }
        }
        return best;
    }

    public String buildShareMessage(String key) {
        if (!whatsappTemplate) return key;
        return "Sua chave de ativação WAS A SENDER (30 dias):\n\n" + key;
    }

    // ---- Serializacao completa do cofre interno (criptografado no disco pelo VaultStorage) ----

    public String toVaultJson() {
        StringBuilder sb = new StringBuilder(keys.size() * 52 + issued.size() * 64 + 256);
        sb.append("{\"v\":1");
        sb.append(",\"official\":").append(officialVerified);
        sb.append(",\"source\":"); appendJsonString(sb, sourceLabel);
        sb.append(",\"mode\":").append(orderMode);
        sb.append(",\"customStart\":").append(customStartNumber);
        sb.append(",\"secure\":").append(secureScreen);
        sb.append(",\"waTpl\":").append(whatsappTemplate);
        sb.append(",\"last\":").append(lastIssuedIndex);
        sb.append(",\"keys\":[");
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) sb.append(',');
            appendJsonString(sb, keys.get(i));
        }
        sb.append("],\"issued\":[");
        boolean first = true;
        for (IssuedEntry e : issued.values()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"i\":").append(e.index)
              .append(",\"t\":").append(e.issuedAtMs)
              .append(",\"n\":"); appendJsonString(sb, e.note);
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static VaultModel fromVaultJson(String json) throws IOException {
        Object parsed = new MiniJson(json).parseValue();
        if (!(parsed instanceof Map)) throw new IOException("Cofre invalido.");
        Map<String, Object> m = (Map<String, Object>) parsed;
        VaultModel vm = new VaultModel();
        vm.officialVerified = asBool(m.get("official"), false);
        vm.sourceLabel = asStr(m.get("source"), "");
        vm.orderMode = asInt(m.get("mode"), MODE_REVERSE);
        vm.customStartNumber = Math.max(1, asInt(m.get("customStart"), 1001));
        vm.secureScreen = asBool(m.get("secure"), true);
        vm.whatsappTemplate = asBool(m.get("waTpl"), true);
        vm.lastIssuedIndex = asInt(m.get("last"), -1);
        Object ksObj = m.get("keys");
        if (ksObj instanceof List) {
            List<Object> ks = (List<Object>) ksObj;
            for (int i = 0; i < ks.size(); i++) {
                String k = asStr(ks.get(i), "");
                if (!k.isEmpty()) {
                    vm.keys.add(k);
                    vm.normToIndex.put(KeyParser.normalize(k), vm.keys.size() - 1);
                }
            }
        }
        Object isObj = m.get("issued");
        if (isObj instanceof List) {
            List<Object> is = (List<Object>) isObj;
            for (int i = 0; i < is.size(); i++) {
                if (!(is.get(i) instanceof Map)) continue;
                Map<String, Object> em = (Map<String, Object>) is.get(i);
                int idx = asInt(em.get("i"), -1);
                long ts = asLong(em.get("t"), 0L);
                String note = asStr(em.get("n"), "");
                if (idx >= 0 && idx < vm.keys.size()) {
                    vm.issued.put(idx, new IssuedEntry(idx, ts, note));
                }
            }
        }
        if (vm.lastIssuedIndex >= vm.keys.size()) vm.lastIssuedIndex = -1;
        return vm;
    }

    // ---- Backup somente das chaves EMITIDAS (nunca exporta chaves nao usadas) ----

    public String toIssuedBackupJson(long nowMs) {
        StringBuilder sb = new StringBuilder(issued.size() * 96 + 160);
        sb.append("{\n  \"type\": \"was-keygen-issued-backup\",\n  \"v\": 1,\n  \"exportedAt\": ")
          .append(nowMs)
          .append(",\n  \"mode\": ").append(orderMode)
          .append(",\n  \"customStart\": ").append(customStartNumber)
          .append(",\n  \"issued\": [\n");
        boolean first = true;
        for (IssuedEntry e : issued.values()) {
            if (!first) sb.append(",\n");
            first = false;
            sb.append("    {\"num\": ").append(e.index + 1)
              .append(", \"key\": "); appendJsonString(sb, keys.get(e.index));
            sb.append(", \"ts\": ").append(e.issuedAtMs)
              .append(", \"note\": "); appendJsonString(sb, e.note);
            sb.append('}');
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    public String toIssuedTxt() {
        SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder(issued.size() * 72 + 128);
        sb.append("# WAS Keygen - Chaves emitidas (").append(issued.size())
          .append(" de ").append(keys.size()).append(")\n");
        for (IssuedEntry e : getHistorySorted("")) {
            sb.append(keys.get(e.index));
            sb.append(" | #").append(e.index + 1);
            if (e.issuedAtMs > 0) sb.append(" | ").append(df.format(new Date(e.issuedAtMs)));
            if (!e.note.isEmpty()) sb.append(" | ").append(e.note.replace('\n', ' ').replace('\r', ' '));
            sb.append('\n');
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public BackupImportResult importIssuedBackup(byte[] data, long nowMs) throws IOException {
        if (!hasKeys()) throw new IOException("Importe primeiro o lote de 2.000 chaves.");
        String text = new String(data, java.nio.charset.StandardCharsets.UTF_8).trim();
        if (text.startsWith("\uFEFF")) text = text.substring(1).trim();
        int added = 0;
        int updated = 0;
        int unknown = 0;

        if (text.startsWith("{")) {
            Object parsed = new MiniJson(text).parseValue();
            if (!(parsed instanceof Map)) throw new IOException("Backup JSON invalido.");
            Map<String, Object> m = (Map<String, Object>) parsed;
            Object isObj = m.get("issued");
            if (!(isObj instanceof List)) throw new IOException("Campo 'issued' ausente no backup.");
            List<Object> list = (List<Object>) isObj;
            for (int i = 0; i < list.size(); i++) {
                if (!(list.get(i) instanceof Map)) continue;
                Map<String, Object> em = (Map<String, Object>) list.get(i);
                String rawKey = asStr(em.get("key"), "");
                int num = asInt(em.get("num"), -1);
                long ts = asLong(em.get("ts"), nowMs);
                String note = asStr(em.get("note"), "");
                Integer idx = !rawKey.isEmpty() ? normToIndex.get(KeyParser.normalize(rawKey)) : null;
                if (idx == null && rawKey.isEmpty() && num >= 1 && num <= keys.size()) {
                    idx = num - 1;
                }
                if (idx == null) {
                    unknown++;
                    continue;
                }
                IssuedEntry cur = issued.get(idx);
                if (cur == null) {
                    issued.put(idx, new IssuedEntry(idx, ts > 0 ? ts : nowMs, note));
                    added++;
                } else if (cur.note.isEmpty() && !note.isEmpty()) {
                    issued.put(idx, new IssuedEntry(idx, cur.issuedAtMs, note));
                    updated++;
                }
            }
            if (added > 0) {
                lastIssuedIndex = findMostRecentIndex();
            }
            return new BackupImportResult(added, updated, unknown);
        }

        // Fallback: TXT com chaves (1 por linha ou misturado com texto)
        List<String> norms = KeyParser.parseLooseNormalized(data);
        if (norms.isEmpty()) {
            throw new IOException("Nenhuma chave valida encontrada no arquivo de backup.");
        }
        for (int i = 0; i < norms.size(); i++) {
            Integer idx = normToIndex.get(norms.get(i));
            if (idx == null) {
                unknown++;
                continue;
            }
            if (!issued.containsKey(idx)) {
                issued.put(idx, new IssuedEntry(idx, nowMs, "Importada de backup"));
                added++;
            }
        }
        if (added > 0) {
            lastIssuedIndex = findMostRecentIndex();
        }
        return new BackupImportResult(added, updated, unknown);
    }

    // ---- Mini JSON puro (zero dependencias) ----

    private static void appendJsonString(StringBuilder sb, String s) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                }
            }
        }
        sb.append('"');
    }

    private static boolean asBool(Object o, boolean def) {
        return o instanceof Boolean ? ((Boolean) o).booleanValue() : def;
    }

    private static int asInt(Object o, int def) {
        return o instanceof Number ? ((Number) o).intValue() : def;
    }

    private static long asLong(Object o, long def) {
        return o instanceof Number ? ((Number) o).longValue() : def;
    }

    private static String asStr(Object o, String def) {
        return o instanceof String ? (String) o : def;
    }

    private static final class MiniJson {
        private final String s;
        private int pos;

        MiniJson(String s) { this.s = s == null ? "" : s; }

        Object parseValue() throws IOException {
            skipWs();
            if (pos >= s.length()) throw new IOException("JSON incompleto.");
            char c = s.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
            if (c == '-' || (c >= '0' && c <= '9')) return parseNumber();
            throw new IOException("Token JSON inesperado na posicao " + pos);
        }

        private Map<String, Object> parseObject() throws IOException {
            pos++; // '{'
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return m; }
            while (pos < s.length()) {
                skipWs();
                if (s.charAt(pos) != '"') throw new IOException("Chave JSON esperada na posicao " + pos);
                String k = parseString();
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') throw new IOException("':' esperado na posicao " + pos);
                pos++;
                m.put(k, parseValue());
                skipWs();
                if (pos >= s.length()) throw new IOException("'}' esperado.");
                char ch = s.charAt(pos++);
                if (ch == '}') return m;
                if (ch != ',') throw new IOException("',' esperado na posicao " + (pos - 1));
            }
            throw new IOException("Objeto JSON nao fechado.");
        }

        private List<Object> parseArray() throws IOException {
            pos++; // '['
            List<Object> list = new ArrayList<Object>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                list.add(parseValue());
                skipWs();
                if (pos >= s.length()) throw new IOException("']' esperado.");
                char ch = s.charAt(pos++);
                if (ch == ']') return list;
                if (ch != ',') throw new IOException("',' esperado na posicao " + (pos - 1));
            }
            throw new IOException("Array JSON nao fechado.");
        }

        private String parseString() throws IOException {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) throw new IOException("Escape JSON incompleto.");
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) throw new IOException("Escape \\u incompleto.");
                            sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            pos += 4;
                            break;
                        default: sb.append(e); break;
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IOException("String JSON nao fechada.");
        }

        private Number parseNumber() throws IOException {
            int start = pos;
            if (s.charAt(pos) == '-') pos++;
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            boolean isFloat = false;
            if (pos < s.length() && s.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            String num = s.substring(start, pos);
            try {
                return isFloat ? (Number) Double.valueOf(num) : (Number) Long.valueOf(num);
            } catch (NumberFormatException e) {
                throw new IOException("Numero JSON invalido.");
            }
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
            }
        }
    }
}
