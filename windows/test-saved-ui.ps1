$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Interface de modelos::' + $_.Exception.Message); throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$exe = Join-Path $app 'WAS A SENDER.exe'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -TypeDefinition @'
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class WasUiCheck {
  public delegate bool Callback(IntPtr window, IntPtr state);
  [DllImport("user32.dll")] public static extern bool EnumChildWindows(IntPtr parent, Callback callback, IntPtr state);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr window, StringBuilder value, int count);
  public static int Count(IntPtr parent, string text) {
    int count = 0;
    EnumChildWindows(parent, delegate(IntPtr window, IntPtr state) {
      var name = new StringBuilder(256); GetWindowText(window, name, name.Capacity);
      if (String.Equals(name.ToString(), text, StringComparison.OrdinalIgnoreCase)) count++;
      return true;
    }, IntPtr.Zero);
    return count;
  }
}
'@
$process = Start-Process -FilePath $exe -WorkingDirectory $app -PassThru
try {
  Start-Sleep -Seconds 35
  $process.Refresh()
  if ($process.HasExited) { throw 'O aplicativo encerrou antes do teste da interface.' }
  $root = [System.Windows.Automation.AutomationElement]::RootElement
  $condition = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ProcessIdProperty, $process.Id)
  $elements = $root.FindAll([System.Windows.Automation.TreeScope]::Children, $condition)
  $found = $false
  foreach ($window in $elements) {
    if ($window.Current.Name -ne 'WAS A SENDER') { continue }
    $handle = [IntPtr]$window.Current.NativeWindowHandle
    $save = [WasUiCheck]::Count($handle, 'SALVAR')
    $open = [WasUiCheck]::Count($handle, 'ABRIR')
    Write-Host ("::notice title=Diagnóstico botões::salvar=$save, abrir=$open")
    if ($save -ge 1 -and $open -ge 1) {
      $found = $true
      Write-Host ("::notice title=Interface::Botões da aba ativa detectados: salvar=$save, abrir=$open.")
      Add-Type -AssemblyName System.Drawing
      $rect = $window.Current.BoundingRectangle
      $image = [System.Drawing.Bitmap]::new([int]$rect.Width, [int]$rect.Height)
      $graphics = [System.Drawing.Graphics]::FromImage($image)
      try {
        $graphics.CopyFromScreen([int]$rect.X,[int]$rect.Y,0,0,$image.Size)
        $scaled = [System.Drawing.Bitmap]::new($image, 480, [int](480 * $rect.Height / $rect.Width))
        try {
          $stream = [IO.MemoryStream]::new()
          try {
            $encoder = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
            $parameters = [System.Drawing.Imaging.EncoderParameters]::new(1)
            $parameters.Param[0] = [System.Drawing.Imaging.EncoderParameter]::new([System.Drawing.Imaging.Encoder]::Quality, [long]30)
            $scaled.Save($stream,$encoder,$parameters)
            $encoded = [Convert]::ToBase64String($stream.ToArray())
            $chunks = [int][Math]::Ceiling($encoded.Length / 3800.0)
            if ($chunks -le 8) {
              for ($n=0; $n -lt $chunks; $n++) {
                $start = $n * 3800; $size = [Math]::Min(3800,$encoded.Length-$start)
                Write-Host ("::notice title=Imagem-$n-$chunks::" + $encoded.Substring($start,$size))
              }
            }
          } finally { $stream.Dispose() }
        } finally { $scaled.Dispose() }
      } finally { $graphics.Dispose(); $image.Dispose() }
    }
  }
  if (-not $found) { throw 'Os botões de salvar e abrir não foram detectados no aplicativo em execução.' }
} finally { $process.Refresh(); if (!$process.HasExited) { Stop-Process -Id $process.Id -Force } }
