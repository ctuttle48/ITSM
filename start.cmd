@echo off
cd /d "%~dp0"
if exist "..\.tools\jdk21.0.13_1\bin\java.exe" (
  "..\.tools\jdk21.0.13_1\bin\java.exe" backend\Hello.java
) else (
  java backend\Hello.java
)
