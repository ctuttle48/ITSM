@echo off
setlocal
cd /d "%~dp0"
title IT Service Center - Local preview
set "JAVA=java"
if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
for /d %%J in ("..\.tools\jdk*") do if exist "%%~fJ\bin\javac.exe" set "JAVA=%%~fJ\bin\java.exe"
echo Starting the IT Service Center preview...
"%JAVA%" backend\ServiceCenter.java --open
if errorlevel 1 (
  echo Preview could not start. Check the error above and make sure JDK 17 or newer is installed.
  pause
  exit /b 1
)
