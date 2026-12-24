using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Net;
using System.Text;
using System.Web.Script.Serialization;

namespace WasLicenseApi {
    public sealed class ApiSettings {
        public string SupabaseUrl;
        public string AnonKey;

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
            return new ApiSettings { SupabaseUrl = url.Trim().TrimEnd('/'), AnonKey = anon.Trim() };
        }
    }

    public sealed class LicenseCheckResponse {
        public bool Valid;
        public string Status;
        public string PlanCode;
        public DateTime IssuedUtc;
        public DateTime ActivatedUtc;
        public DateTime ExpiresUtc;
        public DateTime ServerNowUtc;
    }

    public sealed class LicenseIssueResponse {
        public string Key;
        public string PlanCode;
        public string Status;
        public DateTime IssuedUtc;
        public string ExpirationPolicy;
    }

    public static class LicenseApiClient {
        private static readonly JavaScriptSerializer Json = new JavaScriptSerializer();

        private static string Endpoint(ApiSettings settings, string function) {
            return settings.SupabaseUrl.TrimEnd('/') + "/functions/v1/" + function;
        }

        private static Dictionary<string, object> Post(ApiSettings settings, string function,
                IDictionary<string, object> data, string adminToken) {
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
            using (Stream stream = request.GetRequestStream()) stream.Write(body, 0, body.Length);

            string responseText;
            using (var response = (HttpWebResponse)request.GetResponse())
            using (var stream = response.GetResponseStream())
            using (var reader = new StreamReader(stream, Encoding.UTF8)) responseText = reader.ReadToEnd();
            var result = Json.Deserialize<Dictionary<string, object>>(responseText);
            if (result == null) throw new InvalidOperationException("Resposta inválida do serviço de licenças.");
            return result;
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

        public static LicenseCheckResponse Validate(string apiBaseDirectory, string keyHash, string planCode) {
            var settings = ApiSettings.Load(apiBaseDirectory);
            if (String.IsNullOrEmpty(keyHash) || keyHash.Length != 64) throw new InvalidOperationException("Chave inválida.");
            var result = Post(settings, "license-check", new Dictionary<string, object> {
                { "key_hash", keyHash.ToLowerInvariant() },
                { "plan_code", planCode }
            }, null);
            return new LicenseCheckResponse {
                Valid = ReadBool(result, "valid"),
                Status = ReadString(result, "status", "invalid"),
                PlanCode = ReadString(result, "plan_code", planCode),
                IssuedUtc = ReadDate(result, "issued_at"),
                ActivatedUtc = ReadDate(result, "activated_at"),
                ExpiresUtc = ReadDate(result, "expires_at"),
                ServerNowUtc = ReadDate(result, "server_now")
            };
        }

        public static LicenseIssueResponse Generate(string apiBaseDirectory, string planCode, string adminToken) {
            if (String.IsNullOrWhiteSpace(adminToken)) throw new InvalidOperationException("Informe o token administrativo do serviço de licenças.");
            var settings = ApiSettings.Load(apiBaseDirectory);
            var result = Post(settings, "license-admin", new Dictionary<string, object> {
                { "action", "issue" },
                { "plan_code", planCode }
            }, adminToken);
            return new LicenseIssueResponse {
                Key = ReadString(result, "key", ""),
                PlanCode = ReadString(result, "plan_code", planCode),
                Status = ReadString(result, "status", "issued"),
                IssuedUtc = ReadDate(result, "issued_at"),
                ExpirationPolicy = ReadString(result, "expiration_policy", "first_activation")
            };
        }

        public static bool Revoke(string apiBaseDirectory, string keyHash, string adminToken) {
            if (String.IsNullOrWhiteSpace(adminToken)) throw new InvalidOperationException("Informe o token administrativo do serviço de licenças.");
            var settings = ApiSettings.Load(apiBaseDirectory);
            var result = Post(settings, "license-admin", new Dictionary<string, object> {
                { "action", "revoke" },
                { "key_hash", keyHash }
            }, adminToken);
            return ReadBool(result, "ok");
        }
    }
}
