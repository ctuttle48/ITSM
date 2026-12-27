@echo off
setlocal
cd /d "%~dp0"
title IT Service Center - Self-hosted workspace
if exist "..\.tools\node-v22.20.0-win-x64\node.exe" (
  "..\.tools\node-v22.20.0-win-x64\node.exe" app\local.mjs
) else (
  docker compose up -d --build --wait
)
if errorlevel 1 (
  echo Check docs\SETUP.md and the setup errors above.
  pause
  exit /b 1
)
start "" "http://127.0.0.1:8090/"
