param([string]$OutputName='')
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
Add-Type -AssemblyName System.Drawing
$bmp=[System.Drawing.Bitmap]::new(256,256)
$g=[System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode='AntiAlias'
$shape=[System.Drawing.Drawing2D.GraphicsPath]::new()
$shape.AddArc(0,0,118,118,180,90)
$shape.AddArc(138,0,118,118,270,90)
$shape.AddArc(138,138,118,118,0,90)
$shape.AddArc(0,138,118,118,90,90)
$shape.CloseFigure()
$brush=[System.Drawing.Drawing2D.LinearGradientBrush]::new([System.Drawing.Rectangle]::new(0,0,256,256),[System.Drawing.Color]::FromArgb(46,201,248),[System.Drawing.Color]::FromArgb(74,53,231),65.0)
$g.FillPath($brush,$shape)
$pen=[System.Drawing.Pen]::new([System.Drawing.Color]::White,19)
$pen.StartCap='Round'
$pen.EndCap='Round'
$pen.LineJoin='Round'
$g.DrawLines($pen,[System.Drawing.Point[]]@([System.Drawing.Point]::new(40,174),[System.Drawing.Point]::new(102,107),[System.Drawing.Point]::new(140,148),[System.Drawing.Point]::new(210,72)))
$g.FillEllipse([System.Drawing.Brushes]::White,191,53,38,38)
$bmp.Save("$PSScriptRoot\Logo.png",[System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose()
$bmp.Dispose()
$bytes=[IO.File]::ReadAllBytes("$PSScriptRoot\Logo.png")
$writer=[IO.BinaryWriter]::new([IO.File]::Create("$PSScriptRoot\Logo.ico"))
$writer.Write([byte[]](0,0,1,0,1,0,0,0,0,0,1,0,32,0))
$writer.Write([int]$bytes.Length)
$writer.Write([int]22)
$writer.Write($bytes)
$writer.Dispose()
$f="$env:windir\Microsoft.NET\Framework64\v4.0.30319"
$name=[string][char]0x6F84+[char]0x76D8
if($OutputName){$name=$OutputName}
& "$f\csc.exe" /nologo /codepage:65001 /optimize+ /target:winexe "/out:..\$name.exe" /win32icon:Logo.ico /resource:Logo.png,Logo.png /resource:View.xaml,View.xaml /r:System.Web.Extensions.dll "/r:$f\WPF\WindowsBase.dll" "/r:$f\WPF\PresentationCore.dll" "/r:$f\WPF\PresentationFramework.dll" /r:System.Xaml.dll App.cs Market.cs Display.cs Ranking.cs Research.cs Paper.cs Portfolio.cs Daily.cs DailyView.cs WideFeed.cs Wide.cs Tracking.cs WideView.cs
if($LASTEXITCODE){throw 'Build failed'}
