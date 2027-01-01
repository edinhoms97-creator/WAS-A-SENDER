param([Parameter(Mandatory=$true)][string]$KeygenPath)
$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Teste Keygen online::' + $_.Exception.Message); throw }
if (!(Test-Path -LiteralPath $KeygenPath)) { throw 'Keygen.exe de teste não encontrado.' }
$dir = Split-Path -Parent $KeygenPath
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$source = Join-Path $env:RUNNER_TEMP 'OnlineKeygenTest.cs'
$exe = Join-Path $dir 'OnlineKeygenTest.exe'
$config = Join-Path $dir 'license-api.json'
$stateDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER Keygen'
$used = Join-Path $stateDir 'online-test-issued.dat'
$hadUrlEnv = Test-Path Env:WAS_LICENSE_SUPABASE_URL
$hadAnonEnv = Test-Path Env:WAS_LICENSE_SUPABASE_ANON_KEY
$oldUrlEnv = $env:WAS_LICENSE_SUPABASE_URL
$oldAnonEnv = $env:WAS_LICENSE_SUPABASE_ANON_KEY
# The test uses only its local mock even when production endpoint variables exist in Actions.
$env:WAS_LICENSE_SUPABASE_URL = ''
$env:WAS_LICENSE_SUPABASE_ANON_KEY = ''

@'
using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Text;
using System.Threading;
using WasKeygen;
using WasLicenseApi;

internal sealed class MockAdminServer : IDisposable {
  private readonly TcpListener listener;
  private readonly Thread thread;
  private readonly string planCode;
  private readonly string productCode;
  private readonly string action;
  private volatile string error;
  private volatile string requestBody;
  private volatile string adminHeader;
  private volatile int requestCount;
  public int Port { get; private set; }
  public string Error { get { return error; } }
  public string RequestBody { get { return requestBody; } }
  public string AdminHeader { get { return adminHeader; } }
  public int RequestCount { get { return requestCount; } }
  public MockAdminServer(string selectedProductCode, string selectedPlanCode, string selectedAction) {
    productCode = selectedProductCode;
    planCode = selectedPlanCode;
    action = selectedAction;
    listener = new TcpListener(System.Net.IPAddress.Loopback, 0); listener.Start();
    Port = ((IPEndPoint)listener.LocalEndpoint).Port;
    thread = new Thread(Loop); thread.IsBackground = true; thread.Start();
  }
  private void Loop() {
    TcpClient client = null;
    try {
      client = listener.AcceptTcpClient();
      using (client) using (NetworkStream stream = client.GetStream()) using (StreamReader reader = new StreamReader(stream, Encoding.UTF8, false, 4096, true)) {
        string requestLine = reader.ReadLine();
        if (String.IsNullOrEmpty(requestLine) || requestLine.IndexOf("/functions/v1/license-admin", StringComparison.Ordinal) < 0) throw new Exception("unexpected endpoint");
        requestCount++;
        int length = 0; string line;
        while (!String.IsNullOrEmpty(line = reader.ReadLine())) {
          int colon = line.IndexOf(':'); if (colon < 0) continue;
          string name = line.Substring(0, colon).Trim(); string value = line.Substring(colon + 1).Trim();
          if (name.Equals("Content-Length", StringComparison.OrdinalIgnoreCase)) Int32.TryParse(value, out length);
          if (name.Equals("x-license-admin-token", StringComparison.OrdinalIgnoreCase)) adminHeader = value;
        }
        char[] body = new char[length]; int got = 0;
        while (got < body.Length) { int n = reader.Read(body, got, body.Length - got); if (n <= 0) break; got += n; }
        requestBody = new string(body, 0, got);
        if (got != length) throw new Exception("request body truncated");
        string prefix = productCode == "macrodiv" ? "MCR-" : "WAS-";
        string key = prefix + planCode + "-ABCDE-FGHJK-MNPQR-STUVW";
        string response = action == "revoke"
          ? "{\"ok\":true,\"product_code\":\"" + productCode + "\",\"status\":\"revoked\"}"
          : "{\"key\":\"" + key + "\",\"product_code\":\"" + productCode + "\",\"plan_code\":\"" + planCode + "\",\"plan_label\":\"test\",\"status\":\"issued\",\"issued_at\":\"2026-12-18T00:00:00Z\",\"activated_at\":null,\"expires_at\":null,\"expiration_policy\":\"first_activation\"}";
        byte[] payload = Encoding.UTF8.GetBytes(response);
        string statusLine = action == "revoke" ? "HTTP/1.1 200 OK" : "HTTP/1.1 201 Created";
        byte[] headers = Encoding.ASCII.GetBytes(statusLine + "\r\nContent-Type: application/json\r\nContent-Length: " + payload.Length + "\r\nConnection: close\r\n\r\n");
        stream.Write(headers, 0, headers.Length); stream.Write(payload, 0, payload.Length); stream.Flush();
      }
    } catch (Exception ex) { error = ex.Message; }
    finally { if (client != null) try { client.Close(); } catch { } }
  }
  public void Dispose() { try { listener.Stop(); } catch { } try { if (thread != null) thread.Join(3000); } catch { } }
}

public static class OnlineKeygenTest {
  private static void Assert(bool value, string message) { if (!value) throw new Exception(message); }
  private static string JwtForRole(string role) {
    string payload = Convert.ToBase64String(Encoding.UTF8.GetBytes("{\"role\":\"" + role + "\"}"))
      .TrimEnd('=').Replace('+', '-').Replace('/', '_');
    return "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." + payload + ".mock-signature";
  }
  private static bool ApiKeyAccepted(string key, bool localMock) {
    string oldUrl = Environment.GetEnvironmentVariable("WAS_LICENSE_SUPABASE_URL");
    string oldKey = Environment.GetEnvironmentVariable("WAS_LICENSE_SUPABASE_ANON_KEY");
    try {
      Environment.SetEnvironmentVariable("WAS_LICENSE_SUPABASE_URL",
        localMock ? "http://127.0.0.1:54321" : "https://example.supabase.co");
      Environment.SetEnvironmentVariable("WAS_LICENSE_SUPABASE_ANON_KEY", key);
      return ApiSettings.Load(Path.GetTempPath()).AnonKey == key;
    } catch (InvalidOperationException) {
      return false;
    } finally {
      Environment.SetEnvironmentVariable("WAS_LICENSE_SUPABASE_URL", oldUrl);
      Environment.SetEnvironmentVariable("WAS_LICENSE_SUPABASE_ANON_KEY", oldKey);
    }
  }
  public static int Main(string[] args) {
    try {
      Assert(ApiKeyAccepted("sb_publishable_abcdefghijklmnopqrstuvwxyz123456", false), "Supabase publishable key accepted");
      Assert(ApiKeyAccepted(JwtForRole("anon"), false), "legacy Supabase anon JWT accepted");
      Assert(!ApiKeyAccepted(JwtForRole("service_role"), false), "legacy service_role JWT rejected");
      Assert(!ApiKeyAccepted("sb_secret_abcdefghijklmnopqrstuvwxyz123456", false), "Supabase secret key rejected");
      Assert(!ApiKeyAccepted("test-public-key", false), "synthetic mock key rejected for public endpoints");
      Assert(ApiKeyAccepted("test-public-key", true), "synthetic mock key allowed only for loopback tests");
      Assembly a = Assembly.LoadFrom(args[0]);
      int keyCount = 0;
      using (Stream s = a.GetManifestResourceStream("WasKeygen.Keys")) {
        if (s == null) throw new Exception("legacy key resource missing");
        using (StreamReader r = new StreamReader(s)) while (r.ReadLine() != null) keyCount++;
      }
      Assert(keyCount == 2000, "legacy Android-compatible key batch count");
      string used = args[1]; if (File.Exists(used)) File.Delete(used);
      var store = new KeyStore(used);
      string first = store.Issue(); string second = new KeyStore(used).Issue();
      Assert(first.StartsWith("WAS1-") && second.StartsWith("WAS1-") && first != second, "legacy sequential key generation");

      string[] expectedCodes = { "T7", "M1", "M3", "M6", "M12" };
      string[] expectedTerms = { "7 dias", "1 m\u00eas", "3 meses", "6 meses", "12 meses" };
      string[] labels = OnlineLicensePlans.Labels;
      Assert(labels.Length == expectedCodes.Length, "all five plan labels are available");
      for (int i = 0; i < labels.Length; i++) {
        Assert(labels[i].Contains(expectedCodes[i]) && labels[i].Contains(expectedTerms[i]) && !labels[i].Contains("Teste"),
          expectedCodes[i] + " label mismatch: actual=[" + labels[i] + "] expectedTerm=[" + expectedTerms[i] + "] and no test marking");
      }
      bool invalidIndexRejected = false;
      try { OnlineLicensePlans.CodeAt(-1); } catch (InvalidOperationException) { invalidIndexRejected = true; }
      Assert(invalidIndexRejected, "invalid plan selection rejected");
      string[] productCodes = { "was", "macrodiv" };
      string[] productLabels = OnlineLicenseProducts.Labels;
      Assert(OnlineLicenseProducts.ProductCodes.Length == productCodes.Length, "two product choices are available");
      Assert(productLabels.Length == 2 && productLabels[0] == "WAS A SENDER" && productLabels[1] == "MACRODIV",
        "product selector displays both product names in uppercase");
      const string adminToken = "mock-admin-token-not-a-production-secret";
      for (int p = 0; p < productCodes.Length; p++) {
        string productCode = productCodes[p];
        Assert(OnlineLicenseProducts.IsSupported(productCode), productCode + " is a supported product");
        for (int i = 0; i < expectedCodes.Length; i++) {
          string code = OnlineLicensePlans.CodeAt(i);
          Assert(code == expectedCodes[i], "selected label maps to backend plan " + expectedCodes[i]);
          using (MockAdminServer server = new MockAdminServer(productCode, code, "issue")) {
            string config = "{\"supabaseUrl\":\"http://127.0.0.1:" + server.Port + "\",\"anonKey\":\"test-public-key\"}";
            File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "license-api.json"), config, new UTF8Encoding(false));
            LicenseIssueResponse online = LicenseApiClient.Generate(AppDomain.CurrentDomain.BaseDirectory, productCode, code, adminToken);
            string productPrefix = productCode == "macrodiv" ? "MCR-" : "WAS-";
            string expectedKey = productPrefix + code + "-ABCDE-FGHJK-MNPQR-STUVW";
            Assert(online.Key == expectedKey, productCode + "/" + code + " returns the server-issued prefix");
            Assert(OnlineLicensePlans.IsValidIssuedKey(online.Key, code, productCode), productCode + "/" + code + " key matches selected product and plan");
            string otherProduct = productCode == "macrodiv" ? "was" : "macrodiv";
            Assert(!OnlineLicensePlans.IsValidIssuedKey(online.Key, code, otherProduct), productCode + " key cannot be used as " + otherProduct);
            Assert(!OnlineLicensePlans.IsValidIssuedKey(online.Key, code == "T7" ? "M1" : "T7", productCode), productCode + " key cannot be used as another plan");
            if (code == "T7") {
              Assert(!OnlineLicensePlans.IsValidIssuedKey(productPrefix + "T7-ABCDE-FGHJK-MNPQR-STUV", "T7", productCode), productCode + " short payload is rejected");
              Assert(!OnlineLicensePlans.IsValidIssuedKey(productPrefix + "T7-ABCDE-FGHJK-MNPQR-STUVO", "T7", productCode), productCode + " ambiguous O character is rejected");
              Assert(OnlineLicensePlans.IsValidIssuedKey(productPrefix + "T7-ABCD-EFGH-JKMN-PQRS-TUVW", "T7", productCode), productCode + " cosmetic separators remain accepted");
            }
            Assert(online.ProductCode == productCode && online.PlanCode == code && online.Status == "issued"
              && online.ExpirationPolicy == "first_activation", productCode + "/" + code + " issue response includes stored product scope");
            Assert(server.AdminHeader == adminToken, productCode + "/" + code + " admin token header");
            Assert(server.RequestCount == 1, productCode + "/" + code + " performs one issue request");
            Assert(server.RequestBody != null && server.RequestBody.Contains("\"action\":\"issue\"")
              && server.RequestBody.Contains("\"product_code\":\"" + productCode + "\"")
              && server.RequestBody.Contains("\"plan_code\":\"" + code + "\""), productCode + "/" + code + " issue request scope");
            Assert(String.IsNullOrEmpty(server.Error), productCode + "/" + code + " mock server error: " + server.Error);
          }
        }

        string revokePrefix = productCode == "macrodiv" ? "MCR-" : "WAS-";
        string revokeKey = (revokePrefix + "M1-ABCDE-FGHJK-MNPQR-STUVW").ToLowerInvariant().Replace("-", " ");
        Assert(OnlineLicensePlans.PlanCodeForKey(revokeKey, productCode) == "M1", productCode + " key normalization before revoke");
        string expectedHash = LicenseApiClient.HashNormalizedKey(revokeKey);
        Assert(expectedHash.Length == 64 && expectedHash == LicenseApiClient.HashNormalizedKey(revokePrefix + "M1-ABCDE-FGHJK-MNPQR-STUVW"),
          productCode + " normalized SHA-256 ignores spaces, separators, and case");
        if (productCode == "macrodiv") {
          Assert(expectedHash == "04693de0fff4a4090fac1274951ae4b623ca1f3cc69117db021f5328aab7ac1b",
            "Macrodiv SHA-256 matches the server normalization contract");
        }
        using (MockAdminServer server = new MockAdminServer(productCode, "M1", "revoke")) {
          string config = "{\"supabaseUrl\":\"http://127.0.0.1:" + server.Port + "\",\"anonKey\":\"test-public-key\"}";
          File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "license-api.json"), config, new UTF8Encoding(false));
          LicenseRevokeResponse revoked = LicenseApiClient.RevokeLicense(
            AppDomain.CurrentDomain.BaseDirectory, expectedHash, productCode, adminToken);
          Assert(revoked.Ok && revoked.Status == "revoked" && revoked.ProductCode == productCode,
            productCode + " revoke response confirms stored product scope");
          Assert(server.RequestBody != null && server.RequestBody.Contains("\"action\":\"revoke\"")
            && server.RequestBody.Contains("\"product_code\":\"" + productCode + "\"")
            && server.RequestBody.Contains("\"key_hash\":\"" + expectedHash + "\"")
            && !server.RequestBody.Contains(revokeKey), productCode + " revoke sends only hash and selected scope");
          Assert(server.AdminHeader == adminToken && server.RequestCount == 1, productCode + " revoke uses one authenticated request");
          Assert(String.IsNullOrEmpty(server.Error), productCode + " revoke mock server error: " + server.Error);
        }
      }
      Console.WriteLine("ONLINE_KEYGEN_TEST_OK legacyBatch=2000 legacyIssue=verified products=2 plans=5 issueAndRevoke=verified normalizedHash=verified adminHeader=verified");
      return 0;
    } catch (Exception ex) {
      Console.Error.WriteLine("ONLINE_KEYGEN_TEST_FAILED " + ex.Message);
      return 1;
    }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8

try {
    $compile = & $csc /nologo /target:exe /utf8output /platform:x86 "/out:$exe" /reference:System.dll /reference:System.Core.dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:System.Security.dll /reference:System.Web.Extensions.dll "/reference:$KeygenPath" $source 2>&1
    if ($LASTEXITCODE -ne 0) {
        $compile | ForEach-Object { Write-Host ("::error title=Compilação teste Keygen::$_") }
        throw 'Não foi possível compilar o teste do Keygen.'
    }
    Push-Location -LiteralPath $dir
    try { $testOutput = @(& $exe $KeygenPath $used 2>&1); $rc = $LASTEXITCODE } finally { Pop-Location }
    if ($rc -ne 0) {
        $detail = (@($testOutput | ForEach-Object { $_.ToString() } | Where-Object { $_ -match '^ONLINE_KEYGEN_TEST_FAILED ' }) -join ' | ')
        if ([string]::IsNullOrWhiteSpace($detail)) { $detail = 'O processo de teste encerrou sem diagnóstico textual.' }
        $detail = $detail.Replace('mock-admin-token-not-a-production-secret', '[redacted]')
        $detail = $detail.Replace('test-public-key', '[public-test-key]')
        $detail = $detail.Replace('%', '%25').Replace("`r", '%0D').Replace("`n", '%0A')
        Write-Host ("::error title=Diagnóstico teste Keygen::" + $detail)
        throw "Teste do Keygen falhou (exit=$rc)."
    }
    foreach ($line in $testOutput) { Write-Host $line.ToString() }
} finally {
    Remove-Item -LiteralPath $exe, $source, $used -Force -ErrorAction SilentlyContinue
    if ($hadUrlEnv) { $env:WAS_LICENSE_SUPABASE_URL = $oldUrlEnv } else { Remove-Item Env:WAS_LICENSE_SUPABASE_URL -ErrorAction SilentlyContinue }
    if ($hadAnonEnv) { $env:WAS_LICENSE_SUPABASE_ANON_KEY = $oldAnonEnv } else { Remove-Item Env:WAS_LICENSE_SUPABASE_ANON_KEY -ErrorAction SilentlyContinue }
}
