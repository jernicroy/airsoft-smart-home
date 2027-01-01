#!/bin/bash
set -euo pipefail
umask 077
cd /srv/applications/smart-irrigation
out=/srv/backups/smart-irrigation/$(date -u +%Y%m%dT%H%M%SZ).dump
docker compose exec -T db pg_dump -U irrigation -Fc smart_irrigation > "$out.partial"
docker compose exec -T db pg_restore -l < "$out.partial" > /dev/null
mv "$out.partial" "$out"
echo "$out"
