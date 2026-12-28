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
  private volatile string error;
  private volatile string requestBody;
  private volatile string adminHeader;
  private volatile int requestCount;
  public int Port { get; private set; }
  public string Error { get { return error; } }
  public string RequestBody { get { return requestBody; } }
  public string AdminHeader { get { return adminHeader; } }
  public int RequestCount { get { return requestCount; } }
  public MockAdminServer(string selectedPlanCode) {
    planCode = selectedPlanCode;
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
        string key = "WAS-" + planCode + "-ABCDE-FGHJK-MNPQR-STUVW";
        string response = "{\"key\":\"" + key + "\",\"plan_code\":\"" + planCode + "\",\"plan_label\":\"test\",\"status\":\"issued\",\"issued_at\":\"2026-12-18T00:00:00Z\",\"activated_at\":null,\"expires_at\":null,\"expiration_policy\":\"first_activation\"}";
        byte[] payload = Encoding.UTF8.GetBytes(response);
        byte[] headers = Encoding.ASCII.GetBytes("HTTP/1.1 201 Created\r\nContent-Type: application/json\r\nContent-Length: " + payload.Length + "\r\nConnection: close\r\n\r\n");
        stream.Write(headers, 0, headers.Length); stream.Write(payload, 0, payload.Length); stream.Flush();
      }
    } catch (Exception ex) { error = ex.Message; }
    finally { if (client != null) try { client.Close(); } catch { } }
  }
  public void Dispose() { try { listener.Stop(); } catch { } try { if (thread != null) thread.Join(3000); } catch { } }
}

public static class OnlineKeygenTest {
  private static void Assert(bool value, string message) { if (!value) throw new Exception(message); }
  public static int Main(string[] args) {
    try {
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
      string[] expectedTerms = { "7 dias", "1 mês", "3 meses", "6 meses", "12 meses" };
      string[] labels = OnlineLicensePlans.Labels;
      Assert(labels.Length == expectedCodes.Length, "all five plan labels are available");
      for (int i = 0; i < labels.Length; i++) {
        Assert(labels[i].Contains(expectedCodes[i]) && labels[i].Contains(expectedTerms[i]) && !labels[i].Contains("Teste"),
          expectedCodes[i] + " label mismatch: actual=[" + labels[i] + "] expectedTerm=[" + expectedTerms[i] + "] and no test marking");
      }
      bool invalidIndexRejected = false;
      try { OnlineLicensePlans.CodeAt(-1); } catch (InvalidOperationException) { invalidIndexRejected = true; }
      Assert(invalidIndexRejected, "invalid plan selection rejected");
      const string adminToken = "mock-admin-token-not-a-production-secret";
      for (int i = 0; i < expectedCodes.Length; i++) {
        string code = OnlineLicensePlans.CodeAt(i);
        Assert(code == expectedCodes[i], "selected label maps to backend plan " + expectedCodes[i]);
        using (MockAdminServer server = new MockAdminServer(code)) {
          string config = "{\"supabaseUrl\":\"http://127.0.0.1:" + server.Port + "\",\"anonKey\":\"test-public-key\"}";
          File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "license-api.json"), config, new UTF8Encoding(false));
          LicenseIssueResponse online = LicenseApiClient.Generate(AppDomain.CurrentDomain.BaseDirectory, code, adminToken);
          string expectedKey = "WAS-" + code + "-ABCDE-FGHJK-MNPQR-STUVW";
          Assert(online.Key == expectedKey, code + " returns exactly one server-issued key");
          Assert(OnlineLicensePlans.IsValidIssuedKey(online.Key, code), code + " key format matches Desktop parser");
          Assert(!OnlineLicensePlans.IsValidIssuedKey(online.Key, code == "T7" ? "M1" : "T7"), code + " key cannot be used as a different plan");
          if (code == "T7") {
            Assert(!OnlineLicensePlans.IsValidIssuedKey("WAS-T7-ABCDE-FGHJK-MNPQR-STUV", "T7"), "T7 short payload is rejected");
            Assert(!OnlineLicensePlans.IsValidIssuedKey("WAS-T7-ABCDE-FGHJK-MNPQR-STUVO", "T7"), "T7 ambiguous O character is rejected");
            Assert(OnlineLicensePlans.IsValidIssuedKey("WAS-T7-ABCD-EFGH-JKMN-PQRS-TUVW", "T7"), "T7 separators are cosmetic like the Desktop parser");
          }
          Assert(online.PlanCode == code && online.Status == "issued" && online.ExpirationPolicy == "first_activation", code + " issue response");
          Assert(server.AdminHeader == adminToken, code + " admin token header");
          Assert(server.RequestCount == 1, code + " performs one issue request per generation");
          Assert(server.RequestBody != null && server.RequestBody.Contains("\"action\":\"issue\"") &&
            server.RequestBody.Contains("\"plan_code\":\"" + code + "\""), code + " issue request includes selected plan");
          Assert(String.IsNullOrEmpty(server.Error), code + " mock server error: " + server.Error);
        }
      }
      Console.WriteLine("ONLINE_KEYGEN_TEST_OK legacyBatch=2000 legacyIssue=verified singleIssue=verified plans=5 adminHeader=verified");
      return 0;
    } catch (Exception ex) {
      Console.Error.WriteLine("ONLINE_KEYGEN_TEST_FAILED " + ex.Message);
      return 1;
    }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8

try {
    $compile = & $csc /nologo /target:exe /utf8output /codepage:65001 /platform:x86 "/out:$exe" /reference:System.dll /reference:System.Core.dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:System.Security.dll /reference:System.Web.Extensions.dll "/reference:$KeygenPath" $source 2>&1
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
