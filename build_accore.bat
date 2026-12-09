@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build_accore.ps1" %*
pause
