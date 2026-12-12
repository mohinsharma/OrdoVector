@echo off
setlocal
cd /d "%~dp0"

set "JAVAC=javac"
set "JAVA=java"
if exist "C:\Program Files\Java\jdk-26.0.1\bin\javac.exe" (
    set "JAVAC=C:\Program Files\Java\jdk-26.0.1\bin\javac.exe"
    set "JAVA=C:\Program Files\Java\jdk-26.0.1\bin\java.exe"
)

echo Compiling ORDO VECTOR Java sources...
"%JAVAC%" *.java
if errorlevel 1 (
    echo [ERROR] Compilation failed.
    pause
    exit /b 1
)

echo Starting ORDO VECTOR Web Server with MySQL JDBC driver...
"%JAVA%" -cp ".;lib/*" WebServer
pause
