#!/bin/sh
# One-time database setup for the demo (macOS with Homebrew, or any machine with PostgreSQL 14+).
#   brew install postgresql@16 && brew services start postgresql@16     (skip if already installed)
#   ./setup-db.sh
# Safe to run again: it drops and recreates the "takumi" database.
set -e
cd "$(dirname "$0")"
DB=${TAKUMI_DB_NAME:-takumi}
dropdb --if-exists "$DB"
createdb "$DB"
for f in src/main/resources/db/migration/V*.sql; do
  echo "loading $f"
  psql -d "$DB" -v ON_ERROR_STOP=1 -q -f "$f"
done
psql -d "$DB" -v ON_ERROR_STOP=1 -q -f tools/verify_schema.sql
echo "Database ready. Start the site with ./start.sh db"
