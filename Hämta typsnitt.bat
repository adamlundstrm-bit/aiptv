@echo off
cd /d "%~dp0"
echo Hamtar typsnittet Inter (gratis, fran github.com/rsms/inter)...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference=Stop; $z=Join-Path $env:TEMP inter.zip; $d=Join-Path $env:TEMP inter; Invoke-WebRequest https://github.com/rsms/inter/releases/download/v4.1/Inter-4.1.zip -OutFile $z; if (Test-Path $d) { Remove-Item $d -Recurse -Force }; Expand-Archive $z $d; $out=app\src\main\assets\fonts; New-Item -ItemType Directory -Force $out | Out-Null; foreach ($w in Regular,Medium,SemiBold,Bold,ExtraBold) { $f=Get-ChildItem $d -Recurse -Filter (Inter-+$w+.ttf) | Select-Object -First 1; if ($f) { Copy-Item $f.FullName (Join-Path $out (Inter-+$w+.ttf)) -Force; Write-Host (  OK: Inter-+$w) } else { Write-Host (  Saknas: Inter-+$w) } }"
if errorlevel 1 (
  echo.
  echo Det gick inte att hamta typsnittet. Appen fungerar anda, med TV:ns standardtypsnitt.
)
echo.
echo Klart.
pause
