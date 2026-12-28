@echo off
rem Starts Takumi on Windows: the Java server plus the site, on http://localhost:8080
rem   start.bat        data in memory (lost on exit), no database needed
rem   start.bat db     data in PostgreSQL (run setup-db.bat once first)
setlocal
cd /d "%~dp0"
if /i not "%~1"=="db" goto run
if "%PGUSER%"=="" set PGUSER=postgres
if "%PGPASSWORD%"=="" set /p PGPASSWORD=PostgreSQL password for user %PGUSER%: 
if "%TAKUMI_DB_URL%"=="" set "TAKUMI_DB_URL=jdbc:postgresql://localhost/takumi?user=%PGUSER%&password=%PGPASSWORD%"
echo Using the PostgreSQL database "takumi" as %PGUSER%
:run
echo Open http://localhost:8080  (demo login: demo@takumi.test / takumi-demo)
call mvn -q compile exec:java
