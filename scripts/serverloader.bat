@echo off
rem Тонкий лаунчер ServerLoader для Windows.
rem Ищет Java так же, как сама утилита: сначала javas\<major>\ в доме, потом PATH.
setlocal enabledelayedexpansion

set "APP_HOME=%~dp0.."
set "MAIN_CLASS=io.serverloader.cli.ServerLoaderCli"
if "%SERVERLOADER_HOME%"=="" (
    set "SL_HOME=%USERPROFILE%\.serverloader"
) else (
    set "SL_HOME=%SERVERLOADER_HOME%"
)

set "JAVA_BIN="
if exist "%SL_HOME%\javas" (
    for /d %%D in ("%SL_HOME%\javas\*") do (
        if exist "%%D\bin\java.exe" set "JAVA_BIN=%%D\bin\java.exe"
    )
)

if "%JAVA_BIN%"=="" (
    for %%J in (java.exe) do if not "%%~$PATH:J"=="" set "JAVA_BIN=%%~$PATH:J"
)

if "%JAVA_BIN%"=="" (
    echo ServerLoader: Java не найдена.>^&2
    echo Поставьте JDK и повторите, например: winget install Microsoft.OpenJDK.25>^&2
    exit /b 1
)

"%JAVA_BIN%" -Dfile.encoding=UTF-8 -cp "%APP_HOME%\lib\*" %MAIN_CLASS% %*
exit /b %ERRORLEVEL%
