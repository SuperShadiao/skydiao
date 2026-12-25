@echo off
setlocal
cd /d "%~dp0"

set "JDK=D:\Program Files\Java\jdk-26.0.1"
set "VS=D:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools"
set "CEF=D:\JavaDevelop\skydiao\build\cef\cef_binary_156.0.35+gee5e2fa+chromium-156.0.8078.149_windows64"
set "OUT=D:\JavaDevelop\skydiao\build\cef\runtime"
set "WRAPPER=%CEF%\build_wrapper\libcef_dll_wrapper\Release\libcef_dll_wrapper.lib"
set "SYSLIBS=comctl32.lib crypt32.lib delayimp.lib gdi32.lib rpcrt4.lib shlwapi.lib wintrust.lib ws2_32.lib user32.lib ole32.lib"

if not exist "%OUT%" mkdir "%OUT%"

call "%VS%\VC\Auxiliary\Build\vcvars64.bat" >nul
if errorlevel 1 (
    echo [ERROR] vcvars64.bat not found
    exit /b 1
)

if not exist "%WRAPPER%" (
    echo [ERROR] libcef_dll_wrapper.lib not found, run build/build_cef_wrapper.ps1 first
    exit /b 1
)

cl /nologo /O2 /MT /EHsc /std:c++20 /LD /utf-8 /DNDEBUG ^
    /I"%JDK%\include" /I"%JDK%\include\win32" ^
    skydiao_cef_bootstrap.cpp ^
    /Fe:"%OUT%\skydiao_cef_bootstrap.dll" ^
    /link /NOIMPLIB /NOEXP user32.lib
if errorlevel 1 (
    echo [ERROR] bootstrap dll build failed
    exit /b 1
)

cl /nologo /O2 /MT /EHsc /std:c++20 /LD /utf-8 /DNDEBUG ^
    /I"%JDK%\include" /I"%JDK%\include\win32" /I"%CEF%" ^
    skydiao_cef.cpp ^
    /Fe:"%OUT%\skydiao_cef.dll" ^
    /link /NOIMPLIB /NOEXP "%WRAPPER%" "%CEF%\Release\libcef.lib" %SYSLIBS%
if errorlevel 1 (
    echo [ERROR] host dll build failed
    exit /b 1
)

cl /nologo /O2 /MT /EHsc /std:c++20 /utf-8 /DNDEBUG ^
    /I"%CEF%" ^
    skydiao_cef_subprocess.cpp ^
    /Fe:"%OUT%\skydiao_cef_subprocess.exe" ^
    /link /SUBSYSTEM:WINDOWS /ENTRY:mainCRTStartup "%WRAPPER%" "%CEF%\Release\libcef.lib" %SYSLIBS%
if errorlevel 1 (
    echo [ERROR] subprocess build failed
    exit /b 1
)

xcopy /Y /Q "%CEF%\Release\*.dll" "%OUT%\" >nul
copy /Y "%CEF%\Release\v8_context_snapshot.bin" "%OUT%" >nul
copy /Y "%CEF%\Release\vk_swiftshader_icd.json" "%OUT%" >nul
xcopy /Y /Q "%CEF%\Resources\*.pak" "%OUT%\" >nul
copy /Y "%CEF%\Resources\icudtl.dat" "%OUT%" >nul
if not exist "%OUT%\locales" mkdir "%OUT%\locales"
xcopy /Y /Q "%CEF%\Resources\locales\en-US.pak" "%OUT%\locales\" >nul

echo [OK] %OUT%
