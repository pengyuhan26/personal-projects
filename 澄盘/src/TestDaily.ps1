$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$dir=(New-Item -ItemType Directory -Path (Join-Path $root ('测试记录\收盘观察验证-'+[Guid]::NewGuid().ToString('N')))).FullName
$arc=(New-Item -ItemType Directory -Force -Path (Join-Path $dir '收盘观察')).FullName
$exe=Join-Path $dir '澄盘.exe'
Copy-Item -LiteralPath (Join-Path $root '澄盘.exe') -Destination $exe -Force
Copy-Item -LiteralPath (Join-Path $root '收盘观察\2026-12-18.quant.json') -Destination $arc -Force
function Invoke-DailyProbe([string]$command,[int]$expected){
 $p=Start-Process -FilePath $exe -ArgumentList $command -WorkingDirectory $dir -WindowStyle Hidden -PassThru -Wait
 if($p.ExitCode -ne $expected){throw "$command return $($p.ExitCode), expected $expected"}
}
function Save-DailyProbe{
 $fixture|ConvertTo-Json -Depth 10|Set-Content -LiteralPath (Join-Path $dir 'fixture.tmp') -Encoding UTF8
}
$fixture=@{tradeDate='2026-12-17';status='no_match';summary='界面演示 · 此处为无匹配状态的样例。';tradingDayVerified=$true;candidates=@()}
Save-DailyProbe
Invoke-DailyProbe '--import-daily fixture.tmp' 0
$fixture.tradeDate='2026-12-16'
$fixture.status='insufficient_data';$fixture.summary='界面演示 · 缺少资料。'
Save-DailyProbe
Invoke-DailyProbe '--stage-daily fixture.tmp' 0
if((Get-Content -Raw -LiteralPath (Join-Path $arc '2026-12-16.json')|ConvertFrom-Json).origin -ne '待同步'){throw "lost origin"}
Invoke-DailyProbe '--stage-daily fixture.tmp' 6
$fixture.tradeDate='2026-12-18'
$fixture.status='selected'
$fixture.summary='界面演示 · 以下为虚构样例，供测试本地阅读布局和原文按钮。'
$fixture.candidates=@(@{name='示例公司';code='600000';rationale='样例用于验证收盘研究与量化快照能够并列展示，不代表实际行情。';quality='核对已披露财报中的盈利质量、现金流与负债。';catalyst='核实事件日期、进度和可能的不确定性。';counterEvidence='关注公告延期及现金流变化。';invalidation='若时间窗口内未出现预期事件，则重新评估。';sources=@(@{title='交易所原文按钮示例';url='https://www.sse.com.cn/'},@{title='公告原文按钮示例';url='https://www.cninfo.com.cn/'})})
Save-DailyProbe
Invoke-DailyProbe '--import-daily fixture.tmp' 0
$fixture.candidates[0].sources[0].url='https://sse.com.cn.invalid/unsafe'
Save-DailyProbe
Invoke-DailyProbe '--import-daily fixture.tmp' 2
$fixture.candidates=@();Save-DailyProbe
Invoke-DailyProbe '--import-daily fixture.tmp' 2
$fixture.status='no_match';$fixture.testOnly=$true;Save-DailyProbe
Invoke-DailyProbe '--import-daily fixture.tmp' 2
$fixture.testOnly=$false;$fixture.tradeDate='2026-12-19';Save-DailyProbe
Invoke-DailyProbe '--import-daily fixture.tmp' 2
if((Get-Content -Raw -LiteralPath (Join-Path $arc '2026-12-18.json')|ConvertFrom-Json).status -ne 'selected'){throw "corrupt"}
Invoke-DailyProbe '--preview --observe --offline' 0
if(Test-Path -LiteralPath (Join-Path $dir 'observe-error.log')){throw 'preview failed'}
'Daily import validation and rendering OK'
