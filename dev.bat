@echo off
setlocal
cd /d "%~dp0"

set "JDK="

for /d %%D in ("_local_and_tools\.tools\jdk-25*" ".tools\jdk-25*") do (
    if not defined JDK if exist "%%~fD\bin\java.exe" set "JDK=%%~fD"
)

if not defined JDK (
    if exist "%JAVA_HOME%\bin\java.exe" set "JDK=%JAVA_HOME%"
)

if not defined JDK (
    echo Java 25 was not found.
    echo Put a JDK 25 folder at _local_and_tools\.tools\jdk-25, or set JAVA_HOME to your JDK 25 folder.
    exit /b 1
)

set "JAVA_HOME=%JDK%"
call "%~dp0gradlew.bat" %*
exit /b %ERRORLEVEL%
