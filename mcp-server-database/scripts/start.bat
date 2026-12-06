@echo off
title mcp-server-database [multi-datasource]
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0_run.ps1"
echo.
pause
