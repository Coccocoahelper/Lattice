@echo off
rem Start a Lattice server on Minestom.
rem
rem   start-server.bat                     run the built LatticeMinestom jar
rem   start-server.bat build               run the Gradle jar build first, then start
rem   start-server.bat --no-viaproxy       do not start the in-process 1.8 translation listener
rem   start-server.bat --selftest bedwars/Lighthouse   run one selftest and exit
rem
rem Minestom speaks the modern protocol. The built-in via module (ViaVersion + ViaBackwards + ViaRewind,
rem shipped inside LatticeMinestom.jar and configured from config.yml's via: section) listens on 25566 and
rem forwards 1.8 clients to Lattice on 25577. No external ViaProxy process is started.
rem The 1.8 client endpoint is localhost:25566.
rem
rem Env:
rem   LATTICE_XMS / LATTICE_XMX   heap for Lattice, default 128m / 512m
rem   LATTICE_PORT                Lattice port, default 25577
rem   LATTICE_PROXY_PORT          1.8 endpoint port, default from config.yml's via.bind-address (25566)
rem   LATTICE_JVM_OPTS            extra JVM options for Lattice
setlocal enabledelayedexpansion
cd /d "%~dp0"

set "ROOT=%CD%"
set "PORT=25577"
if defined LATTICE_PORT set "PORT=%LATTICE_PORT%"
if not defined LATTICE_XMS set "LATTICE_XMS=128m"
if not defined LATTICE_XMX set "LATTICE_XMX=512m"
set "JAR=%ROOT%\modules\core\build\libs\LatticeMinestom.jar"
set "BUILD=0"
set "NO_VIA=0"
set "SELFTEST="

:parse
if "%~1"=="" goto parsed
if /i "%~1"=="build" set "BUILD=1"
if /i "%~1"=="--build" set "BUILD=1"
if /i "%~1"=="--no-viaproxy" set "NO_VIA=1"
if /i "%~1"=="--selftest" (
  set "SELFTEST=%~2"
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

rem --- Lattice (with the in-process 1.8 translation module) ----------------------------------------
set "VIA_ARGS="
if "%NO_VIA%"=="1" set "VIA_ARGS=-Dlattice.via.enabled=false"
if defined LATTICE_PROXY_PORT set "VIA_ARGS=%VIA_ARGS% -Dlattice.via.bind=0.0.0.0:%LATTICE_PROXY_PORT%"
cd /d "%ROOT%"
if defined SELFTEST (
  "%JAVA%" -Xms%LATTICE_XMS% -Xmx%LATTICE_XMX% -XX:MaxMetaspaceSize=160m %LATTICE_JVM_OPTS% -Dlattice.port=%PORT% -Dlattice.maps=maps -Dlattice.selftest=%SELFTEST% -Dlattice.selftest.ticks=%LATTICE_SELFTEST_TICKS% %VIA_ARGS% -jar "%JAR%"
) else (
  "%JAVA%" -Xms%LATTICE_XMS% -Xmx%LATTICE_XMX% -XX:MaxMetaspaceSize=160m %LATTICE_JVM_OPTS% -Dlattice.port=%PORT% -Dlattice.maps=maps %VIA_ARGS% -jar "%JAR%"
)
set "RC=%ERRORLEVEL%"
pause
exit /b %RC%
