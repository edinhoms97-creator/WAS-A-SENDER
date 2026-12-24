$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Teste licenciamento online::' + $_.Exception.Message); throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$keygen = Join-Path $env:RUNNER_TEMP 'was-release/GERADOR PRIVADO/Keygen.exe'
$gate = Join-Path $app 'WasLicensing.dll'
if (!(Test-Path -LiteralPath $gate)) { throw 'WasLicensing.dll compilado não encontrado.' }
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$source = Join-Path $env:RUNNER_TEMP 'OnlineLicenseGateTest.cs'
$exe = Join-Path $app 'OnlineLicenseGateTest.exe'
$config = Join-Path $app 'license-api.json'
$stateDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
$state = Join-Path $stateDir 'license.dat'
$backupState = Join-Path $env:RUNNER_TEMP 'license.dat.online-test-backup'
$backupConfig = Join-Path $env:RUNNER_TEMP 'license-api.json.online-test-backup'
$hadState = Test-Path -LiteralPath $state
$hadConfig = Test-Path -LiteralPath $config
$hadUrlEnv = Test-Path Env:WAS_LICENSE_SUPABASE_URL
$hadAnonEnv = Test-Path Env:WAS_LICENSE_SUPABASE_ANON_KEY
$oldUrlEnv = $env:WAS_LICENSE_SUPABASE_URL
$oldAnonEnv = $env:WAS_LICENSE_SUPABASE_ANON_KEY
if ($hadState) { Copy-Item -LiteralPath $state -Destination $backupState -Force }
if ($hadConfig) { Copy-Item -LiteralPath $config -Destination $backupConfig -Force }
# Force LicenseApiClient to use the local mock endpoint, never production workflow variables.
$env:WAS_LICENSE_SUPABASE_URL = ''
$env:WAS_LICENSE_SUPABASE_ANON_KEY = ''
Remove-Item -LiteralPath $state -Force -ErrorAction SilentlyContinue

@'
using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using WasLicenseApi;
using WasLicensing;

internal sealed class MockHttpServer : IDisposable {
  private readonly TcpListener listener;
  private readonly Thread thread;
  private volatile bool stopping;
  private volatile bool expired;
  private int requests;
  public int Port { get; private set; }
  public int Requests { get { return Interlocked.CompareExchange(ref requests, 0, 0); } }
  public bool ReturnExpired { get { return expired; } set { expired = value; } }

  public MockHttpServer() {
    listener = new TcpListener(System.Net.IPAddress.Loopback, 0);
    listener.Start();
    Port = ((IPEndPoint)listener.LocalEndpoint).Port;
    thread = new Thread(Loop); thread.IsBackground = true; thread.Start();
  }

  private void Loop() {
    while (!stopping) {
      TcpClient client = null;
      try {
        client = listener.AcceptTcpClient();
        client.ReceiveTimeout = 5000; client.SendTimeout = 5000;
        using (client) using (NetworkStream stream = client.GetStream()) using (StreamReader reader = new StreamReader(stream, Encoding.UTF8, false, 4096, true)) {
          string requestLine = reader.ReadLine();
          if (String.IsNullOrEmpty(requestLine)) continue;
          int contentLength = 0;
          string header;
          while (!String.IsNullOrEmpty(header = reader.ReadLine())) {
            int colon = header.IndexOf(':');
            if (colon > 0 && header.Substring(0, colon).Trim().Equals("Content-Length", StringComparison.OrdinalIgnoreCase)) {
              Int32.TryParse(header.Substring(colon + 1).Trim(), out contentLength);
            }
          }
          char[] body = new char[Math.Max(0, contentLength)];
          int read = 0;
          while (read < body.Length) { int n = reader.Read(body, read, body.Length - read); if (n <= 0) break; read += n; }
          if (requestLine.IndexOf("/functions/v1/license-check", StringComparison.Ordinal) < 0 || read != body.Length) {
            WriteResponse(stream, 404, "{\"valid\":false,\"status\":\"not_found\"}");
            continue;
          }
          Interlocked.Increment(ref requests);
          string json = expired
            ? "{\"valid\":false,\"status\":\"expired\",\"plan_code\":\"M1\",\"issued_at\":\"2026-12-18T00:00:00Z\",\"activated_at\":\"2026-12-18T00:00:00Z\",\"expires_at\":\"2027-01-18T00:00:00Z\",\"server_now\":\"2027-01-18T00:00:01Z\"}"
            : "{\"valid\":true,\"status\":\"active\",\"plan_code\":\"M1\",\"issued_at\":\"2026-12-18T00:00:00Z\",\"activated_at\":\"2026-12-18T00:00:00Z\",\"expires_at\":\"2027-01-18T00:00:00Z\",\"server_now\":\"2026-12-18T00:00:00Z\"}";
          WriteResponse(stream, 200, json);
        }
      } catch (SocketException) { if (!stopping) Thread.Sleep(20); }
        catch (IOException) { }
        catch (ObjectDisposedException) { }
        catch { }
      finally { if (client != null) try { client.Close(); } catch { } }
    }
  }

  private static void WriteResponse(NetworkStream stream, int code, string body) {
    byte[] payload = Encoding.UTF8.GetBytes(body);
    string headers = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Not Found") + "\r\n" +
      "Content-Type: application/json; charset=utf-8\r\n" +
      "Content-Length: " + payload.Length + "\r\n" +
      "Connection: close\r\n\r\n";
    byte[] head = Encoding.ASCII.GetBytes(headers);
    stream.Write(head, 0, head.Length); stream.Write(payload, 0, payload.Length); stream.Flush();
  }

  public void Stop() {
    stopping = true;
    try { listener.Stop(); } catch { }
    try { if (thread != null) thread.Join(2000); } catch { }
  }
  public void Dispose() { Stop(); }
}

public static class OnlineLicenseGateTest {
  private static void Assert(bool value, string message) { if (!value) throw new Exception(message); }
  private static void VerifyLegacyV1Migration(string keygenPath) {
    Assembly keygen = Assembly.LoadFrom(keygenPath);
    string key;
    using (Stream stream = keygen.GetManifestResourceStream("WasKeygen.Keys")) {
      if (stream == null) throw new Exception("lote WAS1 legado ausente");
      using (StreamReader reader = new StreamReader(stream)) key = reader.ReadLine();
    }
    string normalized = key.ToUpperInvariant().Replace("-", "");
    string hash;
    using (SHA256 sha = SHA256.Create()) hash = BitConverter.ToString(sha.ComputeHash(Encoding.ASCII.GetBytes(normalized))).Replace("-", "").ToLowerInvariant();
    string directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
    string path = Path.Combine(directory, "license.dat");
    DateTime start = DateTime.UtcNow.AddDays(-1);
    DateTime last = DateTime.UtcNow;
    byte[] legacy;
    using (MemoryStream memory = new MemoryStream()) using (BinaryWriter writer = new BinaryWriter(memory, Encoding.UTF8)) {
      writer.Write(1); writer.Write(hash); writer.Write(start.Ticks); writer.Write(last.Ticks); writer.Write(1); writer.Write(hash);
      writer.Flush(); legacy = memory.ToArray();
    }
    byte[] entropy = Encoding.UTF8.GetBytes("WAS-A-SENDER-license-v1");
    byte[] protectedLegacy = ProtectedData.Protect(legacy, entropy, DataProtectionScope.CurrentUser);
    Directory.CreateDirectory(directory); File.WriteAllBytes(path, protectedLegacy);
    if (!LicenseGate.IsActive()) throw new Exception("estado WAS1 v1 existente não foi aceito offline");
    byte[] migrated = ProtectedData.Unprotect(File.ReadAllBytes(path), entropy, DataProtectionScope.CurrentUser);
    if (BitConverter.ToInt32(migrated, 0) != 2) throw new Exception("estado WAS1 v1 não foi migrado ao formato atual");
  }

  [STAThread] public static int Main(string[] args) {
    try {
      if (args.Length != 1) throw new Exception("caminho do Keygen pareado ausente");
      string[] codes = new string[] { "T7", "M1", "M3", "M6", "M12" };
      MethodInfo parsePlan = typeof(LicenseGate).GetMethod("PlanFromKey", BindingFlags.NonPublic | BindingFlags.Static);
      foreach (string code in codes) {
        string key = "WAS-" + code + "-ABCDE-FGHJK-MNPQR-STUVW";
        string normalized = key.ToUpperInvariant().Replace("-", "");
        if ((string)parsePlan.Invoke(null, new object[] { normalized }) != code) throw new Exception("prefixo .NET não reconhecido para " + code);
      }
      MethodInfo trustResponse = typeof(LicenseGate).GetMethod("HasTrustedActiveResponse", BindingFlags.NonPublic | BindingFlags.Static);
      DateTime startUtc = new DateTime(2026, 12, 18, 0, 0, 0, DateTimeKind.Utc);
      var trustedResponse = new LicenseCheckResponse { Valid = true, Status = "active", ActivatedUtc = startUtc, ExpiresUtc = startUtc.AddMonths(1), ServerNowUtc = startUtc };
      if (!(bool)trustResponse.Invoke(null, new object[] { trustedResponse })) throw new Exception("resposta ativa válida rejeitada");
      trustedResponse.ServerNowUtc = trustedResponse.ExpiresUtc;
      if ((bool)trustResponse.Invoke(null, new object[] { trustedResponse })) throw new Exception("resposta ativa na expiração foi aceita");
      VerifyLegacyV1Migration(args[0]);
      File.Delete(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER", "license.dat"));
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      using (MockHttpServer server = new MockHttpServer()) {
        string config = "{\"supabaseUrl\":\"http://127.0.0.1:" + server.Port + "\",\"anonKey\":\"test-public-key\"}";
        File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "license-api.json"), config, new UTF8Encoding(false));
        string testKey = "WAS-M1-ABCDE-FGHJK-MNPQR-STUVW";
        bool injected = false;
        Application.Idle += delegate {
          if (injected) return;
          foreach (Form form in Application.OpenForms) {
            if (form.Text != "Ativar WAS A SENDER") continue;
            TextBox box = null; Button activate = null;
            foreach (Control control in form.Controls) {
              if (control is TextBox) box = (TextBox)control;
              if (control is Button && control.Text == "Ativar") activate = (Button)control;
            }
            if (box != null && activate != null) { injected = true; box.Text = testKey; activate.PerformClick(); }
            break;
          }
        };

        if (!LicenseGate.EnsureActivated() || !injected || !LicenseGate.IsActive()) return 2;
        if (server.Requests != 1) throw new Exception("Ativação não fez exatamente uma validação online.");
        if (LicenseGate.CurrentPlanCode() != "M1" || LicenseGate.CurrentExpiresUtc() != DateTime.Parse("2027-01-18T00:00:00Z").ToUniversalTime()) {
          throw new Exception("Plano ou data exata de expiração não foram persistidos.");
        }

        // Simula uma nova inicialização: o cache local nunca substitui a chamada online.
        if (!LicenseGate.EnsureActivated() || server.Requests != 2) throw new Exception("A inicialização seguinte não revalidou a licença online.");
        server.ReturnExpired = true;
        if (LicenseGate.RefreshOnlineStatus()) throw new Exception("Uma resposta expirada foi aceita.");
        if (LicenseGate.IsActive()) throw new Exception("O estado local permitiu uma licença expirada.");
        if (server.Requests != 3) throw new Exception("A atualização de status não consultou o servidor.");

        server.ReturnExpired = false;
        if (!LicenseGate.EnsureActivated() || server.Requests != 4) throw new Exception("A licença ativa não foi recuperada pelo servidor.");
        server.Stop();
        Type gateType = typeof(LicenseGate);
        object state = gateType.GetMethod("Load", System.Reflection.BindingFlags.NonPublic | System.Reflection.BindingFlags.Static).Invoke(null, null);
        object[] validationArgs = new object[] { state, null, null };
        bool offlineAccepted = (bool)gateType.GetMethod("ValidateOnlineState", System.Reflection.BindingFlags.NonPublic | System.Reflection.BindingFlags.Static).Invoke(null, validationArgs);
        if (offlineAccepted || LicenseGate.IsActive()) throw new Exception("A licença online foi aceita sem conexão ao servidor.");
        string offlineMessage = validationArgs[2] as string;
        if (String.IsNullOrEmpty(offlineMessage) || !offlineMessage.StartsWith("N\u00e3o foi poss\u00edvel", StringComparison.Ordinal)) {
          throw new Exception("Offline failure was not identified as a service outage: " + offlineMessage);
        }
      }
      Console.WriteLine("ONLINE_LICENSE_TEST_OK plans=5 trustedWindow=verified legacyV1Migration=verified exactExpiry=verified revalidateEveryStart=verified expiredRejected=verified offlineFailClosed=verified");
      return 0;
    } catch (Exception ex) {
      Console.Error.WriteLine("ONLINE_LICENSE_TEST_FAILED " + ex.ToString());
      return 1;
    }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8

try {
    $compile = & $csc /nologo /target:exe /utf8output /platform:x86 "/out:$exe" /reference:System.dll /reference:System.Core.dll /reference:System.Drawing.dll /reference:System.Security.dll /reference:System.Windows.Forms.dll /reference:System.Web.Extensions.dll "/reference:$gate" $source 2>&1
    if ($LASTEXITCODE -ne 0) {
        $compile | ForEach-Object { Write-Host ("::error title=Compilação teste online::$_") }
        throw 'Não foi possível compilar o teste local da API online.'
    }
    Push-Location -LiteralPath $app
    try { $testOutput = & $exe $keygen 2>&1; $rc = $LASTEXITCODE } finally { Pop-Location }
    if ($rc -ne 0) {
        @($testOutput) | ForEach-Object { Write-Host ("::error title=Detalhe do teste online::" + $_.ToString()) }
        throw "Teste online falhou (exit=$rc)."
    }
} finally {
    Remove-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $source -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $state -Force -ErrorAction SilentlyContinue
    if ($hadState -and (Test-Path -LiteralPath $backupState)) { Copy-Item -LiteralPath $backupState -Destination $state -Force }
    if ($hadConfig -and (Test-Path -LiteralPath $backupConfig)) { Copy-Item -LiteralPath $backupConfig -Destination $config -Force }
    elseif (Test-Path -LiteralPath $config) { Remove-Item -LiteralPath $config -Force }
    Remove-Item -LiteralPath $backupState, $backupConfig -Force -ErrorAction SilentlyContinue
    if ($hadUrlEnv) { $env:WAS_LICENSE_SUPABASE_URL = $oldUrlEnv } else { Remove-Item Env:WAS_LICENSE_SUPABASE_URL -ErrorAction SilentlyContinue }
    if ($hadAnonEnv) { $env:WAS_LICENSE_SUPABASE_ANON_KEY = $oldAnonEnv } else { Remove-Item Env:WAS_LICENSE_SUPABASE_ANON_KEY -ErrorAction SilentlyContinue }
}
