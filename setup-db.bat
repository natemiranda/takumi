@echo off
rem One-time database setup for the demo on Windows (PostgreSQL 14 or newer, psql on the PATH).
rem Safe to run again: it drops and recreates the "takumi" database.
setlocal
cd /d "%~dp0"
if "%PGUSER%"=="" set PGUSER=postgres
if "%PGPASSWORD%"=="" set /p PGPASSWORD=PostgreSQL password for user %PGUSER%: 
dropdb --if-exists takumi || goto fail
createdb takumi || goto fail
for %%f in (src\main\resources\db\migration\V*.sql) do (
  echo loading %%f
  psql -d takumi -v ON_ERROR_STOP=1 -q -f "%%f" || goto fail
)
psql -d takumi -v ON_ERROR_STOP=1 -q -f tools\verify_schema.sql || goto fail
echo Database ready. Start the site with: start.bat db
exit /b 0
:fail
echo Database setup failed. See the message above.
exit /b 1
