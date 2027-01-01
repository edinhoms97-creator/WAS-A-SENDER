package com.wasasender.keygen;

import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** HTTPS client for the existing Supabase license-admin Edge Function. */
public final class OnlineLicenseClient {
    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_RESPONSE_BYTES = 16384;

    private OnlineLicenseClient() { }

    public static final class IssuedLicense {
        public final String key;
        public final String planCode;
        public final String productCode;

        private IssuedLicense(String key, String planCode, String productCode) {
            this.key = key;
            this.planCode = planCode;
            this.productCode = productCode;
        }
    }

    public static final class RevokedLicense {
        public final boolean ok;
        public final String status;
        public final String productCode;

        private RevokedLicense(boolean ok, String status, String productCode) {
            this.ok = ok;
            this.status = status;
            this.productCode = productCode;
        }
    }

    public static final class LicenseException extends Exception {
        private LicenseException(String safeMessage) {
            super(safeMessage);
        }
    }

    public static String configurationProblem(String supabaseUrl, String publicApiKey) {
        try {
            validatedBaseUrl(supabaseUrl);
            validatePublicApiKey(publicApiKey);
            return null;
        } catch (LicenseException e) {
            return e.getMessage();
        }
    }

    /** Legacy overload: older callers remain explicitly scoped to WAS. */
    public static IssuedLicense issue(String supabaseUrl, String publicApiKey,
            char[] adminToken, String planCode) throws LicenseException {
        return issue(supabaseUrl, publicApiKey, adminToken, planCode, "was");
    }

    /**
     * Issues one online license. The caller supplies the admin token at runtime; this method
     * never stores it and clears the supplied character array when the request finishes.
     */
    public static IssuedLicense issue(String supabaseUrl, String publicApiKey,
            char[] adminToken, String planCode, String productCode) throws LicenseException {
        if (adminToken == null) throw new LicenseException("Informe o token administrativo do Supabase.");
        try {
            return issueInternal(supabaseUrl, publicApiKey, adminToken, planCode, productCode);
        } finally {
            Arrays.fill(adminToken, '\0');
        }
    }

    private static IssuedLicense issueInternal(String supabaseUrl, String publicApiKey,
            char[] adminToken, String planCode, String productCode) throws LicenseException {
        if (!OnlineLicensePlans.isSupported(planCode)) {
            throw new LicenseException("Selecione um plano online válido.");
        }
        if (!OnlineLicensePlans.isProductSupported(productCode)) {
            throw new LicenseException("Selecione um produto válido.");
        }
        validateAdminToken(adminToken);
        String baseUrl = validatedBaseUrl(supabaseUrl);
        validatePublicApiKey(publicApiKey);

        HttpURLConnection connection = null;
        try {
            connection = openAdminConnection(baseUrl, publicApiKey, adminToken);
            JSONObject request = new JSONObject();
            request.put("action", "issue");
            request.put("product_code", productCode);
            request.put("plan_code", planCode);
            writeJson(connection, request);

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_CREATED) {
                throw new LicenseException(messageForStatus(status));
            }

            String responseText = readBounded(connection.getInputStream());
            JSONObject response = new JSONObject(responseText);
            String returnedCode = response.optString("plan_code", "");
            String returnedProduct = response.optString("product_code", "");
            String returnedStatus = response.optString("status", "");
            String key = response.optString("key", "");
            if (!planCode.equals(returnedCode) || !productCode.equals(returnedProduct)
                    || !"issued".equals(returnedStatus)
                    || !OnlineLicensePlans.isKeyForPlan(key, planCode, productCode)) {
                throw new LicenseException("Resposta inválida do serviço de licenças.");
            }
            return new IssuedLicense(key, returnedCode, returnedProduct);
        } catch (LicenseException e) {
            throw e;
        } catch (JSONException e) {
            throw new LicenseException("Resposta inválida do serviço de licenças.");
        } catch (IOException e) {
            throw new LicenseException(messageForNetworkError(e));
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Revokes only within the selected product. The request contains a hash, never the key. */
    public static RevokedLicense revoke(String supabaseUrl, String publicApiKey,
            char[] adminToken, String productCode, String keyHash) throws LicenseException {
        if (adminToken == null) throw new LicenseException("Informe o token administrativo do Supabase.");
        try {
            return revokeInternal(supabaseUrl, publicApiKey, adminToken, productCode, keyHash);
        } finally {
            Arrays.fill(adminToken, '\0');
        }
    }

    private static RevokedLicense revokeInternal(String supabaseUrl, String publicApiKey,
            char[] adminToken, String productCode, String keyHash) throws LicenseException {
        if (!OnlineLicensePlans.isProductSupported(productCode)) {
            throw new LicenseException("Selecione um produto válido.");
        }
        if (keyHash == null || !keyHash.matches("[0-9a-f]{64}")) {
            throw new LicenseException("A chave informada não pôde ser validada.");
        }
        validateAdminToken(adminToken);
        String baseUrl = validatedBaseUrl(supabaseUrl);
        validatePublicApiKey(publicApiKey);

        HttpURLConnection connection = null;
        try {
            connection = openAdminConnection(baseUrl, publicApiKey, adminToken);
            JSONObject request = new JSONObject();
            request.put("action", "revoke");
            request.put("product_code", productCode);
            request.put("key_hash", keyHash);
            writeJson(connection, request);

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_NOT_FOUND) {
                throw new LicenseException(messageForStatus(status));
            }
            InputStream stream = status == HttpURLConnection.HTTP_NOT_FOUND
                    ? connection.getErrorStream() : connection.getInputStream();
            JSONObject response = new JSONObject(readBounded(stream));
            String returnedProduct = response.optString("product_code", "");
            if (!productCode.equals(returnedProduct)) {
                throw new LicenseException("Resposta inválida do serviço de licenças.");
            }
            boolean ok = response.optBoolean("ok", false);
            String returnedStatus = response.optString("status", "");
            if (status == HttpURLConnection.HTTP_OK && ok && "revoked".equals(returnedStatus)) {
                return new RevokedLicense(true, returnedStatus, returnedProduct);
            }
            if (status == HttpURLConnection.HTTP_NOT_FOUND && !ok
                    && "not_found".equals(returnedStatus)) {
                return new RevokedLicense(false, returnedStatus, returnedProduct);
            }
            throw new LicenseException("Resposta inválida do serviço de licenças.");
        } catch (LicenseException e) {
            throw e;
        } catch (JSONException e) {
            throw new LicenseException("Resposta inválida do serviço de licenças.");
        } catch (IOException e) {
            throw new LicenseException(messageForNetworkError(e));
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static HttpURLConnection openAdminConnection(String baseUrl, String publicApiKey,
            char[] adminToken) throws IOException, LicenseException {
        URL endpoint = new URL(baseUrl + "/functions/v1/license-admin");
        HttpURLConnection connection = (HttpURLConnection) endpoint.openConnection();
        if (!"https".equalsIgnoreCase(endpoint.getProtocol())) {
            connection.disconnect();
            throw new LicenseException("A API de licenças exige conexão HTTPS.");
        }
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Cache-Control", "no-store");
        connection.setRequestProperty("apikey", publicApiKey);
        connection.setRequestProperty("x-license-admin-token", new String(adminToken));
        return connection;
    }

    private static void writeJson(HttpURLConnection connection, JSONObject request)
            throws IOException, LicenseException {
        byte[] body;
        try {
            body = request.toString().getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            throw new LicenseException("Não foi possível preparar a solicitação segura.");
        }
        connection.setFixedLengthStreamingMode(body.length);
        OutputStream output = connection.getOutputStream();
        try {
            output.write(body);
            output.flush();
        } finally {
            try { output.close(); } catch (IOException ignored) { }
            Arrays.fill(body, (byte) 0);
        }
    }

    private static void validateAdminToken(char[] adminToken) throws LicenseException {
        if (adminToken.length < 32) {
            throw new LicenseException("O token administrativo precisa ter pelo menos 32 caracteres.");
        }
    }

    private static String validatedBaseUrl(String value) throws LicenseException {
        if (value == null || value.trim().isEmpty()) {
            throw new LicenseException("A URL pública do Supabase não foi configurada neste APK.");
        }
        try {
            URI uri = new URI(value.trim());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || !host.toLowerCase(Locale.ROOT).endsWith(".supabase.co")
                    || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || (uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))
                    || uri.getQuery() != null || uri.getFragment() != null) {
                throw new LicenseException("A URL pública do Supabase neste APK é inválida.");
            }
            return "https://" + host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            throw new LicenseException("A URL pública do Supabase neste APK é inválida.");
        }
    }

    private static void validatePublicApiKey(String value) throws LicenseException {
        if (value == null || value.trim().isEmpty()) {
            throw new LicenseException("A chave pública do Supabase não foi configurada neste APK.");
        }
        String key = value.trim();
        if (key.startsWith("sb_publishable_")) {
            if (!key.matches("sb_publishable_[A-Za-z0-9_-]+")) {
                throw new LicenseException("A chave pública do Supabase neste APK é inválida.");
            }
            return;
        }
        if (key.startsWith("sb_secret_")) {
            throw new LicenseException("Configuração recusada: uma chave secreta não pode ser usada no APK.");
        }
        String[] jwt = key.split("\\.", -1);
        if (jwt.length != 3) {
            throw new LicenseException("Use somente a chave pública anon ou publishable do Supabase.");
        }
        try {
            byte[] payload = Base64.decode(jwt[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            JSONObject claims = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            if (!"anon".equals(claims.optString("role", ""))) {
                throw new LicenseException("Configuração recusada: o APK aceita somente uma chave pública anon.");
            }
        } catch (IllegalArgumentException | JSONException e) {
            throw new LicenseException("A chave pública do Supabase neste APK é inválida.");
        }
    }

    private static String readBounded(InputStream input) throws IOException, LicenseException {
        if (input == null) throw new LicenseException("Resposta vazia do serviço de licenças.");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        int total = 0;
        int read;
        try {
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new LicenseException("Resposta inválida do serviço de licenças.");
                }
                output.write(buffer, 0, read);
            }
        } finally {
            try { input.close(); } catch (IOException ignored) { }
            Arrays.fill(buffer, (byte) 0);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String messageForStatus(int status) {
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED || status == HttpURLConnection.HTTP_FORBIDDEN) {
            return "Token administrativo recusado pelo Supabase.";
        }
        if (status == HttpURLConnection.HTTP_NOT_FOUND) {
            return "Função de licenças não encontrada; confira a implantação no Supabase.";
        }
        if (status == HttpURLConnection.HTTP_BAD_REQUEST) {
            return "Plano, produto ou solicitação recusados pelo serviço de licenças.";
        }
        if (status >= 500) return "Erro temporário no serviço de licenças. Tente novamente.";
        return "O Supabase recusou a solicitação (HTTP " + status + ").";
    }

    private static String messageForNetworkError(IOException error) {
        if (error instanceof java.net.UnknownHostException) {
            return "Não foi possível localizar o Supabase. Confira a conexão com a internet.";
        }
        if (error instanceof java.net.SocketTimeoutException) {
            return "O Supabase demorou a responder. Confira a conexão e tente novamente.";
        }
        if (error instanceof javax.net.ssl.SSLException) {
            return "Falha na conexão HTTPS com o Supabase. Confira a data e a conexão do aparelho.";
        }
        return "Falha de conexão com o Supabase. Verifique a internet e tente novamente.";
    }
}
