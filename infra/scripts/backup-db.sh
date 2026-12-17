#!/usr/bin/env bash
# Dump the production database to a gzip file: infra/scripts/backup-db.sh [output-dir]
# Restore: gunzip -c file.sql.gz | docker compose -f docker-compose.prod.yml exec -T db psql -U codelens -d codelens
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT="${1:-backups}"
mkdir -p "$OUT"
FILE="$OUT/codelens-$(date -u +%Y%m%dT%H%M%SZ).sql.gz"
docker compose -f docker-compose.prod.yml exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner' | gzip > "$FILE"
echo "wrote $FILE"
