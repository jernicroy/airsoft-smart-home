#!/bin/bash
set -euo pipefail
[[ $1 =~ ^[a-z][a-z0-9_]+$ && $1 != smart_irrigation ]]
exec 3< "$2"
cd /srv/applications/smart-irrigation
docker compose exec -T db createdb -U irrigation "$1"
docker compose exec -T db pg_restore -U irrigation --exit-on-error -d "$1" <&3
echo "Restored into separate database $1. Verify before switching."
