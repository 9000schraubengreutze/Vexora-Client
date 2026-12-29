@echo off
call "%~dp0dev.bat" genSources %*
exit /b %ERRORLEVEL%
