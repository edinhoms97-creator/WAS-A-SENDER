import com.wasasender.keygen.KeyParser;
import com.wasasender.keygen.OnlineLicensePlans;
import com.wasasender.keygen.PinStore;
import com.wasasender.keygen.VaultModel;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Testes unitarios puros de JVM para KeyParser, PinStore e VaultModel.
 * NUNCA imprime nenhuma chave real nos logs.
 */
public final class KeygenLogicTest {
    public static void main(String[] args) throws Exception {
        testPinStoreVectors();
        testKeyParserSynthetic();
        testVaultModelLifecycle();
        testOnlineLicensePlans();
        System.out.println("UNIT_TESTS_OK");

        for (int i = 0; i < args.length - 1; i++) {
            if ("--real-keygen".equals(args[i])) {
                String path = args[++i];
                String expectedOrderedSha = (i + 2 < args.length && "--expected-sha".equals(args[i + 1]))
                        ? args[i += 2] : null;
                testRealInput(path, true, expectedOrderedSha);
            } else if ("--real-zip".equals(args[i])) {
                String path = args[++i];
                String expectedOrderedSha = (i + 2 < args.length && "--expected-sha".equals(args[i + 1]))
                        ? args[i += 2] : null;
                testRealInput(path, true, expectedOrderedSha);
            }
        }
    }

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void testPinStoreVectors() {
        // Vetores padrao RFC 7914 / PBKDF2-HMAC-SHA256
        check(PinStore.toHex(PinStore.pbkdf2HmacSha256(
                "password".getBytes(StandardCharsets.UTF_8),
                "salt".getBytes(StandardCharsets.UTF_8), 1, 32))
                .equals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"),
                "PBKDF2 iter=1");
        check(PinStore.toHex(PinStore.pbkdf2HmacSha256(
                "password".getBytes(StandardCharsets.UTF_8),
                "salt".getBytes(StandardCharsets.UTF_8), 2, 32))
                .equals("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43"),
                "PBKDF2 iter=2");
        check(PinStore.toHex(PinStore.pbkdf2HmacSha256(
                "password".getBytes(StandardCharsets.UTF_8),
                "salt".getBytes(StandardCharsets.UTF_8), 4096, 32))
                .equals("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a"),
                "PBKDF2 iter=4096");
        check(PinStore.toHex(PinStore.pbkdf2HmacSha256(
                "passwordPASSWORDpassword".getBytes(StandardCharsets.UTF_8),
                "saltSALTsaltSALTsaltSALTsaltSALTsalt".getBytes(StandardCharsets.UTF_8), 4096, 40))
                .equals("348c89dbcbd32b2f32d814b8116e84cf2b17347ebc1800181c4e2a1fb8dd53e1c635518c7dac47e9"),
                "PBKDF2 dkLen=40");

        PinStore.PinRecord def = PinStore.defaultRecord();
        check(def.length == 4, "default PIN length = 4");
        check(!PinStore.verify("0000", def), "default PIN rejects 0000");
        check(!PinStore.verify("1234", def), "default PIN rejects 1234");
        check(!PinStore.verify("9999", def), "default PIN rejects 9999");

        PinStore.PinRecord custom = PinStore.createRecord("849201");
        check(custom.length == 6, "custom PIN length = 6");
        check(PinStore.verify("849201", custom), "custom PIN verifies");
        check(!PinStore.verify("849200", custom), "custom PIN rejects wrong");
        check(!PinStore.isValidPinFormat("123"), "too short");
        check(!PinStore.isValidPinFormat("1234567"), "too long");
        check(!PinStore.isValidPinFormat("12ab"), "non-digit");
        check(PinStore.isValidPinFormat("0000"), "valid 4");
        System.out.println("PIN_TESTS_OK");
    }

    private static List<String> makeSyntheticBatch(int count) {
        List<String> list = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) {
            String hex = String.format(Locale.US, "%08X%08X%08X%08X", i, i ^ 0x5A5A5A5A, i * 31 + 7, 0xCAFE0000 + i);
            String norm = "WAS1" + hex;
            list.add(KeyParser.formatCanonical(norm));
        }
        return list;
    }

    private static void testKeyParserSynthetic() throws Exception {
        List<String> batch = makeSyntheticBatch(2000);
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < batch.size(); i++) {
            txt.append(batch.get(i)).append(i % 2 == 0 ? "\r\n" : "\n");
        }
        // Duplicate at end should be deduplicated
        txt.append(batch.get(0)).append("\n");

        // UTF-8 com BOM
        byte[] bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = txt.toString().getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, withBom, 0, 3);
        System.arraycopy(body, 0, withBom, 3, body.length);

        KeyParser.Result rTxt = KeyParser.parseBytes(withBom, "chaves.txt");
        check(rTxt.keys.size() == 2000, "txt count 2000");
        check(!rTxt.officialVerified, "txt not marked official");
        check(rTxt.keys.get(0).equals(batch.get(0)), "txt first key preserved with BOM");
        check(rTxt.keys.get(1999).equals(batch.get(1999)), "txt last key preserved");

        // PE fake com MZ + prefixo binario + bloco UTF-8
        ByteArrayOutputStream pe = new ByteArrayOutputStream();
        pe.write('M'); pe.write('Z');
        for (int i = 0; i < 120; i++) pe.write((i * 13) & 0xFF);
        // 4-byte length prefix ending in 0x00
        pe.write(0x60); pe.write(0x67); pe.write(0x01); pe.write(0x00);
        pe.write(withBom);
        pe.write(0x00);
        byte[] peBytes = pe.toByteArray();

        KeyParser.Result rPe = KeyParser.parseBytes(peBytes, "Keygen.exe");
        check(rPe.keys.size() == 2000, "pe count 2000");
        check(rPe.keys.equals(batch), "pe exact order");

        // ZIP via parseStream (sem carregar ZIP inteiro na RAM)
        ByteArrayOutputStream zipBuf = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(zipBuf);
        zos.putNextEntry(new ZipEntry("LEIA-ME.txt"));
        zos.write("sem chaves aqui".getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("GERADOR PRIVADO/Keygen.exe"));
        zos.write(peBytes);
        zos.closeEntry();
        zos.close();

        KeyParser.Result rZip = KeyParser.parseStream(new java.io.ByteArrayInputStream(zipBuf.toByteArray()), "pkg.zip");
        check(rZip.keys.size() == 2000, "zip count 2000");
        check(rZip.keys.equals(batch), "zip exact order");
        check("Keygen.exe".equals(rZip.sourceLabel), "zip source label");

        // Contagem invalida deve falhar sem vazar chave
        boolean threw = false;
        try {
            KeyParser.parseBytes((batch.get(0) + "\n").getBytes(StandardCharsets.UTF_8), "short.txt");
        } catch (IOException e) {
            threw = true;
            check(!e.getMessage().contains("WAS1"), "error msg does not leak key");
        }
        check(threw, "short txt rejected");

        // Loose parser
        List<String> loose = KeyParser.parseLooseNormalized(
                ("Cliente A: " + batch.get(5).toLowerCase(Locale.US) + "\n" + batch.get(12).replace("-", "")).getBytes(StandardCharsets.UTF_8));
        check(loose.size() == 2, "loose found 2");
        check(loose.get(0).equals(KeyParser.normalize(batch.get(5))), "loose norm 0");
        check(loose.get(1).equals(KeyParser.normalize(batch.get(12))), "loose norm 1");
        System.out.println("PARSER_TESTS_OK");
    }

    private static void testOnlineLicensePlans() {
        String[] codes = {"T7", "M1", "M3", "M6", "M12"};
        String[] labels = {"T7", "M1", "M3", "M6", "M12"};
        check(OnlineLicensePlans.count() == codes.length, "five online plans");
        for (int i = 0; i < codes.length; i++) {
            check(OnlineLicensePlans.codeAt(i).equals(codes[i]), "online plan code " + i);
            check(OnlineLicensePlans.labelAt(i).equals(labels[i]), "online plan label " + i);
            check(OnlineLicensePlans.labelForCode(codes[i]).equals(labels[i]), "online reverse label " + i);
            check(OnlineLicensePlans.isSupported(codes[i]), "supported online code " + i);
            check(OnlineLicensePlans.isKeyForPlan(
                    "WAS-" + codes[i] + "-ABCDE-FGHJK-LMNPR-STUVW", codes[i]), "canonical key plan " + i);
        }
        check(OnlineLicensePlans.productCount() == 2, "two online products");
        check(OnlineLicensePlans.productCodeAt(0).equals("was"), "WAS product code");
        check(OnlineLicensePlans.productCodeAt(1).equals("macrodiv"), "Macrodiv product code");
        check(OnlineLicensePlans.productLabelForCode("macrodiv").equals("Macrodiv"), "Macrodiv product label");
        check(OnlineLicensePlans.isProductSupported("was"), "WAS product supported");
        check(OnlineLicensePlans.isProductSupported("macrodiv"), "Macrodiv product supported");
        check(!OnlineLicensePlans.isProductSupported("unknown"), "unknown product rejected");
        for (String code : codes) {
            String wasKey = "WAS-" + code + "-ABCDE-FGHJK-LMNPR-STUVW";
            String macrodivKey = "MCR-" + code + "-ABCDE-FGHJK-LMNPR-STUVW";
            check(OnlineLicensePlans.isKeyForPlan(wasKey, code, "was"), "WAS product key " + code);
            check(OnlineLicensePlans.isKeyForPlan(macrodivKey, code, "macrodiv"), "Macrodiv product key " + code);
            check(!OnlineLicensePlans.isKeyForPlan(macrodivKey, code, "was"), "Macrodiv key rejected as WAS " + code);
            check(!OnlineLicensePlans.isKeyForPlan(wasKey, code, "macrodiv"), "WAS key rejected as Macrodiv " + code);
            check(OnlineLicensePlans.planCodeForKey(macrodivKey.toLowerCase(Locale.US).replace("-", " "), "macrodiv").equals(code),
                    "normalized revoke key recognized for Macrodiv " + code);
        }
        String macrodivForHash = "mcr-m1-abcde-fghjk-lmnpr-stuvw";
        check(OnlineLicensePlans.hashNormalizedKey(macrodivForHash)
                        .equals(OnlineLicensePlans.hashNormalizedKey("MCRM1 ABCDE FGHJK LMNPR STUVW")),
                "normalized SHA-256 for revoke matches key formatting variants");
        check(OnlineLicensePlans.hashNormalizedKey(macrodivForHash).matches("[0-9a-f]{64}"),
                "normalized SHA-256 is lowercase hex");
        check(OnlineLicensePlans.hashNormalizedKey("MCR-M1-ABCDE-FGHJK-MNPQR-STUVW")
                        .equals("04693de0fff4a4090fac1274951ae4b623ca1f3cc69117db021f5328aab7ac1b"),
                "Macrodiv revocation hash matches the server SHA-256 contract");
        check(!OnlineLicensePlans.isSupported("WAS1"), "offline code is not online plan");
        check(!OnlineLicensePlans.isSupported(null), "null plan rejected");
        check(!OnlineLicensePlans.isKeyForPlan("WAS-M1-ABCDE-FGHJK-LMNPR-STUVW", "M3"), "mismatched plan key rejected");
        check(!OnlineLicensePlans.isKeyForPlan("WAS-M1-ABCDE-FGHJK-LMNPR-STUV0", "M1"), "ambiguous zero rejected");
        check(!OnlineLicensePlans.isKeyForPlan("was-M1-ABCDE-FGHJK-LMNPR-STUVW", "M1"), "non-canonical lowercase key rejected");
        check(!OnlineLicensePlans.isKeyForPlan("WAS-M1-ABCDE-FGHJK-LMNPR-STUVW-extra", "M1"), "extra key data rejected");
        String[] exposedLabels = OnlineLicensePlans.labels();
        exposedLabels[0] = "alterado";
        check(OnlineLicensePlans.labelAt(0).equals("T7"), "plan labels are immutable to callers");

        boolean badIndex = false;
        try {
            OnlineLicensePlans.codeAt(OnlineLicensePlans.count());
        } catch (IllegalArgumentException expected) {
            badIndex = true;
        }
        check(badIndex, "out-of-range plan index rejected");
        System.out.println("ONLINE_PLAN_TESTS_OK plans=5 labels=exact keyFormat=verified");
    }

    private static void testVaultModelLifecycle() throws Exception {
        List<String> batch = makeSyntheticBatch(2000);
        VaultModel vm = new VaultModel();
        check(!vm.hasKeys(), "initially empty");
        vm.loadBatch(batch, true, "Keygen.exe");
        check(vm.totalCount() == 2000 && vm.issuedCount() == 0 && vm.remainingCount() == 2000, "loaded counts");
        check(vm.orderMode == VaultModel.MODE_REVERSE, "default mode reverse");

        // Reversa: 2000, 1999
        VaultModel.IssueResult r1 = vm.issueNext("João \"VIP\"\nLinha 2", 1000L);
        check(r1 != null && r1.index == 1999 && r1.key.equals(batch.get(1999)), "first reverse = #2000");
        VaultModel.IssueResult r2 = vm.issueNext("Maria", 2000L);
        check(r2 != null && r2.index == 1998, "second reverse = #1999");

        // Marcar faixa do PC #1..#50
        int marked = vm.markRangeIssued(1, 50, "Emitida no PC", 500L);
        check(marked == 50, "marked 50");
        check(vm.issuedCount() == 52 && vm.remainingCount() == 1948, "counts after range");

        // Forward pula 1..50 e pega #51 (index 50)
        vm.orderMode = VaultModel.MODE_FORWARD;
        check(vm.peekNextIndex() == 50, "forward skips 1..50 -> #51");

        // Custom up comecando em #1001 (index 1000)
        vm.orderMode = VaultModel.MODE_CUSTOM_UP;
        vm.customStartNumber = 1001;
        VaultModel.IssueResult r3 = vm.issueNext("Carlos", 3000L);
        check(r3.index == 1000, "custom up = #1001");
        check(vm.peekNextIndex() == 1001, "next custom up = #1002");

        // Custom down comecando em #1001 pula #1001 e vai para #1000 (index 999)
        vm.orderMode = VaultModel.MODE_CUSTOM_DOWN;
        check(vm.peekNextIndex() == 999, "custom down skips #1001 -> #1000");

        // Busca e ordenacao (mais recente primeiro)
        List<VaultModel.IssuedEntry> hist = vm.getHistorySorted("Carlos");
        check(hist.size() == 1 && hist.get(0).index == 1000, "search by note");
        check(vm.getHistorySorted("").get(0).index == 1000, "most recent first");

        // Round-trip do cofre JSON (com acentos, aspas e quebra de linha)
        String vaultJson = vm.toVaultJson();
        VaultModel vm2 = VaultModel.fromVaultJson(vaultJson);
        check(vm2.totalCount() == 2000 && vm2.issuedCount() == 53, "vault json round-trip counts");
        check(vm2.getIssued(1999).note.equals("João \"VIP\"\nLinha 2"), "vault json preserves escaped note");
        check(vm2.officialVerified && vm2.orderMode == VaultModel.MODE_CUSTOM_DOWN && vm2.customStartNumber == 1001, "vault json prefs");

        // Backup JSON somente das emitidas (nao contem chaves nao usadas!)
        String bakJson = vm2.toIssuedBackupJson(9999L);
        check(!bakJson.contains(batch.get(500)), "backup excludes unused key #501");
        check(bakJson.contains(batch.get(1999)), "backup includes issued key #2000");

        // Restaurar backup em cofre novo
        VaultModel vm3 = new VaultModel();
        vm3.loadBatch(batch, true, "Keygen.exe");
        VaultModel.BackupImportResult imp = vm3.importIssuedBackup(bakJson.getBytes(StandardCharsets.UTF_8), 10000L);
        check(imp.added == 53 && imp.ignoredUnknown == 0, "backup import added 53");
        check(vm3.getIssued(1999).note.equals("João \"VIP\"\nLinha 2"), "backup note preserved");

        // Backup TXT round-trip
        String bakTxt = vm3.toIssuedTxt();
        check(!bakTxt.contains(batch.get(500)), "txt backup excludes unused");
        VaultModel vm4 = new VaultModel();
        vm4.loadBatch(batch, false, "chaves.txt");
        VaultModel.BackupImportResult impTxt = vm4.importIssuedBackup(bakTxt.getBytes(StandardCharsets.UTF_8), 11000L);
        check(impTxt.added == 53, "txt backup added 53");

        // Unissue
        check(vm3.unissue(1000), "unissue ok");
        check(vm3.issuedCount() == 52 && vm3.lastIssuedIndex == 1998, "unissue updated lastIssuedIndex");

        // Reimport preserves issued
        vm3.loadBatch(batch, true, "Keygen.exe");
        check(vm3.issuedCount() == 52, "reimport preserves issued");
        System.out.println("VAULT_TESTS_OK");
    }

    private static void testRealInput(String path, boolean expectOfficial, String expectedOrderedSha) throws Exception {
        File f = new File(path);
        FileInputStream fis = new FileInputStream(f);
        KeyParser.Result res;
        try {
            res = KeyParser.parseStream(fis, f.getName());
        } finally {
            fis.close();
        }
        check(res.keys.size() == 2000, "real input count=2000 (got " + res.keys.size() + ")");
        if (expectOfficial) {
            check(res.officialVerified, "real input officialVerified=true");
        }
        StringBuilder joined = new StringBuilder(2000 * 37);
        int sampleLen = res.keys.get(0).length();
        for (int i = 0; i < res.keys.size(); i++) {
            String norm = KeyParser.normalize(res.keys.get(i));
            check(KeyParser.isValidNormalized(norm), "valid normalized key at index " + i);
            joined.append(norm).append('\n');
        }
        String sha = KeyParser.sha256Hex(joined.toString().getBytes(StandardCharsets.UTF_8));
        if (expectedOrderedSha != null && !expectedOrderedSha.isEmpty()) {
            check(sha.equalsIgnoreCase(expectedOrderedSha), "ordered keys sha256 mismatch");
        }
        System.out.println("REAL_VERIFY_OK file=" + f.getName() + " count=" + res.keys.size()
                + " official=" + res.officialVerified + " keyDisplayLen=" + sampleLen
                + " orderedShaMatch=" + (expectedOrderedSha != null && sha.equalsIgnoreCase(expectedOrderedSha)));
    }
}
