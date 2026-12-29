@echo off
call "%~dp0dev.bat" runClient %*
exit /b %ERRORLEVEL%
