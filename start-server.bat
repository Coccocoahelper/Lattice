@echo off
rem Start a Lattice server on Minestom.
rem
rem   start-server.bat                     run the built LatticeMinestom jar and start ViaProxy in front of it
rem   start-server.bat build               run the Gradle jar build first, then start
rem   start-server.bat --no-viaproxy       only run Lattice (modern clients connect to LATTICE_PORT directly)
rem   start-server.bat --selftest bedwars/Lighthouse   run one selftest and exit (no ViaProxy)
rem
rem Minestom speaks the modern protocol. ViaProxy listens on 25566 and forwards 1.8 clients to Lattice on
rem 25577; it is downloaded into libs\viaproxy on first run and stopped again when this script exits.
rem The 1.8 client endpoint is localhost:25566.
rem
rem Env:
rem   LATTICE_XMS / LATTICE_XMX   heap for Lattice, default 128m / 512m
rem   LATTICE_PORT                Lattice port, default 25577
rem   LATTICE_PROXY_PORT          ViaProxy port, default 25566
rem   LATTICE_JVM_OPTS            extra JVM options for Lattice
rem   VIA_PROXY_VERSION           ViaProxy version, default 3.5.1
setlocal enabledelayedexpansion
cd /d "%~dp0"

set "ROOT=%CD%"
set "RUN=%ROOT%\run"
set "PORT=25577"
if defined LATTICE_PORT set "PORT=%LATTICE_PORT%"
set "PROXY_PORT=25566"
if defined LATTICE_PROXY_PORT set "PROXY_PORT=%LATTICE_PROXY_PORT%"
if not defined LATTICE_XMS set "LATTICE_XMS=128m"
if not defined LATTICE_XMX set "LATTICE_XMX=512m"
if not defined VIA_PROXY_VERSION set "VIA_PROXY_VERSION=3.5.1"
set "VIA_PROXY_JAR=%ROOT%\libs\viaproxy\ViaProxy-%VIA_PROXY_VERSION%.jar"
set "VIA_PROXY_URL=https://github.com/ViaVersion/ViaProxy/releases/download/v%VIA_PROXY_VERSION%/ViaProxy-%VIA_PROXY_VERSION%.jar"
set "JAR=%ROOT%\modules\core\build\libs\LatticeMinestom.jar"
set "BUILD=0"
set "VIA_PROXY=1"
set "SELFTEST="

:parse
if "%~1"=="" goto parsed
if /i "%~1"=="build" set "BUILD=1"
if /i "%~1"=="--build" set "BUILD=1"
if /i "%~1"=="--no-viaproxy" set "VIA_PROXY=0"
if /i "%~1"=="--selftest" (
  set "SELFTEST=%~2"
  set "VIA_PROXY=0"
  shift
)
shift
goto parse
:parsed

rem --- Java 25+ (Minestom 2026.12 requires it) -----------------------------------------------------
set "JAVA="
for /d %%D in ("%ROOT%\.tools\jdk*") do if exist "%%~fD\bin\java.exe" set "JAVA=%%~fD\bin\java.exe"
if not defined JAVA if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
if not defined JAVA for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*" "%ProgramFiles%\Eclipse Adoptium\jdk-26*" "%ProgramFiles%\Microsoft\jdk-25*" "%ProgramFiles%\Java\jdk-25*") do if exist "%%~fD\bin\java.exe" set "JAVA=%%~fD\bin\java.exe"
if not defined JAVA (
  where java >nul 2>&1 && for /f "delims=" %%J in ('where java') do if not defined JAVA set "JAVA=%%J"
)
if not defined JAVA (
  echo No JDK 25+ found. Install Temurin 25 from https://adoptium.net/temurin/releases/ and set JAVA_HOME, then rerun.
  pause
  exit /b 1
)
for /f "tokens=3" %%V in ('"%JAVA%" -version 2^>^&1 ^| findstr /r "version"') do set "JAVAVER=%%~V"
for /f "tokens=1 delims=." %%A in ("!JAVAVER!") do set "JAVAMAJOR=%%A"
set /a JAVAMAJOR=!JAVAMAJOR! 2>nul
if !JAVAMAJOR! LSS 25 (
  echo Java 25+ is required, found !JAVAVER! at "%JAVA%".
  pause
  exit /b 1
)
echo Java: "%JAVA%" (!JAVAVER!)

rem --- build ---------------------------------------------------------------------------------------
if "%BUILD%"=="1" (
  echo Building...
  call "%ROOT%\gradlew.bat" --no-daemon :core:jar
  if errorlevel 1 ( pause & exit /b 1 )
)
if not exist "%JAR%" (
  echo Missing LatticeMinestom.jar. Run "start-server.bat build".
  pause
  exit /b 1
)

rem --- ViaProxy ------------------------------------------------------------------------------------
set "PROXY_PID="
if "%VIA_PROXY%"=="1" (
  if not exist "%VIA_PROXY_JAR%" (
    echo Downloading ViaProxy %VIA_PROXY_VERSION%...
    if not exist "%ROOT%\libs\viaproxy" mkdir "%ROOT%\libs\viaproxy"
    powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri '%VIA_PROXY_URL%' -OutFile '%VIA_PROXY_JAR%'"
    if errorlevel 1 ( echo Could not download ViaProxy. & pause & exit /b 1 )
  )
  if not exist "%RUN%\viaproxy" mkdir "%RUN%\viaproxy"
  rem ViaProxy refuses to start with less than 256 MB of heap, so -Xmx256m is its floor.
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$p = Start-Process -FilePath '%JAVA%' -ArgumentList '-Xmx256m','-Dviaproxy.enableViaRewind=true','-Dviaproxy.enableViaLegacy=false','-Dviaproxy.enableViaAprilFools=false','-Dviaproxy.enableViaBedrock=false','-jar','%VIA_PROXY_JAR%','cli','--bind-address','0.0.0.0:%PROXY_PORT%','--backend-address','127.0.0.1:%PORT%','--auth-method','NONE' -WorkingDirectory '%RUN%\viaproxy' -WindowStyle Hidden -PassThru -RedirectStandardOutput '%RUN%\viaproxy.log' -RedirectStandardError '%RUN%\viaproxy.err'; $p.Id | Set-Content '%RUN%\viaproxy.pid'"
  if errorlevel 1 ( echo ViaProxy could not be started. & pause & exit /b 1 )
  set /p PROXY_PID=<"%RUN%\viaproxy.pid"
  set "READY=0"
  for /l %%I in (1,1,40) do (
    if "!READY!"=="0" (
      netstat -ano | findstr /r ":%PROXY_PORT% .*LISTENING" >nul && set "READY=1"
    )
    if "!READY!"=="0" ping -n 2 127.0.0.1 >nul
  )
  if "!READY!"=="1" (
    echo ViaProxy: 1.8 clients connect to localhost:%PROXY_PORT% -^> 127.0.0.1:%PORT%
  ) else (
    echo ViaProxy did not open port %PROXY_PORT% in time; see run\viaproxy.log
  )
)

rem --- Lattice -------------------------------------------------------------------------------------
cd /d "%ROOT%"
if defined SELFTEST (
  "%JAVA%" -Xms%LATTICE_XMS% -Xmx%LATTICE_XMX% -XX:MaxMetaspaceSize=160m %LATTICE_JVM_OPTS% -Dlattice.port=%PORT% -Dlattice.maps=maps -Dlattice.selftest=%SELFTEST% -Dlattice.selftest.ticks=%LATTICE_SELFTEST_TICKS% -jar "%JAR%"
) else (
  "%JAVA%" -Xms%LATTICE_XMS% -Xmx%LATTICE_XMX% -XX:MaxMetaspaceSize=160m %LATTICE_JVM_OPTS% -Dlattice.port=%PORT% -Dlattice.maps=maps -jar "%JAR%"
)
set "RC=%ERRORLEVEL%"
if defined PROXY_PID taskkill /F /PID %PROXY_PID% >nul 2>&1
pause
exit /b %RC%
