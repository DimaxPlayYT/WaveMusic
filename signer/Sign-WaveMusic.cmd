@echo off
setlocal
cd /d "%~dp0"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
where java.exe >nul 2>nul || goto :nojava
where keytool.exe >nul 2>nul || goto :nojava
set "KEY=%USERPROFILE%\WaveMusic-signing.p12"
if exist "%KEY%" goto :sign
echo No key found in "%KEY%".
echo If you have an existing key, restore your backup before signing.
choice /C YN /M "Generate a NEW key for a first installation"
if errorlevel 2 exit /b 1
keytool.exe -genkeypair -alias wave -keystore "%KEY%" -storetype PKCS12 -keyalg RSA -keysize 3072 -validity 15000 -dname "CN=Wave Music"
if errorlevel 1 goto :fail
:sign
java.exe -cp "lib\*" WaveSign.java "%KEY%"
if errorlevel 1 goto :fail
echo Keep a private backup of "%KEY%" and its password.
pause
exit /b 0
:nojava
echo Install JDK 17 or newer, then open this script again.
:fail
echo Signing did not finish. Do not delete the key.
pause
exit /b 1
