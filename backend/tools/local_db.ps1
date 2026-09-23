<#
    Dựng database PostgreSQL cục bộ cho profile mặc định.

        .\crm\tools\local_db.ps1 up      # dựng container + chạy migration
        .\crm\tools\local_db.ps1 down    # xoá container (mất dữ liệu)
        .\crm\tools\local_db.ps1 reset   # down rồi up — schema sạch
        .\crm\tools\local_db.ps1 status  # đang chạy không, đang ở version nào

    Khớp đúng giá trị mặc định trong application.yml:

        jdbc:postgresql://localhost:55433/crm_local   crm_local / crm_local_pw

    Cổng 55433 chứ không phải 55432: 55432 dành cho database TEST
    (CRM_TEST_DB_URL). Hai thứ dùng chung một cổng thì chạy test trong lúc đang
    mở app sẽ đạp lên nhau, và kiểu hỏng đó rất khó đoán ra.

    `up` chạy luôn Flyway lên database cục bộ. Đây là chỗ Flyway được phép chạy
    tự do — nó là container dùng xong thì vứt. Production đi đường khác hẳn:
    tools/prod_migrate.ps1, có preflight và bắt buộc backup.
#>

param(
    [Parameter(Position = 0)]
    [ValidateSet('up', 'down', 'reset', 'status', 'seed')]
    [string]$Action = 'status',

    [string]$Login    = 'admin',
    [string]$Password = 'admin12345'
)

$ErrorActionPreference = 'Stop'

$repo      = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$sqlDir    = Join-Path $repo 'src\main\resources\db\migration'
$container = 'crm-local-db'
$port      = 55433
$dbname    = 'crm_local'
$dbuser    = 'crm_local'
$dbpass    = 'crm_local_pw'
$jdbc      = "jdbc:postgresql://host.docker.internal:$port/$dbname"

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Không thấy docker. Mở Docker Desktop rồi chạy lại."
}

function Test-Running {
    $names = & docker ps --format '{{.Names}}' 2>$null
    return ($names -contains $container)
}

function Invoke-Flyway([string]$verb) {
    $prevEAP = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $out = & docker run --rm `
        -v "$($sqlDir)`:/flyway/sql" `
        flyway/flyway:10 `
        "-url=$jdbc" "-user=$dbuser" "-password=$dbpass" `
        '-baselineOnMigrate=true' '-baselineVersion=0' `
        '-cleanDisabled=false' '-table=flyway_schema_history' `
        $verb 2>&1 | ForEach-Object { $_.ToString() }
    $ErrorActionPreference = $prevEAP
    return $out
}

function Start-Db {
    if (Test-Running) {
        Write-Host "── $container đang chạy sẵn ở cổng $port."
    } else {
        & docker rm -f $container 2>$null | Out-Null
        Write-Host "── Dựng $container (postgres:16) ở cổng $port…"
        & docker run -d --name $container -p "$port`:5432" `
            -e "POSTGRES_USER=$dbuser" -e "POSTGRES_PASSWORD=$dbpass" `
            -e "POSTGRES_DB=$dbname" postgres:16 | Out-Null

        $ready = $false
        foreach ($i in 1..60) {
            & docker exec $container pg_isready -U $dbuser -d $dbname 2>$null | Out-Null
            if ($LASTEXITCODE -eq 0) { $ready = $true; break }
            Start-Sleep -Milliseconds 500
        }
        if (-not $ready) { throw "Postgres không sẵn sàng sau 30 giây. Xem: docker logs $container" }
        Write-Host "── Postgres sẵn sàng."
    }

    Write-Host "── Chạy migration…"
    $out = Invoke-Flyway 'migrate'
    $out | Where-Object { $_ -match 'Migrating|Successfully|ERROR|WARNING' } | ForEach-Object { Write-Host "   $_" }

    Write-Host "── Tạo tài khoản quản trị…"
    Initialize-Admin

    Write-Host ""
    Write-Host "── Xong. Chạy backend:"
    Write-Host "   cd crm; .\mvnw spring-boot:run"
    Write-Host ""
    Write-Host "   (application.yml đã mặc định trỏ vào đây — không cần biến môi trường nào.)"
}

function Initialize-Admin {
    # create_admin_account.sql băm mật khẩu bằng pgcrypto (bcrypt cost 10), đúng
    # định dạng $2a$ mà BCryptPasswordEncoder đọc được. Image postgres:16 có sẵn
    # contrib nhưng extension chưa được bật, và V0/V0.1 không bật nó.
    & docker exec $container psql -q -U $dbuser -d $dbname `
        -c 'CREATE EXTENSION IF NOT EXISTS pgcrypto;' | Out-Null

    $seedSql = Join-Path $repo 'tools/create_admin_account.sql'
    & docker cp $seedSql "${container}:/tmp/seed.sql" | Out-Null

    $prevEAP = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    # Giá trị truyền TRẦN: create_admin_account.sql dùng dạng thay thế có nháy
    # của psql (`:'login'`), nên tự bọc nháy ở đây là bọc hai lần.
    & docker exec $container psql -q -U $dbuser -d $dbname `
        -v tenant=1 -v "login=$Login" -v "password=$Password" `
        -f /tmp/seed.sql 2>&1 | ForEach-Object { $_.ToString() } |
        Where-Object { $_ -match 'ERROR|INSERT|UPDATE' } | ForEach-Object { Write-Host "   $_" }
    $ErrorActionPreference = $prevEAP

    $n = & docker exec $container psql -qtA -U $dbuser -d $dbname -c `
        "SELECT count(*) FROM app_role_permissions arp JOIN app_roles r ON r.id=arp.role_id WHERE r.code='ADMIN';"
    Write-Host ""
    Write-Host "── Tài khoản quản trị: $Login / $Password   (vai trò ADMIN giữ $n quyền)"
    Write-Host "   Đây là DB cục bộ dùng xong thì vứt — đừng dùng mật khẩu này ở đâu khác."
}

function Stop-Db {
    & docker rm -f $container 2>$null | Out-Null
    Write-Host "── Đã xoá $container. Dữ liệu cục bộ mất theo — đúng ý định."
}

function Show-Status {
    if (Test-Running) {
        Write-Host "── ${container}: ĐANG CHẠY ở cổng $port"
        Invoke-Flyway 'info' | Where-Object { $_ -match 'Schema version|Database:' } | ForEach-Object { Write-Host "   $_" }
    } else {
        Write-Host "── ${container}: KHÔNG chạy. Dựng bằng: .\crm\tools\local_db.ps1 up"
    }
}

switch ($Action) {
    'up'     { Start-Db }
    'down'   { Stop-Db }
    'reset'  { Stop-Db; Start-Db }
    'status' { Show-Status }
    'seed'   { Initialize-Admin }
}
