@echo off
setlocal
cd /d "%~dp0"

set "JAVA_HOME=%CD%\.dev\jdk-21"
if not exist "%JAVA_HOME%\bin\javac.exe" (
    echo JDK 21: "%JAVA_HOME%\bin\javac.exe"
    exit /b 1
)

set "GRADLE_USER_HOME=%CD%\.dev\gradle"
set "TEMP=%CD%\.dev\temp"
set "TMP=%TEMP%"
if not exist "%TEMP%" mkdir "%TEMP%"

call "%CD%\gradlew.bat" %*
exit /b %ERRORLEVEL%
