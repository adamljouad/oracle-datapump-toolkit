@echo off
cd /d "%~dp0"
where javaw >nul 2>&1
if errorlevel 1 (
  echo Java non trovato. Installa Java 8 o successivo e riprova.
  pause
  exit /b 1
)
start "" javaw -jar DataPumpToolkit.jar
