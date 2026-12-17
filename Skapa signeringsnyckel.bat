@echo off
chcp 65001 >nul
setlocal
title AIP TV - skapa signeringsnyckel
cd /d "%~dp0"

echo.
echo  Skapar nyckeln som varje version av AIP TV signeras med.
echo  Den görs EN gång. Spara filen aiptv-release.jks på ett säkert ställe (t.ex. en USB-sticka).
echo  Tappar du bort den måste alla avinstallera och installera om appen.
echo.

set "KT=%ProgramFiles%\Android\Android Studio\jbr\bin\keytool.exe"
if not exist "%KT%" set "KT=keytool"

if exist aiptv-release.jks (
  echo  aiptv-release.jks finns redan - skapar ingen ny.
  goto export
)

set /p PW=" Välj ett lösenord (minst 6 tecken, inga mellanslag): "
"%KT%" -genkeypair -v -keystore aiptv-release.jks -alias aiptv -keyalg RSA -keysize 2048 -validity 10000 -storepass "%PW%" -keypass "%PW%" -dname "CN=AIP TV, O=AIP TV, C=SE"
if errorlevel 1 (
  echo.
  echo  Det gick inte. Kontrollera att Android Studio är installerat.
  pause & exit /b 1
)

:export
powershell -NoProfile -Command "[Convert]::ToBase64String([IO.File]::ReadAllBytes('aiptv-release.jks')) | Set-Content -NoNewline 'KEYSTORE_BASE64.txt'"
echo.
echo  Klart! Lägg in två "secrets" i GitHub-repot:
echo    Settings - Secrets and variables - Actions - New repository secret
echo.
echo    Namn: KEYSTORE_BASE64     Värde: hela innehållet i KEYSTORE_BASE64.txt (öppnas nu)
echo    Namn: KEYSTORE_PASSWORD   Värde: lösenordet du valde
echo.
echo  Radera KEYSTORE_BASE64.txt efteråt. Filerna laddas aldrig upp till GitHub.
notepad KEYSTORE_BASE64.txt
pause
