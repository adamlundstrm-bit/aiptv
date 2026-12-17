@echo off
cd /d "%~dp0"
echo Hamtar typsnittet Inter (gratis, fran github.com/rsms/inter)...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0hamta-typsnitt.ps1"
if errorlevel 1 (
  echo.
  echo Det gick inte att hamta typsnittet. Appen fungerar anda, med TV:ns standardtypsnitt.
)
echo.
echo Klart.
pause
