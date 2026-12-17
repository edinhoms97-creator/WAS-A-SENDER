$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Inspect::' + $_.Exception.Message); throw }

$outDir = Join-Path $env:GITHUB_WORKSPACE 'windows/_inspect'
Remove-Item -LiteralPath $outDir -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-MENSAGENS.zip'
if (!(Test-Path -LiteralPath $zip)) { throw 'Artifact WAS-A-SENDER-MENSAGENS.zip not found.' }

# 1. Hash check including Dropbox 4MB-block content_hash
$size = (Get-Item -LiteralPath $zip).Length
$sha256 = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLowerInvariant()
$sha = [System.Security.Cryptography.SHA256]::Create()
$blockHashes = New-Object System.IO.MemoryStream
$buf = New-Object byte[] (4 * 1024 * 1024)
$fs = [System.IO.File]::OpenRead($zip)
try {
  while (($read = $fs.Read($buf, 0, $buf.Length)) -gt 0) {
    $h = $sha.ComputeHash($buf, 0, $read)
    $blockHashes.Write($h, 0, $h.Length)
  }
} finally { $fs.Dispose() }
$dropboxHash = [BitConverter]::ToString($sha.ComputeHash($blockHashes.ToArray())).Replace('-','').ToLowerInvariant()
$sha.Dispose(); $blockHashes.Dispose()
$expectedDropbox = '0ab6a63dc4dc29c2a854875e68e5af66014d7c70a703d313db30fff563850f6d'
# Also verify the outer Actions artifact wrapper zip (what GitHub UI downloads) against Dropbox content_hash
$outerDropboxHash = ''
$outerSize = 0
if ($env:GH_TOKEN) {
  $outerZip = Join-Path $env:RUNNER_TEMP 'outer-artifact.zip'
  & curl.exe -sSL -H "Authorization: Bearer $($env:GH_TOKEN)" -H "Accept: application/vnd.github+json" "https://api.github.com/repos/edinhoms97-creator/WAS-A-SENDER/actions/artifacts/16942912910/zip" -o $outerZip
  if (Test-Path -LiteralPath $outerZip) {
    $outerSize = (Get-Item -LiteralPath $outerZip).Length
    $sha2 = [System.Security.Cryptography.SHA256]::Create()
    $bh2 = New-Object System.IO.MemoryStream
    $fs2 = [System.IO.File]::OpenRead($outerZip)
    try {
      while (($r2 = $fs2.Read($buf, 0, $buf.Length)) -gt 0) {
        $h2 = $sha2.ComputeHash($buf, 0, $r2); $bh2.Write($h2, 0, $h2.Length)
      }
    } finally { $fs2.Dispose() }
    $outerDropboxHash = [BitConverter]::ToString($sha2.ComputeHash($bh2.ToArray())).Replace('-','').ToLowerInvariant()
    $sha2.Dispose(); $bh2.Dispose()
  }
}
@"
inner_size=$size
inner_sha256=$sha256
inner_dropbox_content_hash=$dropboxHash
outer_size=$outerSize
outer_dropbox_content_hash=$outerDropboxHash
expected_dropbox_hash=$expectedDropbox
inner_matches_dropbox=$($dropboxHash -eq $expectedDropbox)
outer_matches_dropbox=$($outerDropboxHash -eq $expectedDropbox)
"@ | Set-Content -LiteralPath (Join-Path $outDir 'hash-check.txt') -Encoding utf8
Write-Host "::notice title=Hash::outer_size=$outerSize outer_matches_dropbox=$($outerDropboxHash -eq $expectedDropbox) inner_size=$size inner_matches_dropbox=$($dropboxHash -eq $expectedDropbox)"

# 2. Extract and list files
$root = Join-Path $env:RUNNER_TEMP 'was-base'
Expand-Archive -LiteralPath $zip -DestinationPath $root -Force
Get-ChildItem -LiteralPath $root -Recurse -File | Sort-Object FullName | ForEach-Object {
  $rel = $_.FullName.Substring($root.Length + 1).Replace('\','/')
  "$rel`t$($_.Length)"
} | Set-Content -LiteralPath (Join-Path $outDir 'files.txt') -Encoding utf8

$app = Join-Path $root 'WAS A SENDER'
$pt = Join-Path $app 'languages/Portuguese.json'
$en = Join-Path $app 'languages/English.json'
if (Test-Path -LiteralPath $pt) { Copy-Item -LiteralPath $pt -Destination (Join-Path $outDir 'Portuguese.json') }
if (Test-Path -LiteralPath $en) { Copy-Item -LiteralPath $en -Destination (Join-Path $outDir 'English.json') }

# Check for any config files / json / sqlite / html / css / js
$other = Get-ChildItem -LiteralPath $app -Recurse -File | Where-Object { $_.Extension -in @('.html','.htm','.json','.config','.xml') -and $_.FullName -notmatch '\\languages\\' }
$other | ForEach-Object {
  $rel = $_.FullName.Substring($app.Length + 1).Replace('\','/')
  "$rel`t$($_.Length)"
} | Set-Content -LiteralPath (Join-Path $outDir 'nonlang-assets.txt') -Encoding utf8

# 3. Download Mono.Cecil and run deep metadata/IL audit
$cecilZip = Join-Path $env:RUNNER_TEMP 'cecil.zip'
Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $cecilZip
$cecilDir = Join-Path $env:RUNNER_TEMP 'cecil'
Expand-Archive -LiteralPath $cecilZip -DestinationPath $cecilDir -Force
$cecilDll = Join-Path $cecilDir 'lib/netstandard2.0/Mono.Cecil.dll'

$cs = @'
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using Mono.Cecil;
using Mono.Cecil.Cil;

public static class Auditor {
    public static int Main(string[] args) {
        string appDir = args[0];
        string outDir = args[1];
        string matPath = Path.Combine(appDir, "MaterialSkin.dll");
        string exePath = Path.Combine(appDir, "WAS A SENDER.exe");

        var resolver = new DefaultAssemblyResolver();
        resolver.AddSearchDirectory(appDir);
        var rp = new ReaderParameters { AssemblyResolver = resolver };

        if (File.Exists(matPath)) {
            var sb = new StringBuilder();
            using (var mod = ModuleDefinition.ReadModule(matPath, rp)) {
                sb.AppendLine("Assembly: " + mod.Assembly.FullName);
                sb.AppendLine("HasStrongName: " + mod.Assembly.Name.HasPublicKey);
                foreach (var t in mod.Types.OrderBy(x => x.FullName)) {
                    sb.AppendLine("TYPE " + t.FullName + " : " + (t.BaseType == null ? "" : t.BaseType.FullName));
                }
                sb.AppendLine("\n=== KEY MATERIALSKIN TYPES ===");
                string[] keys = {
                    "MaterialSkin.MaterialSkinManager",
                    "MaterialSkin.ColorScheme",
                    "MaterialSkin.Controls.MaterialForm",
                    "MaterialSkin.Controls.MaterialButton",
                    "MaterialSkin.Controls.MaterialCard",
                    "MaterialSkin.Controls.MaterialTabSelector",
                    "MaterialSkin.Controls.MaterialMultiLineTextBox2",
                    "MaterialSkin.Controls.MaterialTextBox",
                    "MaterialSkin.Controls.MaterialTextBox2",
                    "MaterialSkin.Controls.MaterialCheckbox",
                    "MaterialSkin.Controls.MaterialComboBox",
                    "MaterialSkin.Controls.MaterialSwitch",
                    "MaterialSkin.Controls.MaterialLabel"
                };
                foreach (var k in keys) {
                    var t = mod.Types.FirstOrDefault(x => x.FullName == k);
                    if (t == null) continue;
                    sb.AppendLine("\n--- " + t.FullName + " ---");
                    foreach (var f in t.Fields) {
                        sb.AppendLine("  F " + (f.IsPublic ? "pub " : "prv ") + (f.IsStatic ? "static " : "") + f.FieldType.Name + " " + f.Name + (f.HasConstant ? (" = " + f.Constant) : ""));
                    }
                    foreach (var p in t.Properties) {
                        sb.AppendLine("  P " + p.PropertyType.Name + " " + p.Name + (p.GetMethod != null ? " get" : "") + (p.SetMethod != null ? " set" : ""));
                    }
                    foreach (var m in t.Methods) {
                        if (m.IsGetter || m.IsSetter || m.Name.StartsWith("add_") || m.Name.StartsWith("remove_")) continue;
                        sb.AppendLine("  M " + (m.IsPublic ? "pub " : "prv ") + (m.IsStatic ? "static " : "") + m.ReturnType.Name + " " + m.Name + "(" + string.Join(", ", m.Parameters.Select(x => x.ParameterType.Name)) + ")");
                    }
                }
                // Inspect MaterialSkinManager color getter IL
                var msm = mod.Types.FirstOrDefault(x => x.FullName == "MaterialSkin.MaterialSkinManager");
                if (msm != null) {
                    sb.AppendLine("\n=== MaterialSkinManager.cctor & color getters ===");
                    foreach (var m in msm.Methods.Where(x => x.HasBody && (x.Name == ".cctor" || x.Name.Contains("Color") || x.Name.Contains("Brush") || x.Name.Contains("Pen")))) {
                        sb.AppendLine("METHOD " + m.Name);
                        foreach (var ins in m.Body.Instructions) {
                            if (ins.OpCode.Code == Code.Ldc_I4 || ins.OpCode.Code == Code.Ldc_I4_S || ins.OpCode.Code == Code.Call || ins.OpCode.Code == Code.Newobj || ins.OpCode.Code == Code.Stsfld || ins.OpCode.Code == Code.Stfld) {
                                sb.AppendLine("  " + ins.OpCode + " " + FormatOperand(ins.Operand));
                            }
                        }
                    }
                }
            }
            File.WriteAllText(Path.Combine(outDir, "materialskin.txt"), sb.ToString(), new UTF8Encoding(false));
        }

        using (var mod = ModuleDefinition.ReadModule(exePath, rp)) {
            var sb = new StringBuilder();
            sb.AppendLine("Assembly: " + mod.Assembly.FullName);
            sb.AppendLine("HasStrongName: " + mod.Assembly.Name.HasPublicKey);
            sb.AppendLine("EntryPoint: " + (mod.EntryPoint == null ? "null" : mod.EntryPoint.FullName));
            sb.AppendLine("References: " + string.Join(", ", mod.AssemblyReferences.Select(r => r.Name + " " + r.Version)));

            DumpMethod(sb, mod, "WASender.Program", "Main");
            DumpTypeMethods(sb, mod, "WASender.Utils");
            DumpTypeMethods(sb, mod, "WASender.Strings");
            DumpTypeMethods(sb, mod, "WASender._Config");

            var wf = mod.Types.FirstOrDefault(x => x.FullName == "WASender.WaSenderForm");
            if (wf != null) {
                sb.AppendLine("\n=== WaSenderForm methods ===");
                foreach (var m in wf.Methods.OrderBy(x => x.Name)) {
                    sb.AppendLine("  " + m.Name + "(" + string.Join(", ", m.Parameters.Select(p => p.ParameterType.Name)) + ")");
                }
                string[] watch = {
                    ".ctor", "Form1_Load", "initLanguages", "init", "initBrowser", "InitLanguage",
                    "materialButton31_Click", "materialButton34_Click", "materialButton35_Click",
                    "materialButton13_Click", "materialButton14_Click",
                    "button1_Click", "button2_Click", "button3_Click", "button4_Click",
                    "button5_Click", "button6_Click", "button7_Click", "button8_Click",
                    "comboBox1_SelectedIndexChanged", "chkDarkMode_CheckedChanged",
                    "browser11_DocumentCompleted", "webBrowser11_DocumentCompleted",
                    "webBrowser11_Navigating", "Document_Click", "HtmlElementEventHandler",
                    "setLanguages", "ChangeLanguage", "LoadLanguages", "renderPolls",
                    "SetTheme", "tabMain_SelectedIndexChanged", "loadGeneralSettings",
                    "WaSenderForm_Load", "WaSenderForm_Shown"
                };
                foreach (var m in wf.Methods) {
                    if (watch.Contains(m.Name) || m.Name.ToLowerInvariant().Contains("browser") || m.Name.ToLowerInvariant().Contains("lang") || m.Name.ToLowerInvariant().Contains("dark") || m.Name.ToLowerInvariant().Contains("poll") || m.Name.ToLowerInvariant().Contains("theme") || m.Name.ToLowerInvariant().Contains("31") || m.Name.ToLowerInvariant().Contains("34") || m.Name.ToLowerInvariant().Contains("35") || m.Name.ToLowerInvariant().Contains("dash") || m.Name.ToLowerInvariant().Contains("tool")) {
                        if (m.Name != "InitializeComponent") DumpIL(sb, m);
                    }
                }
            }
            File.WriteAllText(Path.Combine(outDir, "wasender-il.txt"), sb.ToString(), new UTF8Encoding(false));

            // 4. Forms & UI text audit
            var fsb = new StringBuilder();
            foreach (var t in mod.Types.OrderBy(x => x.FullName)) {
                string b = t.BaseType == null ? "" : t.BaseType.FullName;
                if (b.Contains("Form") || b.Contains("PopOp") || b.Contains("BaseClass")) {
                    fsb.AppendLine("FORM " + t.FullName + " : " + b);
                    var ic = t.Methods.FirstOrDefault(m => m.Name == "InitializeComponent");
                    if (ic != null && ic.HasBody) {
                        var fields = t.Fields.Select(f => f.FieldType.Name + " " + f.Name).ToList();
                        var ctrlTypes = t.Fields.Select(f => f.FieldType.Name).Distinct().OrderBy(x => x).ToList();
                        fsb.AppendLine("  ctrlTypes: " + string.Join(", ", ctrlTypes));
                        string lastStr = null;
                        foreach (var ins in ic.Body.Instructions) {
                            if (ins.OpCode.Code == Code.Ldstr) { lastStr = (string)ins.Operand; }
                            else if ((ins.OpCode.Code == Code.Callvirt || ins.OpCode.Code == Code.Call) && ins.Operand is MethodReference) {
                                var mr = (MethodReference)ins.Operand;
                                if ((mr.Name == "set_Text" || mr.Name == "set_Hint" || mr.Name == "set_HeaderText") && lastStr != null && lastStr.Trim().Length > 0) {
                                    fsb.AppendLine("  " + mr.Name + ": " + lastStr.Replace("\r","").Replace("\n","\\n"));
                                }
                            }
                        }
                    }
                    // Also check ldstr in init/initLanguages/Load methods
                    foreach (var m in t.Methods.Where(m => m.HasBody && (m.Name.ToLowerInvariant().Contains("lang") || m.Name.ToLowerInvariant().Contains("init") || m.Name.EndsWith("_Load")) && m.Name != "InitializeComponent")) {
                        var strs = new List<string>();
                        foreach (var ins in m.Body.Instructions) {
                            if (ins.OpCode.Code == Code.Ldstr) strs.Add((string)ins.Operand);
                        }
                        if (strs.Count > 0) fsb.AppendLine("  " + m.Name + " strings: " + string.Join(" | ", strs.Take(40).Select(s => s.Replace("\r","").Replace("\n","\\n"))));
                    }
                }
            }
            // Check .resources names
            fsb.AppendLine("\n=== RESOURCES ===");
            foreach (var r in mod.Resources) fsb.AppendLine("  " + r.Name + " (" + r.ResourceType + ")");
            File.WriteAllText(Path.Combine(outDir, "forms-audit.txt"), fsb.ToString(), new UTF8Encoding(false));

            // 5. Extra targeted IL checks
            var esb = new StringBuilder();
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "Body_MouseDown11");
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "LoadDocument");
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "defaultColorSchime");
            DumpMethodAll(esb, mod, "WASender.AllSchedules", ".ctor");
            DumpMethodAll(esb, mod, "WASender.About", ".ctor");
            DumpMethodAll(esb, mod, "WASender.Strings", ".cctor", 45);
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "setLanguages", 120);
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "CommonGeneratePolls", 100);
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "gridTargets_MouseClick", 60);
            DumpMethodAll(esb, mod, "WASender.WaSenderForm", "gridTargetsGroup_MouseClick", 60);
            var d46 = mod.Types.SelectMany(x => x.NestedTypes).FirstOrDefault(x => x.Name == "<browser11_DocumentCompleted>d__46");
            if (d46 != null) {
                var mn = d46.Methods.FirstOrDefault(x => x.Name == "MoveNext");
                if (mn != null) DumpIL(esb, mn);
            }
            string brandingPath = Path.Combine(appDir, "DiasBranding.dll");
            if (File.Exists(brandingPath)) {
                esb.AppendLine("\n=== DiasBranding.dll ===");
                using (var bmod = ModuleDefinition.ReadModule(brandingPath, rp)) {
                    foreach (var bt in bmod.Types) {
                        esb.AppendLine("TYPE " + bt.FullName);
                        foreach (var bm in bt.Methods) if (bm.HasBody) DumpIL(esb, bm);
                    }
                }
            }
            if (File.Exists(matPath)) {
                using (var mmod = ModuleDefinition.ReadModule(matPath, rp)) {
                    var fs = mmod.GetType("MaterialSkin.Controls.MaterialForm").NestedTypes.FirstOrDefault(x => x.Name == "FormStyles");
                    if (fs != null) { esb.AppendLine("\n=== FormStyles ==="); foreach (var f in fs.Fields) if (f.HasConstant) esb.AppendLine("  " + f.Name + "=" + f.Constant); }
                    var bt = mmod.GetType("MaterialSkin.Controls.MaterialButton").NestedTypes.FirstOrDefault(x => x.Name == "MaterialButtonType");
                    if (bt != null) { esb.AppendLine("\n=== MaterialButtonType ==="); foreach (var f in bt.Fields) if (f.HasConstant) esb.AppendLine("  " + f.Name + "=" + f.Constant); }
                    var mth = mmod.GetType("MaterialSkin.MaterialSkinManager").NestedTypes.FirstOrDefault(x => x.Name == "Themes");
                    if (mth != null) { esb.AppendLine("\n=== Themes ==="); foreach (var f in mth.Fields) if (f.HasConstant) esb.AppendLine("  " + f.Name + "=" + f.Constant); }
                }
            }
            File.WriteAllText(Path.Combine(outDir, "extra.txt"), esb.ToString(), new UTF8Encoding(false));
        }
        return 0;
    }

    static string FormatOperand(object op) {
        if (op == null) return "";
        if (op is int) { int v = (int)op; return v + " (0x" + v.ToString("X8") + ")"; }
        if (op is string) return "\"" + ((string)op).Replace("\r","").Replace("\n","\\n") + "\"";
        if (op is MethodReference) { var m = (MethodReference)op; return m.DeclaringType.Name + "::" + m.Name; }
        if (op is FieldReference) { var f = (FieldReference)op; return f.DeclaringType.Name + "::" + f.Name; }
        return op.ToString();
    }

    static void DumpMethodAll(StringBuilder sb, ModuleDefinition mod, string typeName, string methodName, int max = 350) {
        var t = mod.Types.FirstOrDefault(x => x.FullName == typeName);
        if (t == null) return;
        foreach (var m in t.Methods.Where(x => x.Name == methodName)) {
            if (!m.HasBody) continue;
            sb.AppendLine("\nALL " + m.DeclaringType.Name + "::" + m.Name + "(" + string.Join(", ", m.Parameters.Select(p => p.ParameterType.Name)) + ")");
            int c = 0;
            foreach (var ins in m.Body.Instructions) {
                sb.AppendLine("  " + ins.Offset.ToString("x4") + " " + ins.OpCode + " " + FormatOperand(ins.Operand));
                if (++c > max) { sb.AppendLine("  ..."); break; }
            }
        }
    }

    static void DumpMethod(StringBuilder sb, ModuleDefinition mod, string typeName, string methodName) {
        var t = mod.Types.FirstOrDefault(x => x.FullName == typeName);
        if (t == null) return;
        foreach (var m in t.Methods.Where(x => x.Name == methodName)) DumpIL(sb, m);
    }

    static void DumpTypeMethods(StringBuilder sb, ModuleDefinition mod, string typeName) {
        var t = mod.Types.FirstOrDefault(x => x.FullName == typeName);
        if (t == null) { sb.AppendLine("MISSING TYPE " + typeName); return; }
        sb.AppendLine("\n=== TYPE " + typeName + " ===");
        foreach (var f in t.Fields) sb.AppendLine("  F " + f.FieldType.Name + " " + f.Name);
        foreach (var m in t.Methods) {
            if (m.HasBody) DumpIL(sb, m);
        }
    }

    static void DumpIL(StringBuilder sb, MethodDefinition m) {
        if (!m.HasBody) return;
        sb.AppendLine("\nMETHOD " + m.DeclaringType.Name + "::" + m.Name + "(" + string.Join(", ", m.Parameters.Select(p => p.ParameterType.Name)) + ")");
        int count = 0;
        foreach (var ins in m.Body.Instructions) {
            var c = ins.OpCode.Code;
            if (c == Code.Call || c == Code.Callvirt || c == Code.Newobj || c == Code.Ldstr || c == Code.Ldc_I4 || c == Code.Ldc_I4_S || c == Code.Stfld || c == Code.Ldfld || c == Code.Stsfld || c == Code.Ldsfld || c == Code.Ldftn) {
                sb.AppendLine("  " + ins.Offset.ToString("x4") + " " + ins.OpCode + " " + FormatOperand(ins.Operand));
                if (++count > 250) { sb.AppendLine("  ... (truncated)"); break; }
            }
        }
    }
}
'@
$src = Join-Path $env:RUNNER_TEMP 'Auditor.cs'
$exe = Join-Path $env:RUNNER_TEMP 'Auditor.exe'
Set-Content -LiteralPath $src -Value $cs -Encoding utf8
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$nsDll = Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319/netstandard.dll'
if (!(Test-Path -LiteralPath $nsDll)) {
  $nsDll = (Get-ChildItem -Path 'C:\Program Files (x86)\Reference Assemblies\Microsoft\Framework\.NETFramework' -Filter 'netstandard.dll' -Recurse -ErrorAction SilentlyContinue | Select-Object -Last 1).FullName
}
$refs = @("/reference:$cecilDll", '/reference:System.Core.dll')
if ($nsDll) { $refs += "/reference:$nsDll" }
$res = & $csc /nologo /target:exe /out:$exe @refs $src 2>&1
if ($LASTEXITCODE -ne 0) { $res | ForEach-Object { Write-Host "::error::$_" }; throw 'Auditor compile failed' }
Copy-Item -LiteralPath $cecilDll -Destination (Join-Path $env:RUNNER_TEMP 'Mono.Cecil.dll') -Force
& $exe $app $outDir
if ($LASTEXITCODE -ne 0) { throw "Auditor exit $LASTEXITCODE" }
Write-Host '::notice title=Inspect::Audit complete.'
