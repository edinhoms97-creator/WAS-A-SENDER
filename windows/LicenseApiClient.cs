using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Web.Script.Serialization;

namespace WasLicenseApi {
    public sealed class ApiSettings {
        public string SupabaseUrl;
        public string AnonKey;

        private static void ValidatePublicApiKey(string value, bool allowLocalTestKey) {
            string key = (value ?? "").Trim();
            if (allowLocalTestKey && String.Equals(key, "test-public-key", StringComparison.Ordinal)) return;
            if (key.StartsWith("sb_secret_", StringComparison.Ordinal)) {
                throw new InvalidOperationException("Configuração recusada: uma chave secreta do Supabase não pode ser usada no cliente.");
            }
            if (key.StartsWith("sb_publishable_", StringComparison.Ordinal)) {
                const string prefix = "sb_publishable_";
                if (key.Length == prefix.Length) throw new InvalidOperationException("A chave pública do Supabase é inválida.");
                for (int i = prefix.Length; i < key.Length; i++) {
                    char ch = key[i];
                    if (!((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') ||
                          (ch >= '0' && ch <= '9') || ch == '_' || ch == '-')) {
                        throw new InvalidOperationException("A chave pública do Supabase é inválida.");
                    }
                }
                return;
            }

            string[] parts = key.Split('.');
            if (parts.Length != 3 || String.IsNullOrEmpty(parts[1])) {
                throw new InvalidOperationException("Use somente uma chave anon/publishable pública do Supabase.");
            }
            Dictionary<string, object> claims;
            try {
                string payload = parts[1].Replace('-', '+').Replace('_', '/');
                payload += new string('=', (4 - payload.Length % 4) % 4);
                claims = new JavaScriptSerializer().Deserialize<Dictionary<string, object>>(
                    Encoding.UTF8.GetString(Convert.FromBase64String(payload)));
            } catch (Exception) {
                throw new InvalidOperationException("A chave pública do Supabase é inválida.");
            }
            object role;
            if (claims == null || !claims.TryGetValue("role", out role) ||
                !String.Equals(Convert.ToString(role, CultureInfo.InvariantCulture), "anon", StringComparison.Ordinal)) {
                throw new InvalidOperationException("Configuração recusada: use somente a chave pública anon do Supabase.");
            }
        }

        public static ApiSettings Load(string baseDirectory) {
            string url = Environment.GetEnvironmentVariable("WAS_LICENSE_SUPABASE_URL");
            string anon = Environment.GetEnvironmentVariable("WAS_LICENSE_SUPABASE_ANON_KEY");
            string path = Path.Combine(baseDirectory ?? AppDomain.CurrentDomain.BaseDirectory, "license-api.json");
            if ((String.IsNullOrWhiteSpace(url) || String.IsNullOrWhiteSpace(anon)) && File.Exists(path)) {
                try {
                    var serializer = new JavaScriptSerializer();
                    var values = serializer.Deserialize<Dictionary<string, object>>(File.ReadAllText(path, Encoding.UTF8));
                    object value;
                    if (values != null && String.IsNullOrWhiteSpace(url) && values.TryGetValue("supabaseUrl", out value)) url = Convert.ToString(value, CultureInfo.InvariantCulture);
                    if (values != null && String.IsNullOrWhiteSpace(anon) && values.TryGetValue("anonKey", out value)) anon = Convert.ToString(value, CultureInfo.InvariantCulture);
                } catch { }
            }
            if (String.IsNullOrWhiteSpace(url)) throw new InvalidOperationException("A API de licenças não está configurada.");
            Uri parsed;
            if (!Uri.TryCreate(url.Trim(), UriKind.Absolute, out parsed) ||
                (parsed.Scheme != Uri.UriSchemeHttps && !(parsed.IsLoopback && parsed.Scheme == Uri.UriSchemeHttp))) {
                throw new InvalidOperationException("A URL da API de licenças deve usar HTTPS.");
            }
            if (String.IsNullOrWhiteSpace(anon)) throw new InvalidOperationException("A chave pública do Supabase não está configurada.");
            string publicKey = anon.Trim();
            bool allowLocalTestKey = parsed.IsLoopback && parsed.Scheme == Uri.UriSchemeHttp
                && String.Equals(publicKey, "test-public-key", StringComparison.Ordinal);
            ValidatePublicApiKey(publicKey, allowLocalTestKey);
            return new ApiSettings { SupabaseUrl = url.Trim().TrimEnd('/'), AnonKey = publicKey };
        }
    }

    public sealed class LicenseCheckResponse {
        public bool Valid;
        public string Status;
        public string ProductCode;
        public string PlanCode;
        public DateTime IssuedUtc;
        public DateTime ActivatedUtc;
        public DateTime ExpiresUtc;
        public DateTime ServerNowUtc;
    }

    public sealed class LicenseIssueResponse {
        public string Key;
        public string ProductCode;
        public string PlanCode;
        public string Status;
        public DateTime IssuedUtc;
        public string ExpirationPolicy;
    }

    public sealed class LicenseRevokeResponse {
        public bool Ok;
        public string ProductCode;
        public string Status;
    }

    public static class LicenseApiClient {
        private static readonly JavaScriptSerializer Json = new JavaScriptSerializer();

        private static string Endpoint(ApiSettings settings, string function) {
            return settings.SupabaseUrl.TrimEnd('/') + "/functions/v1/" + function;
        }

        private static bool IsProductCode(string value) {
            return String.Equals(value, "was", StringComparison.Ordinal)
                || String.Equals(value, "macrodiv", StringComparison.Ordinal);
        }

        private static Dictionary<string, object> ReadObject(string responseText) {
            var result = Json.Deserialize<Dictionary<string, object>>(responseText);
            if (result == null) throw new InvalidOperationException("Resposta inválida do serviço de licenças.");
            return result;
        }

        private static string ReadResponseText(HttpWebResponse response) {
            using (var stream = response.GetResponseStream())
            using (var reader = new StreamReader(stream, Encoding.UTF8)) return reader.ReadToEnd();
        }

        private static Dictionary<string, object> Post(ApiSettings settings, string function,
                IDictionary<string, object> data, string adminToken, bool allowLicenseNotFound) {
            try { ServicePointManager.SecurityProtocol = ServicePointManager.SecurityProtocol | (SecurityProtocolType)3072; } catch { }
            byte[] body = Encoding.UTF8.GetBytes(Json.Serialize(data));
            var request = (HttpWebRequest)WebRequest.Create(Endpoint(settings, function));
            request.Method = "POST";
            request.ContentType = "application/json; charset=utf-8";
            request.Accept = "application/json";
            request.UserAgent = "WAS-A-SENDER-License/1.0";
            request.Timeout = 12000;
            request.ReadWriteTimeout = 12000;
            request.ContentLength = body.Length;
            request.Headers["apikey"] = settings.AnonKey;
            // Edge Functions have verify_jwt=false; the public apikey header is sufficient and
            // also supports the newer non-JWT publishable-key format.
            if (!String.IsNullOrEmpty(adminToken)) request.Headers["x-license-admin-token"] = adminToken;
            try {
                using (Stream stream = request.GetRequestStream()) stream.Write(body, 0, body.Length);
            } finally {
                Array.Clear(body, 0, body.Length);
            }

            try {
                using (var response = (HttpWebResponse)request.GetResponse()) {
                    return ReadObject(ReadResponseText(response));
                }
            } catch (WebException error) {
                var response = error.Response as HttpWebResponse;
                if (!allowLicenseNotFound || response == null || response.StatusCode != HttpStatusCode.NotFound) throw;
                using (response) return ReadObject(ReadResponseText(response));
            }
        }

        private static DateTime ReadDate(IDictionary<string, object> values, string name) {
            object value;
            if (!values.TryGetValue(name, out value) || value == null) return DateTime.MinValue;
            DateTime result;
            if (!DateTime.TryParse(Convert.ToString(value, CultureInfo.InvariantCulture), CultureInfo.InvariantCulture,
                    DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out result)) return DateTime.MinValue;
            return DateTime.SpecifyKind(result, DateTimeKind.Utc);
        }

        private static string ReadString(IDictionary<string, object> values, string name, string fallback) {
            object value;
            return values.TryGetValue(name, out value) && value != null ? Convert.ToString(value, CultureInfo.InvariantCulture) : fallback;
        }

        private static bool ReadBool(IDictionary<string, object> values, string name) {
            object value;
            if (!values.TryGetValue(name, out value) || value == null) return false;
            if (value is bool) return (bool)value;
            bool parsed;
            return Boolean.TryParse(Convert.ToString(value, CultureInfo.InvariantCulture), out parsed) && parsed;
        }

        private static bool IsSha256Hash(string value) {
            if (String.IsNullOrEmpty(value) || value.Length != 64) return false;
            for (int i = 0; i < value.Length; i++) {
                char ch = value[i];
                if (!((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f'))) return false;
            }
            return true;
        }

        public static string HashNormalizedKey(string key) {
            var normalized = new StringBuilder(key == null ? 0 : key.Length);
            if (key != null) {
                foreach (char value in key) {
                    if (value == '-' || Char.IsWhiteSpace(value)) continue;
                    normalized.Append(Char.ToUpperInvariant(value));
                }
            }
            byte[] bytes = Encoding.ASCII.GetBytes(normalized.ToString());
            byte[] digest;
            using (SHA256 sha = SHA256.Create()) digest = sha.ComputeHash(bytes);
            Array.Clear(bytes, 0, bytes.Length);
            var hex = new StringBuilder(digest.Length * 2);
            for (int i = 0; i < digest.Length; i++) hex.Append(digest[i].ToString("x2", CultureInfo.InvariantCulture));
            Array.Clear(digest, 0, digest.Length);
            return hex.ToString();
        }

        public static LicenseCheckResponse Validate(string apiBaseDirectory, string keyHash, string planCode) {
            return Validate(apiBaseDirectory, keyHash, planCode, "was");
        }

        public static LicenseCheckResponse Validate(string apiBaseDirectory, string keyHash,
                string planCode, string productCode) {
            if (!IsSha256Hash(keyHash)) throw new InvalidOperationException("Chave inválida.");
            if (!IsProductCode(productCode)) throw new InvalidOperationException("Produto inválido.");
            var settings = ApiSettings.Load(apiBaseDirectory);
            var result = Post(settings, "license-check", new Dictionary<string, object> {
                { "key_hash", keyHash },
                { "plan_code", planCode },
                { "product_code", productCode }
            }, null, false);
            return new LicenseCheckResponse {
                Valid = ReadBool(result, "valid"),
                Status = ReadString(result, "status", "invalid"),
                ProductCode = ReadString(result, "product_code", productCode),
                PlanCode = ReadString(result, "plan_code", planCode),
                IssuedUtc = ReadDate(result, "issued_at"),
                ActivatedUtc = ReadDate(result, "activated_at"),
                ExpiresUtc = ReadDate(result, "expires_at"),
                ServerNowUtc = ReadDate(result, "server_now")
            };
        }

        public static LicenseIssueResponse Generate(string apiBaseDirectory, string planCode, string adminToken) {
            return Generate(apiBaseDirectory, "was", planCode, adminToken);
        }

        public static LicenseIssueResponse Generate(string apiBaseDirectory, string productCode,
                string planCode, string adminToken) {
            if (String.IsNullOrWhiteSpace(adminToken)) throw new InvalidOperationException("Informe o token administrativo do serviço de licenças.");
            if (!IsProductCode(productCode)) throw new InvalidOperationException("Selecione um produto válido.");
            var settings = ApiSettings.Load(apiBaseDirectory);
            var result = Post(settings, "license-admin", new Dictionary<string, object> {
                { "action", "issue" },
                { "product_code", productCode },
                { "plan_code", planCode }
            }, adminToken, false);
            return new LicenseIssueResponse {
                Key = ReadString(result, "key", ""),
                ProductCode = ReadString(result, "product_code", ""),
                PlanCode = ReadString(result, "plan_code", planCode),
                Status = ReadString(result, "status", "issued"),
                IssuedUtc = ReadDate(result, "issued_at"),
                ExpirationPolicy = ReadString(result, "expiration_policy", "first_activation")
            };
        }

        public static LicenseRevokeResponse RevokeLicense(string apiBaseDirectory,
                string keyHash, string productCode, string adminToken) {
            if (String.IsNullOrWhiteSpace(adminToken)) throw new InvalidOperationException("Informe o token administrativo do serviço de licenças.");
            if (!IsSha256Hash(keyHash)) throw new InvalidOperationException("Chave inválida.");
            if (!IsProductCode(productCode)) throw new InvalidOperationException("Selecione um produto válido.");
            var settings = ApiSettings.Load(apiBaseDirectory);
            var result = Post(settings, "license-admin", new Dictionary<string, object> {
                { "action", "revoke" },
                { "product_code", productCode },
                { "key_hash", keyHash }
            }, adminToken, true);
            string returnedProduct = ReadString(result, "product_code", "");
            if (!String.Equals(returnedProduct, productCode, StringComparison.Ordinal)) {
                throw new InvalidOperationException("Resposta inválida do serviço de licenças.");
            }
            return new LicenseRevokeResponse {
                Ok = ReadBool(result, "ok"),
                ProductCode = returnedProduct,
                Status = ReadString(result, "status", "not_found")
            };
        }

        public static bool Revoke(string apiBaseDirectory, string keyHash, string adminToken) {
            return RevokeLicense(apiBaseDirectory, keyHash, "was", adminToken).Ok;
        }

        public static bool Revoke(string apiBaseDirectory, string keyHash,
                string productCode, string adminToken) {
            return RevokeLicense(apiBaseDirectory, keyHash, productCode, adminToken).Ok;
        }
    }
}
