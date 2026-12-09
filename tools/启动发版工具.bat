@echo off
chcp 65001 >nul
cd /d "%~dp0"
powershell.exe -STA -NoProfile -ExecutionPolicy Bypass -File "%~dp0ReleaseTool.ps1"
if errorlevel 1 pause
