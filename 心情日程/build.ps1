param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = 'D:\CodexTools\AndroidSdk' }
if (!$Jdk) { $Jdk = 'D:\steam\IntelliJ IDEA 2026.2.0.1\jbr' }
function Find-SdkFile($relative, $expanded) {
    foreach ($candidate in @("$Sdk\$relative", "$Sdk\$expanded")) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    throw "Android SDK file missing: $relative"
}
function Invoke-BuildTool($tool, $arguments) {
    & $tool @arguments
    if ($LASTEXITCODE -ne 0) { throw "$tool exited with $LASTEXITCODE" }
}
$android = Find-SdkFile 'platforms\android-35\android.jar' 'android-35\android.jar'
$aapt2 = Find-SdkFile 'build-tools\35.0.1\aapt2.exe' 'android-15\aapt2.exe'
$tools = Split-Path $aapt2
Add-Type -AssemblyName System.IO.Compression.FileSystem
$work = Join-Path $PSScriptRoot '.build'
New-Item -ItemType Directory -Force $work | Out-Null
Push-Location $work
try {
    $classes = New-Item -ItemType Directory ("classes-" + [guid]::NewGuid())
    $sources = @(Get-ChildItem "$PSScriptRoot\app\src" -File -Filter '*.java' -Recurse | ForEach-Object FullName)
    Invoke-BuildTool "$Jdk\bin\javac.exe" (@('-encoding','UTF-8','--release','8','-Xlint:-options','-classpath',$android,'-d',$classes.FullName) + $sources)
    $archive = Join-Path $work 'classes.jar'
    if (Test-Path -LiteralPath $archive) { Remove-Item -LiteralPath $archive }
    [IO.Compression.ZipFile]::CreateFromDirectory($classes.FullName, $archive)
    Invoke-BuildTool "$Jdk\bin\java.exe" @('-cp',"$tools\lib\d8.jar",'com.android.tools.r8.D8','--lib',$android,'--min-api','26','--output','.','classes.jar')
    Invoke-BuildTool $aapt2 @('compile','--dir','..\app\res','-o','journal-res.zip')
    # AssetManager.openFd requires ZIP_STORED. Windows PowerShell's NoCompression
    # can still emit a DEFLATE stream. Link the tone directory directly to
    # avoid backslashes in nested asset paths with the Windows aapt2 build.
    Invoke-BuildTool $aapt2 @('link','-I',$android,'--manifest',"$PSScriptRoot\AndroidManifest.xml",
        '-A','..\app\assets\alarm-tones','-0','ogg','-o','resources.apk','journal-res.zip')
    $resources = [IO.Compression.ZipFile]::Open((Join-Path $work 'resources.apk'), 'Update')
    try {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($resources, (Join-Path $work 'classes.dex'), 'classes.dex') | Out-Null
    } finally {
        $resources.Dispose()
    }
    Invoke-BuildTool "$tools\zipalign.exe" @('-f','4','resources.apk','aligned.apk')
    if (!(Test-Path -LiteralPath prototype.keystore)) {
        Invoke-BuildTool "$Jdk\bin\keytool.exe" @('-genkeypair','-keystore','prototype.keystore','-storepass','android',
            '-alias','prototype','-keypass','android','-dname','CN=Mood Agenda Prototype','-keyalg','RSA','-keysize','2048','-validity','10000','-noprompt')
    }
    $apkName = ([string][char]0x5FC3) + [char]0x60C5 + [char]0x65E5 + [char]0x7A0B + '-1.3.apk'
    $apk = Join-Path $PSScriptRoot $apkName
    Invoke-BuildTool "$Jdk\bin\java.exe" @('-jar',"$tools\lib\apksigner.jar",'sign','--v4-signing-enabled','false','--ks','prototype.keystore',
        '--ks-pass','pass:android','--key-pass','pass:android','--out',$apk,'aligned.apk')
    Invoke-BuildTool "$Jdk\bin\java.exe" @('-jar',"$tools\lib\apksigner.jar",'verify','--verbose',$apk)
    Write-Output $apk
} finally {
    Pop-Location
}

