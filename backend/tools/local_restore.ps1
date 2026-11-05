<#
    Nạp một file dump (pg_dump -Fc) vào PostgreSQL của docker-compose.yml ở gốc repo
    (project "vflmanagement", container vflmanagement-db, cổng 55433), rồi chạy Flyway
    đưa schema lên bản migration mới nhất trong repo.

        .\backend\tools\local_restore.ps1 C:\Users\me\Downloads\vfl_crm_2026-10-28.dump
        .\backend\tools\local_restore.ps1 <file.dump> -SkipMigrate   # giữ nguyên version của dump
        .\backend\tools\local_restore.ps1 <file.dump> -Repair        # flyway repair trước khi migrate

    -Repair dùng khi Flyway báo "checksum mismatch": dump lấy từ máy dev đã chạy bản nháp
    của một migration rồi file đó mới được sửa và commit. repair ghi đè checksum trong
    flyway_schema_history bằng file hiện tại — chỉ dùng khi đã chắc schema của dump khớp file.

    Database crm_local bị XOÁ và tạo lại trước khi nạp: pg_restore --clean chỉ dọn những
    object có trong dump, bảng do migration mới hơn tạo ra sẽ còn sót lại.

    Flyway chạy ở đây vì application.yml tắt Flyway theo mặc định (fail-closed). Dump cũ
    hơn code mà không migrate thì backend khởi động trên schema thiếu cột/bảng.
#>

param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string]$DumpPath,

    [switch]$SkipMigrate,

    [switch]$Repair,

    # Mật khẩu trong dump là của máy khác. Đặt lại tài khoản này (giống local_db.ps1 seed)
    # để đăng nhập được ngay; các tài khoản khác giữ nguyên.
    [string]$Login    = 'admin',
    [string]$Password = 'admin12345'
)

$ErrorActionPreference = 'Stop'

$repo      = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$root      = Split-Path -Parent $repo
$compose   = Join-Path $root 'docker-compose.yml'
$sqlDir    = Join-Path $repo 'src\main\resources\db\migration'
$container = 'vflmanagement-db'
$network   = 'vflmanagement_default'
$dbname    = 'crm_local'
$dbuser    = 'crm_local'
$dbpass    = 'crm_local_pw'

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Không thấy docker. Mở Docker Desktop rồi chạy lại."
}
$DumpPath = (Resolve-Path $DumpPath).Path

# PowerShell 5.1 biến stderr của native command thành lỗi khi EAP=Stop; tự xét $LASTEXITCODE.
function Invoke-Native([string]$what, [scriptblock]$cmd) {
    $prevEAP = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $out = & $cmd 2>&1 | ForEach-Object { $_.ToString() }
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prevEAP
    if ($code -ne 0) {
        $out | ForEach-Object { Write-Host "   $_" }
        throw "$what thất bại (exit $code)."
    }
    return $out
}

Write-Host "── Bật vflmanagement (db + redis)…"
Invoke-Native 'docker compose up' { docker compose -f $compose up -d --wait } | Out-Null

Write-Host "── Xoá và tạo lại database $dbname…"
Invoke-Native 'DROP DATABASE' {
    docker exec $container psql -q -v ON_ERROR_STOP=1 -U $dbuser -d postgres `
        -c "DROP DATABASE IF EXISTS $dbname WITH (FORCE);" `
        -c "CREATE DATABASE $dbname OWNER $dbuser;"
} | Out-Null

Write-Host "── Nạp $DumpPath…"
Invoke-Native 'docker cp' { docker cp $DumpPath "${container}:/tmp/restore.dump" } | Out-Null
try {
    Invoke-Native 'pg_restore' {
        docker exec $container pg_restore --no-owner --no-acl --exit-on-error `
            -U $dbuser -d $dbname /tmp/restore.dump
    } | Out-Null
} finally {
    & docker exec $container rm -f /tmp/restore.dump 2>$null | Out-Null
}

function Invoke-Flyway([string]$verb) {
    Invoke-Native "flyway $verb" {
        docker run --rm --network $network `
            -v "$($sqlDir):/flyway/sql" `
            flyway/flyway:10 `
            "-url=jdbc:postgresql://db:5432/$dbname" "-user=$dbuser" "-password=$dbpass" `
            '-table=flyway_schema_history' `
            $verb
    } | Where-Object { $_ -match 'Current version|Migrating|Successfully|Repair|ERROR' } |
        ForEach-Object { Write-Host "   $_" }
}

if (-not $SkipMigrate) {
    Write-Host "── Sửa độ lệch đã biết của dump cũ (local_restore_drift.sql)…"
    $drift = Join-Path $repo 'tools\local_restore_drift.sql'
    Invoke-Native 'docker cp' { docker cp $drift "${container}:/tmp/drift.sql" } | Out-Null
    Invoke-Native 'drift fix' {
        docker exec $container psql -q -v ON_ERROR_STOP=1 -U $dbuser -d $dbname -f /tmp/drift.sql
    } | Out-Null

    if ($Repair) {
        Write-Host "── flyway repair…"
        Invoke-Flyway 'repair'
    }
    Write-Host "── Chạy migration…"
    Invoke-Flyway 'migrate'
}

Write-Host "── Đặt lại tài khoản quản trị $Login…"
$seedSql = Join-Path $repo 'tools\create_admin_account.sql'
Invoke-Native 'docker cp' { docker cp $seedSql "${container}:/tmp/seed.sql" } | Out-Null
Invoke-Native 'create_admin_account.sql' {
    docker exec $container psql -q -v ON_ERROR_STOP=1 -U $dbuser -d $dbname `
        -v tenant=1 -v "login=$Login" -v "password=$Password" -f /tmp/seed.sql
} | Out-Null

$version = & docker exec $container psql -qtA -U $dbuser -d $dbname -c `
    "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1;"
Write-Host ""
Write-Host "── Xong. DB đang ở version $version."
Write-Host "   Postgres: localhost:55433/$dbname  ($dbuser / $dbpass)"
Write-Host "   Redis:    127.0.0.1:6379"
Write-Host "   Đăng nhập: $Login / $Password   (DB cục bộ dùng xong thì vứt — đừng dùng mật khẩu này ở đâu khác)"
Write-Host "   application.yml đã mặc định trỏ vào đây: cd backend; .\mvnw spring-boot:run"
