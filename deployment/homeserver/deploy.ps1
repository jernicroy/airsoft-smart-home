param([string]$Server = '192.168.31.157', [switch]$RetryStart)
$ErrorActionPreference = 'Stop'
$remote = "jernic@$Server"
$release = Get-Date -Format yyyyMMddHHmmss
$stage = "irrigation-$release"
$url = "http://${Server}:8082"
if ($RetryStart) {
    $root = '/srv/applications/smart-irrigation'
    scp "$PSScriptRoot/compose.yaml" "${remote}:$stage.yaml"
    if ($LASTEXITCODE) { throw 'Compose upload failed' }
    ssh -t $remote "sudo install -m 600 $stage.yaml $root/compose.yaml && cd $root && sudo docker compose up -d --pull never --wait --wait-timeout 360 backend"
    if ($LASTEXITCODE) { throw 'Backend start failed' }
    if ((Invoke-RestMethod "$url/actuator/health").status -ne 'UP') { throw 'Health check failed' }
    Write-Host "Healthy at $url"
    return
}
Push-Location "$PSScriptRoot/../../backend"
try {
    if (!(Get-Command java -ErrorAction SilentlyContinue) -and !$env:JAVA_HOME) {
        $env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Microsoft\jdk-17*' -Directory | Select-Object -First 1).FullName
    }
    & .\mvnw.cmd -B -ntp clean package
    if ($LASTEXITCODE) { throw 'Build failed' }
    $jar = (Get-Item target/smart-irrigation-platform-*.jar).FullName
    ssh $remote "mkdir -m 700 $stage"
    if ($LASTEXITCODE) { throw 'SSH staging failed' }
    scp $jar Dockerfile .dockerignore "$PSScriptRoot/compose.yaml" "$PSScriptRoot/.env.example" "$PSScriptRoot/install.sh" "$PSScriptRoot/backup.sh" "$PSScriptRoot/restore.sh" "${remote}:$stage/"
    if ($LASTEXITCODE) { throw 'Upload failed' }
    ssh -t $remote "cd $stage && sed -i 's/\r$//' *.sh && sudo bash install.sh $release $Server"
    if ($LASTEXITCODE) { throw 'Server installation failed' }
    if ((Invoke-RestMethod "$url/actuator/health").status -ne 'UP') { throw 'Health check failed' }
    Write-Host "Healthy at $url"
} finally { Pop-Location }
