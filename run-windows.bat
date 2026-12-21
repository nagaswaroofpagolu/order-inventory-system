@echo off
cd /d "%~dp0"
python --version
if errorlevel 1 goto error
java Compile.java
if errorlevel 1 goto error
java -cp out InventoryTest
if errorlevel 1 goto error
echo Open http://127.0.0.1:8003 in your browser.
echo The server will display your admin and staff demo passwords.
java -cp out Main
goto end
:error
echo Setup failed. Install Python 3.10+ and a Java JDK 17 or newer, both on PATH.
:end
pause
