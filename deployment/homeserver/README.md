# Smart Irrigation on Ubuntu

## Deploy the backend from Windows

Use the same command for the first deployment and subsequent backend updates.
Open PowerShell in VS Code with JDK 17, SSH and SCP available. The Ubuntu
server needs Docker Compose, a mounted `/srv` volume and sudo access for
`jernic`. Allow internet access for dependency downloads and initial image pulls.

```powershell
Set-Location C:\Jernic\Projects\airsoft-smart-home
powershell -ExecutionPolicy Bypass -File .\deployment\homeserver\deploy.ps1
```

Verify the SSH host fingerprint on first connection. Enter the Ubuntu password
when SSH, SCP or sudo prompts for it. Expect a brief interruption during updates.

1. The Maven wrapper runs tests and packages the backend JAR on Windows.
2. SCP uploads the JAR and deployment files. Docker builds a timestamped image on Ubuntu.
3. For an existing PostgreSQL installation, the installer saves a backup under
   `/srv/backups/smart-irrigation/` before updating the running services.
4. Compose starts the services. Spring Boot applies pending Flyway migrations.
5. PowerShell checks the health endpoint over the LAN and prints
   `Healthy at http://192.168.31.157:8082` on success.

The installer generates credentials on first deployment and reuses the server's
`/srv/applications/smart-irrigation/.env` on updates. It does not upload a local
`.env` or flash ESP32 firmware. Both deployment commands replace the server's
`compose.yaml`, so keep any server-side changes in the repository too.

## Retry startup or apply a Compose change

If the server already has the tagged image and a configured `.env`, run this
from the repository root. It uploads Compose and retries startup without a
build, image pull or backup. Use the full deployment for backend code changes.

```powershell
powershell -ExecutionPolicy Bypass -File .\deployment\homeserver\deploy.ps1 -RetryStart
```

## Deploy to a different LAN address

Replace the example IP with the server's new address. For an existing deployment,
first update `LAN_IP` in the server's `.env` with `sudoedit`. The `-Server` flag
sets the SSH destination and health check address but leaves existing credentials
and `LAN_IP` unchanged. Update the ESP32 backend URL as well.

```powershell
powershell -ExecutionPolicy Bypass -File .\deployment\homeserver\deploy.ps1 -Server 192.168.31.160
```

## Verify deployment and follow logs

Open the [dashboard](http://192.168.31.157:8082) and confirm that
[health](http://192.168.31.157:8082/actuator/health) returns `{"status":"UP"}`.
Use a trusted LAN because HTTP carries credentials in clear text.

Connect from PowerShell with `ssh jernic@192.168.31.157`. On Ubuntu, run
the following commands. Both services should show `healthy`. Press Ctrl+C
to stop following logs without stopping the backend.

```bash
cd /srv/applications/smart-irrigation
sudo docker compose ps
sudo docker compose logs --tail=100 -f backend
```

From the same directory, retrieve the dashboard login privately, check resource
usage and verify that every migration succeeded.

    sudo grep ^APP_ADMIN_ .env
    sudo docker stats --no-stream
    sudo docker compose exec db psql -U irrigation -d smart_irrigation -c 'SELECT version, success FROM flyway_schema_history ORDER BY installed_rank'

## Verify device connectivity and persistence

After signing in, open [/api/v1/devices](http://192.168.31.157:8082/api/v1/devices)
in the same browser and check the JSON device list. For a new controller,
register the ESP32 and save its one-time token privately. Configure its matching
ID, token and backend base URL in firmware and flash separately. Verify a recent
heartbeat and use Test Connection without starting watering. Reserve the IP.
After moving networks update LAN_IP in .env and the firmware URL.

During a maintenance window, verify the device survives
`sudo docker compose up -d --force-recreate --wait --pull never`.
Repeat the checks after an offline reboot with the LAN available.

## Maintenance

Run the same Windows script for upgrades. It retains tagged images and takes
a live pre-upgrade dump. Pause edits during upgrades. For daily backups add
this line to root's crontab with sudo crontab -e

    15 2 * * * /bin/bash /srv/applications/smart-irrigation/backup.sh

Run sudo bash backup.sh manually and copy dumps to separate protected storage.
Monitor disk space and retain verified backups before pruning files. Test with
`sudo bash restore.sh recovery /srv/backups/smart-irrigation/TIMESTAMP.dump`.
Inspect recovery using psql before switching. The script requires a new DB name.

For a compatible rollback choose an earlier tag from sudo docker images
smart-irrigation, change RELEASE via sudoedit .env and run
`sudo docker compose up -d --no-deps --pull never --wait backend`.
For incompatible migrations stop backend first, back up current data, restore
the matching dump separately, and set backend DB_NAME in compose.yaml to
the verified recovery database before starting the old tag. Update backup.sh
to target that database and reconcile the deployment files before redeploying.
Changes since the selected backup will be absent from the restored database.
