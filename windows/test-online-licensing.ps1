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
$expectedSupabaseUrl = 'https://knwyyngxbjeuxauzibcg.supabase.co'
if (!(Test-Path -LiteralPath $config -PathType Leaf)) { throw 'license-api.json ausente no build Desktop.' }
try {
  $buildApiConfig = Get-Content -LiteralPath $config -Raw -Encoding UTF8 | ConvertFrom-Json -ErrorAction Stop
} catch {
  throw 'license-api.json do build Desktop não é JSON válido.'
}
$buildUrl = ([string]$buildApiConfig.supabaseUrl).Trim().TrimEnd('/')
$buildAnon = ([string]$buildApiConfig.anonKey).Trim()
$workflowUrl = ([string]$env:WAS_LICENSE_SUPABASE_URL).Trim().TrimEnd('/')
$workflowAnon = ([string]$env:WAS_LICENSE_SUPABASE_ANON_KEY).Trim()
if ($buildUrl -ine $expectedSupabaseUrl -or $workflowUrl -ine $expectedSupabaseUrl -or [string]::IsNullOrWhiteSpace($buildAnon) -or [string]::IsNullOrWhiteSpace($workflowAnon) -or $buildAnon -cne $workflowAnon) {
  throw 'license-api.json precisa conter URL e anon key pública do projeto Supabase esperado, iguais à configuração do job.'
}
Write-Host '::notice title=OnlineLicenseConfigTest::license-api.json aponta para project_ref=knwyyngxbjeuxauzibcg; chave pública validada sem registrar seu valor.'
$stateDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
$state = Join-Path $stateDir 'license.dat'
$priorRecoveryFiles = @()
if (Test-Path -LiteralPath $stateDir) {
  $priorRecoveryFiles = @(Get-ChildItem -LiteralPath $stateDir -Filter 'license.dat.unreadable-*.bak' -File -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
}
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
Remove-Item -LiteralPath $config -Force -ErrorAction SilentlyContinue

@'
using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using System.Web.Script.Serialization;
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
          string planCode = "M1";
          try {
            var requestValues = new JavaScriptSerializer().Deserialize<Dictionary<string, object>>(new string(body, 0, read));
            object requestedPlan;
            if (requestValues != null && requestValues.TryGetValue("plan_code", out requestedPlan)) {
              string candidate = Convert.ToString(requestedPlan);
              if (candidate == "T7" || candidate == "M1") planCode = candidate;
            }
          } catch { }
          string expiresAt = planCode == "T7" ? "2026-12-25T00:00:00Z" : "2027-01-18T00:00:00Z";
          string serverNow = expired ? (planCode == "T7" ? "2026-12-25T00:00:01Z" : "2027-01-18T00:00:01Z") : "2026-12-18T00:00:00Z";
          string status = expired ? "expired" : "active";
          string json = "{\"valid\":" + (expired ? "false" : "true") + ",\"status\":\"" + status
            + "\",\"plan_code\":\"" + planCode + "\",\"issued_at\":\"2026-12-18T00:00:00Z\",\"activated_at\":\"2026-12-18T00:00:00Z\",\"expires_at\":\""
            + expiresAt + "\",\"server_now\":\"" + serverNow + "\"}";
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
  private static string ReadLegacyCode(string keygenPath, int index) {
    Assembly keygen = Assembly.LoadFrom(keygenPath);
    using (Stream stream = keygen.GetManifestResourceStream("WasKeygen.Keys")) {
      if (stream == null) throw new Exception("lote WAS1 legado ausente");
      using (StreamReader reader = new StreamReader(stream)) {
        for (int current = 0; current <= index; current++) {
          string key = reader.ReadLine();
          if (key == null) throw new Exception("lote WAS1 legado incompleto");
          if (current == index) return key.Trim();
        }
      }
    }
    throw new Exception("índice WAS1 inválido");
  }

  private static void VerifyLegacyV1Migration(string keygenPath) {
    string key = ReadLegacyCode(keygenPath, 0);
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

  private static void VerifyOfflineActivation(string keygenPath, int keyIndex, bool corruptPreviousState) {
    if (File.Exists(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "license-api.json"))) {
      throw new Exception("teste WAS1 não isolou license-api.json; a fase offline não pode alcançar Supabase");
    }
    string directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
    string statePath = Path.Combine(directory, "license.dat");
    Directory.CreateDirectory(directory);
    string[] recoveryFilesBefore = Directory.GetFiles(directory, "license.dat.unreadable-*.bak");
    byte[] corruptBytes = new byte[] { 0x57, 0x41, 0x53, 0x00 };
    if (corruptPreviousState) File.WriteAllBytes(statePath, corruptBytes);
    else if (File.Exists(statePath)) File.Delete(statePath);

    string key = ReadLegacyCode(keygenPath, keyIndex);
    bool injected = false;
    EventHandler inject = delegate {
      if (injected) return;
      foreach (Form form in Application.OpenForms) {
        if (form.Text != "Ativar WAS A SENDER") continue;
        TextBox box = null;
        Button activate = null;
        foreach (Control control in form.Controls) {
          if (control is TextBox) box = (TextBox)control;
          if (control is Button && control.Text == "Ativar") activate = (Button)control;
        }
        if (box != null && activate != null) { injected = true; box.Text = key; activate.PerformClick(); }
        break;
      }
    };
    Application.Idle += inject;
    try {
      if (!LicenseGate.EnsureActivated() || !injected || !LicenseGate.IsActive()) {
        throw new Exception("chave WAS1 local não ativou no fluxo normal de primeira inicialização");
      }
    } finally { Application.Idle -= inject; }
    if (LicenseGate.IsOnlineLicense() || LicenseGate.CurrentPlanCode() != "L30") {
      throw new Exception("chave WAS1 foi classificada incorretamente como online");
    }
    if (corruptPreviousState) {
      string newRecoveryFile = null;
      foreach (string candidate in Directory.GetFiles(directory, "license.dat.unreadable-*.bak")) {
        if (Array.IndexOf(recoveryFilesBefore, candidate) < 0) { newRecoveryFile = candidate; break; }
      }
      if (newRecoveryFile == null) throw new Exception("o estado local ilegível não foi preservado antes da recuperação");
      byte[] preserved = File.ReadAllBytes(newRecoveryFile);
      if (preserved.Length != corruptBytes.Length) throw new Exception("o backup do estado local ilegível foi alterado");
      for (int i = 0; i < corruptBytes.Length; i++) {
        if (preserved[i] != corruptBytes[i]) throw new Exception("o backup do estado local ilegível foi alterado");
      }
    }
    if (!LicenseGate.EnsureActivated()) throw new Exception("a chave WAS1 recuperada não permaneceu válida offline");
  }

  private static void VerifyT7OnlineActivation() {
    string directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
    string statePath = Path.Combine(directory, "license.dat");
    if (File.Exists(statePath)) File.Delete(statePath);

    using (MockHttpServer server = new MockHttpServer()) {
      string config = "{\"supabaseUrl\":\"http://127.0.0.1:" + server.Port + "\",\"anonKey\":\"test-public-key\"}";
      File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "license-api.json"), config, new UTF8Encoding(false));
      string testKey = "WAS-T7-ABCDE-FGHJK-MNPQR-STUVW";
      bool injected = false;
      EventHandler inject = delegate {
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
      Application.Idle += inject;
      try {
        if (!LicenseGate.EnsureActivated() || !injected || !LicenseGate.IsActive()) {
          throw new Exception("chave online WAS-T7 não ativou pelo contrato Desktop");
        }
      } finally { Application.Idle -= inject; }

      DateTime expectedExpiry = DateTime.Parse("2026-12-25T00:00:00Z").ToUniversalTime();
      if (LicenseGate.CurrentPlanCode() != "T7" || LicenseGate.CurrentExpiresUtc() != expectedExpiry) {
        throw new Exception("plano T7 ou prazo exato de 7 dias não foi persistido");
      }
      if (!LicenseGate.EnsureActivated() || server.Requests != 2) {
        throw new Exception("revalidação online da licença T7 não consultou o servidor");
      }
    }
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
      string canonicalT7 = "WAS-T7-ABCDE-FGHJK-MNPQR-STUVW";
      string regroupedT7 = "WAS-T7-ABCD-EFGH-JKMN-PQRS-TUVW";
      string canonicalT7Normalized = canonicalT7.ToUpperInvariant().Replace("-", "");
      string regroupedT7Normalized = regroupedT7.ToUpperInvariant().Replace("-", "");
      if (canonicalT7Normalized != regroupedT7Normalized ||
          (string)parsePlan.Invoke(null, new object[] { regroupedT7Normalized }) != "T7") {
        throw new Exception("separadores visuais não podem invalidar uma chave T7 online");
      }
      MethodInfo trustResponse = typeof(LicenseGate).GetMethod("HasTrustedActiveResponse", BindingFlags.NonPublic | BindingFlags.Static);
      DateTime startUtc = new DateTime(2026, 12, 18, 0, 0, 0, DateTimeKind.Utc);
      var trustedResponse = new LicenseCheckResponse { Valid = true, Status = "active", ActivatedUtc = startUtc, ExpiresUtc = startUtc.AddMonths(1), ServerNowUtc = startUtc };
      if (!(bool)trustResponse.Invoke(null, new object[] { trustedResponse })) throw new Exception("resposta ativa válida rejeitada");
      trustedResponse.ServerNowUtc = trustedResponse.ExpiresUtc;
      if ((bool)trustResponse.Invoke(null, new object[] { trustedResponse })) throw new Exception("resposta ativa na expiração foi aceita");
      VerifyLegacyV1Migration(args[0]);
      string localStatePath = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER", "license.dat");
      File.Delete(localStatePath);
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      VerifyOfflineActivation(args[0], 0, false);
      File.Delete(localStatePath);
      VerifyOfflineActivation(args[0], 1, true);
      File.Delete(localStatePath);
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
      VerifyT7OnlineActivation();
      Console.WriteLine("ONLINE_LICENSE_TEST_OK plans=5 trustedWindow=verified legacyV1Migration=verified offlineActivation=verified unreadableStateRecovery=verified t7OnlineActivation=verified exactExpiry=verified revalidateEveryStart=verified expiredRejected=verified offlineFailClosed=verified");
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
    if (Test-Path -LiteralPath $stateDir) {
      Get-ChildItem -LiteralPath $stateDir -Filter 'license.dat.unreadable-*.bak' -File -ErrorAction SilentlyContinue |
        Where-Object { $priorRecoveryFiles -notcontains $_.FullName } | Remove-Item -Force -ErrorAction SilentlyContinue
    }
    if ($hadConfig -and (Test-Path -LiteralPath $backupConfig)) { Copy-Item -LiteralPath $backupConfig -Destination $config -Force }
    elseif (Test-Path -LiteralPath $config) { Remove-Item -LiteralPath $config -Force }
    Remove-Item -LiteralPath $backupState, $backupConfig -Force -ErrorAction SilentlyContinue
    if ($hadUrlEnv) { $env:WAS_LICENSE_SUPABASE_URL = $oldUrlEnv } else { Remove-Item Env:WAS_LICENSE_SUPABASE_URL -ErrorAction SilentlyContinue }
    if ($hadAnonEnv) { $env:WAS_LICENSE_SUPABASE_ANON_KEY = $oldAnonEnv } else { Remove-Item Env:WAS_LICENSE_SUPABASE_ANON_KEY -ErrorAction SilentlyContinue }
}
