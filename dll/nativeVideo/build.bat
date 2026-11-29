@echo off
setlocal
cd /d "%~dp0"

set "JDK=D:\Program Files\Java\jdk-26.0.1"
set "VS=D:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools"
set "OUT=..\src\main\resources\assets\skydiao\native\win64"

if not exist "%OUT%" mkdir "%OUT%"

call "%VS%\VC\Auxiliary\Build\vcvars64.bat" >nul
if errorlevel 1 (
    echo [ERROR] vcvars64.bat not found
    exit /b 1
)

cl /nologo /O2 /MT /EHsc /LD /utf-8 /DNDEBUG ^
    /I"%JDK%\include" /I"%JDK%\include\win32" ^
    skydiao_mfvideo.cpp ^
    /Fe:"%OUT%\skydiao_mfvideo.dll" ^
    /link /NOIMPLIB /NOEXP mfplat.lib mfreadwrite.lib mfuuid.lib ole32.lib

if errorlevel 1 (
    echo [ERROR] build failed
    exit /b 1
)

echo [OK] %OUT%\skydiao_mfvideo.dll
