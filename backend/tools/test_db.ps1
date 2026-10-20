<#
    DB TEST cục bộ — bản sao Supabase, dùng để thử mọi thay đổi TRƯỚC khi đẩy lên Supabase.

        .\tools\test_db.ps1 up        # dựng (lần đầu nạp bản sao Supabase), hoặc bật lại nếu đang tắt
        .\tools\test_db.ps1 status    # đang chạy không, Flyway đang ở version nào, có migration chờ không
        .\tools\test_db.ps1 migrate   # chạy các migration MỚI trong repo lên DB test
        .\tools\test_db.ps1 stop      # tắt (giữ dữ liệu)
        .\tools\test_db.ps1 reset     # xoá sạch rồi nạp lại bản sao mới nhất trong tools\dump\
        .\tools\test_db.ps1 psql      # mở psql vào DB test

    Kết nối (DBeaver / backend):
        Host localhost   Port 55434   Database vfl_crm_test   User postgres   Password vfl_test_pw
        Backend:  CRM_DB_URL=jdbc:postgresql://localhost:55434/vfl_crm_test
                  CRM_DB_USERNAME=postgres  CRM_DB_PASSWORD=vfl_test_pw

    Cổng: 55432 = DB của bộ integration test, 55433 = crm-local-db (local_db.ps1), 55434 = DB test này.

    Khác crm-local-db: DB này GIỮ dữ liệu qua các lần bật/tắt (docker volume crm-test-db-data)
    và chứa DỮ LIỆU THẬT chép từ Supabase — chỉ dùng trên máy này, không chia sẻ ra ngoài.

    Bản sao nạp vào lấy file MỚI NHẤT trong tools\dump\ (thư mục này nằm trong .gitignore):
        supabase_snapshot_*.sql   (bản Claude xuất, có đủ quyền/RLS/role như Supabase)
        supabase-public-*.dump    (bản từ tools\supabase_pull.ps1, nạp bằng pg_restore)

    Quy trình đưa một thay đổi DB lên:
        1. Viết migration mới trong src\main\resources\db\migration
        2. .\tools\test_db.ps1 migrate        → chạy trên DB test
        3. Chạy backend trỏ vào DB test, thử các màn liên quan
        4. Ổn hết mới đẩy lên Supabase: tools\prod_preflight.ps1 → prod_dump.ps1 → prod_migrate.ps1 -Migrate
        Có lỗi ở bước 2–3: sửa migration, .\tools\test_db.ps1 reset, làm lại từ bước 2.
#>

param(
    [Parameter(Position = 0)]
    [ValidateSet('up', 'status', 'migrate', 'stop', 'reset', 'psql')]
    [string]$Action = 'status'
)

$ErrorActionPreference = 'Stop'

$repo      = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$sqlDir    = Join-Path $repo 'src\main\resources\db\migration'
$dumpDir   = Join-Path $repo 'tools\dump'
$initSql   = Join-Path $repo 'tools\test_db\00_init.sql'
$container = 'crm-test-db'
$volume    = 'crm-test-db-data'
# 17-alpine, KHÔNG dùng 'postgres:17' (Debian trixie): trixie tách tên múi giờ cũ (Asia/Saigon)
# sang gói tzdata-legacy, mà JVM trên Windows gửi đúng 'Asia/Saigon' khi kết nối → "FATAL: invalid value
# for parameter TimeZone" ở cả DBeaver lẫn backend. Bản alpine còn đủ tên cũ (đã thử 04/10/2026).
# Lưu ý: alpine (musl) sắp xếp chữ theo mã ký tự, Supabase (glibc en_US) theo từ điển → ORDER BY tên có thể lệch thứ tự.
$image     = 'postgres:17-alpine'
$port      = 55434
$dbname    = 'vfl_crm_test'
$dbuser    = 'postgres'
$dbpass    = 'vfl_test_pw'
$jdbc      = "jdbc:postgresql://host.docker.internal:$port/$dbname"

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Không thấy docker. Mở Docker Desktop rồi chạy lại."
}

function Invoke-Quiet([scriptblock]$cmd) {
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $out = & $cmd 2>&1 | ForEach-Object { $_.ToString() }
    $ErrorActionPreference = $prev
    return $out
}

function Test-Exists  { (Invoke-Quiet { docker ps -a --format '{{.Names}}' }) -contains $container }
function Test-Running { (Invoke-Quiet { docker ps --format '{{.Names}}' }) -contains $container }

function Invoke-Psql([string]$sql) {
    Invoke-Quiet { docker exec $container psql -qtA -U $dbuser -d $dbname -c $sql }
}

function Wait-Ready {
    foreach ($i in 1..60) {
        Invoke-Quiet { docker exec $container pg_isready -U $dbuser -d $dbname } | Out-Null
        if ($LASTEXITCODE -eq 0) {
            # pg_isready báo sẵn sàng cả lúc entrypoint còn đang khởi tạo — thử truy vấn thật
            $r = Invoke-Psql 'select 1'
            if ($r -contains '1') { return }
        }
        Start-Sleep -Milliseconds 500
    }
    throw "Postgres không sẵn sàng sau 30 giây. Xem: docker logs $container"
}

function Invoke-Flyway([string]$verb) {
    Invoke-Quiet {
        docker run --rm -v "$($sqlDir)`:/flyway/sql" flyway/flyway:11 `
            "-url=$jdbc" "-user=$dbuser" "-password=$dbpass" `
            '-locations=filesystem:/flyway/sql' '-table=flyway_schema_history' `
            $verb
    }
}

function Get-Snapshot {
    if (-not (Test-Path $dumpDir)) { return $null }
    Get-ChildItem $dumpDir -File |
        Where-Object { $_.Name -like 'supabase_snapshot_*.sql' -or $_.Name -like 'supabase-public-*.dump' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
}

function Import-Snapshot {
    $snap = Get-Snapshot
    if (-not $snap) { throw "Không có bản sao nào trong $dumpDir (supabase_snapshot_*.sql hoặc supabase-public-*.dump)." }
    Write-Host "── Nạp bản sao: $($snap.Name)"

    Invoke-Quiet { docker cp $initSql "${container}:/tmp/00_init.sql" } | Out-Null
    $o = Invoke-Quiet { docker exec $container psql -q -v ON_ERROR_STOP=1 -U $dbuser -d $dbname -f /tmp/00_init.sql }
    if ($LASTEXITCODE -ne 0) { $o | Write-Host; throw "00_init.sql lỗi." }

    Invoke-Quiet { docker cp $snap.FullName "${container}:/tmp/snapshot" } | Out-Null
    if ($snap.Extension -eq '.sql') {
        $o = Invoke-Quiet { docker exec $container psql -q -v ON_ERROR_STOP=1 -U $dbuser -d $dbname -f /tmp/snapshot }
    } else {
        $o = Invoke-Quiet { docker exec $container pg_restore --no-owner --no-acl -U $dbuser -d $dbname /tmp/snapshot }
    }
    if ($LASTEXITCODE -ne 0) {
        $o | Where-Object { $_ -match 'ERROR|error' } | Select-Object -First 10 | ForEach-Object { Write-Host "   $_" }
        throw "Nạp bản sao lỗi. DB test đang dở dang — chạy: .\tools\test_db.ps1 reset"
    }
    Invoke-Quiet { docker exec $container rm -f /tmp/snapshot /tmp/00_init.sql } | Out-Null
}

function Show-Summary {
    $v = Invoke-Psql "select coalesce(max(version::text) filter (where success),'(chưa có)') || ' (' || count(*) || ' dòng lịch sử)' from public.flyway_schema_history"
    $n = Invoke-Psql "select count(*) from information_schema.tables where table_schema='public' and table_type='BASE TABLE'"
    $r = Invoke-Psql "select (select count(*) from public.customers)||' khách, '||(select count(*) from public.leads)||' lead, '||(select count(*) from public.users)||' tài khoản'"
    Write-Host "   Flyway: version $v"
    Write-Host "   Bảng:   $n    Dữ liệu: $r"
}

function Start-TestDb {
    if (Test-Running) {
        Write-Host "── $container đang chạy ở cổng $port."
    } elseif (Test-Exists) {
        Write-Host "── Bật lại $container…"
        Invoke-Quiet { docker start $container } | Out-Null
        Wait-Ready
    } else {
        Write-Host "── Dựng $container ($image) ở cổng $port…"
        $o = Invoke-Quiet {
            docker run -d --name $container -p "$port`:5432" `
                -e "POSTGRES_USER=$dbuser" -e "POSTGRES_PASSWORD=$dbpass" -e "POSTGRES_DB=$dbname" `
                -e 'TZ=Asia/Ho_Chi_Minh' -v "$volume`:/var/lib/postgresql/data" $image
        }
        if ($LASTEXITCODE -ne 0) { $o | Write-Host; throw "docker run lỗi (cổng $port đang bị chiếm?)." }
        Wait-Ready
    }

    $has = Invoke-Psql "select to_regclass('public.flyway_schema_history') is not null"
    if ($has -notcontains 't') { Import-Snapshot }

    Write-Host "── Sẵn sàng: localhost:$port / $dbname  (user $dbuser / $dbpass)"
    Show-Summary
}

switch ($Action) {
    'up'     { Start-TestDb }
    'status' {
        if (-not (Test-Running)) { Write-Host "── ${container}: KHÔNG chạy. Bật bằng: .\tools\test_db.ps1 up"; break }
        Write-Host "── ${container}: ĐANG CHẠY ở cổng $port"
        Show-Summary
        Write-Host "── Flyway info (so với migration trong repo):"
        Invoke-Flyway 'info' | Where-Object { $_ -match '^\|' -or $_ -match 'ERROR|Validate|checksum|Pending' } | ForEach-Object { Write-Host "   $_" }
    }
    'migrate' {
        if (-not (Test-Running)) { throw "DB test chưa chạy. Chạy: .\tools\test_db.ps1 up" }
        Write-Host "── Chạy migration mới lên DB TEST (không đụng Supabase)…"
        $out = Invoke-Flyway 'migrate'
        $out | Where-Object { $_ -match 'Migrating|Successfully|up to date|ERROR|WARNING|checksum' } | ForEach-Object { Write-Host "   $_" }
        if ($LASTEXITCODE -ne 0) { throw "Migration lỗi trên DB test — sửa file rồi: .\tools\test_db.ps1 reset; .\tools\test_db.ps1 migrate" }
        Show-Summary
    }
    'stop'   { Invoke-Quiet { docker stop $container } | Out-Null; Write-Host "── Đã tắt $container (dữ liệu còn trong volume $volume)." }
    'reset'  {
        Invoke-Quiet { docker rm -f $container } | Out-Null
        Invoke-Quiet { docker volume rm $volume } | Out-Null
        Write-Host "── Đã xoá $container và dữ liệu test. Dựng lại từ bản sao…"
        Start-TestDb
    }
    'psql'   { docker exec -it $container psql -U $dbuser -d $dbname }
}
