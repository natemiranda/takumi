#!/bin/sh
# Starts Takumi: the Java server plus the site, on http://localhost:8080
#   ./start.sh        data in memory (lost on exit)
#   ./start.sh db     data in PostgreSQL (run ./setup-db.sh once first)
cd "$(dirname "$0")"
if [ "$1" = "db" ]; then
  export TAKUMI_DB_URL="${TAKUMI_DB_URL:-jdbc:postgresql://localhost/takumi?user=$(whoami)}"
  echo "Using database: $TAKUMI_DB_URL"
fi
echo "Open http://localhost:${TAKUMI_PORT:-8080}  (demo login: demo@takumi.test / takumi-demo)"
exec mvn -q compile exec:java
