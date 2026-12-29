@echo off
call "%~dp0dev.bat" build %*
exit /b %ERRORLEVEL%
