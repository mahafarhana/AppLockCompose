@echo off
setlocal enabledelayedexpansion
set KEYSTORE_PATH=app\applock-release.jks
set KEY_ALIAS=applock-upload

if exist "%KEYSTORE_PATH%" (
  echo Keystore already exists at %KEYSTORE_PATH%
  exit /b 1
)

set KEYTOOL_BIN=keytool
where keytool >nul 2>nul
if errorlevel 1 (
  if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\keytool.exe" (
    set KEYTOOL_BIN=%ProgramFiles%\Android\Android Studio\jbr\bin\keytool.exe
  ) else (
    echo keytool not found. Open Android Studio -^> Build -^> Generate Signed App Bundle.
    exit /b 1
  )
)

for /f "usebackq delims=" %%p in (`powershell -NoProfile -Command "-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 20 | ForEach-Object {[char]$_})"`) do set PASS=%%p

"%KEYTOOL_BIN%" -genkeypair -v -keystore "%KEYSTORE_PATH%" -alias "%KEY_ALIAS%" -keyalg RSA -keysize 2048 -validity 10000 -storepass "%PASS%" -keypass "%PASS%" -dname "CN=AppLock, OU=Mobile, O=Developer, L=City, ST=State, C=US"
if errorlevel 1 exit /b 1

(
  echo storeFile=app/applock-release.jks
  echo storePassword=%PASS%
  echo keyAlias=%KEY_ALIAS%
  echo keyPassword=%PASS%
) > keystore.properties

echo.
echo Created private release keystore and keystore.properties:
echo   Keystore File : %KEYSTORE_PATH%
echo   Key Alias     : %KEY_ALIAS%
echo   Password      : %PASS%
echo.
echo IMPORTANT: Back up %KEYSTORE_PATH% and password safely!
echo Now run: gradlew.bat bundleRelease
