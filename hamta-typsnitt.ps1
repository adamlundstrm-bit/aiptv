$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$z = Join-Path $env:TEMP 'inter.zip'
$d = Join-Path $env:TEMP 'inter'
Invoke-WebRequest 'https://github.com/rsms/inter/releases/download/v4.1/Inter-4.1.zip' -OutFile $z -UseBasicParsing
if (Test-Path $d) { Remove-Item $d -Recurse -Force }
Expand-Archive $z $d
$out = Join-Path $PSScriptRoot 'app\src\main\assets\fonts'
New-Item -ItemType Directory -Force $out | Out-Null
foreach ($w in @('Regular', 'Medium', 'SemiBold', 'Bold', 'ExtraBold')) {
    $name = "Inter-$w.ttf"
    $f = Get-ChildItem $d -Recurse -Filter $name | Select-Object -First 1
    if ($f) { Copy-Item $f.FullName (Join-Path $out $name) -Force; Write-Host "  OK: $name" }
    else { Write-Host "  Saknas: $name" }
}
