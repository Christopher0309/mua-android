param([string]$Salida = 'E:\Port Aliance\capturas\captura.png', [int]$Ancho = 1280)
# Captura el contenido de la ventana del juego (WSLg / msrdc) aunque esté tapada, y la reduce a $Ancho px.
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System; using System.Runtime.InteropServices;
public class Win32 {
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
}
"@
[Win32]::SetProcessDPIAware() | Out-Null
New-Item -ItemType Directory -Force (Split-Path $Salida) | Out-Null
$p = Get-Process -Name msrdc -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if (-not $p) { 'No hay ventana del juego'; exit 1 }
$r = New-Object Win32+RECT; [Win32]::GetWindowRect($p.MainWindowHandle, [ref]$r) | Out-Null
$w = $r.Right - $r.Left; $h = $r.Bottom - $r.Top
$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$hdc = $g.GetHdc()
[Win32]::PrintWindow($p.MainWindowHandle, $hdc, 2) | Out-Null
$g.ReleaseHdc($hdc); $g.Dispose()
$scale = [Math]::Min(1.0, $Ancho / $w)
$small = New-Object System.Drawing.Bitmap ([int]($w * $scale)), ([int]($h * $scale))
$g2 = [System.Drawing.Graphics]::FromImage($small)
$g2.InterpolationMode = 'HighQualityBicubic'
$g2.DrawImage($bmp, 0, 0, $small.Width, $small.Height)
$small.Save($Salida, [System.Drawing.Imaging.ImageFormat]::Png)
$g2.Dispose(); $bmp.Dispose(); $small.Dispose()
"$($p.MainWindowTitle) -> $Salida"
