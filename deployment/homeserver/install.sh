#!/bin/bash
set -euo pipefail
umask 077
mountpoint -q /srv || { echo "Missing /srv mount"; exit 1; }
[[ $1 =~ ^[0-9]{14}$ && $2 =~ ^[0-9.]+$ ]]
root=/srv/applications/smart-irrigation
data=/srv/databases/postgresql/smart-irrigation
backup=/srv/backups/smart-irrigation
release=$root/releases/$1
mkdir -p "$root/releases" "$data" "$backup"
exec 9>"$root/.deploy.lock"
flock -n 9
if [[ ! -f $root/.env ]]; then
    if [[ -n $(ls -A "$data") || -e $root/compose.yaml ]]; then
        echo "Existing deployment or data found. Inspect before proceeding."
        exit 1
    fi
    admin=$(openssl rand -hex 20)
    password=$(openssl rand -hex 32)
    printf 'LAN_IP=%s\nAPP_ADMIN_USER=admin\nAPP_ADMIN_PASSWORD=%s\nDB_PASSWORD=%s\n' "$2" "$admin" "$password" > "$root/.env"
fi
mkdir "$release"
cp Dockerfile .dockerignore "$release/"
cp smart-irrigation-platform-*.jar "$release/application.jar"
docker build -t "smart-irrigation:$1" "$release"
if [[ -f $data/PG_VERSION ]]; then
    [[ -f $root/compose.yaml ]] || exit 1
    (cd "$root" && docker compose up -d --wait db && bash backup.sh)
fi
install -m 600 compose.yaml .env.example backup.sh restore.sh "$root/"
cd "$root"
sed -i '/^RELEASE=/d' .env
echo "RELEASE=$1" >> .env
docker compose config -q
docker compose up -d --wait --wait-timeout 360
docker compose ps
echo "Retrieve the login with sudo grep ^APP_ADMIN_ $root/.env"
