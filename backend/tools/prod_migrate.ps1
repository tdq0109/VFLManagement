<#
    Chạy chuỗi migration lên database production.

    ════════════════════════════════════════════════════════════════
    MẶC ĐỊNH CHỈ XEM (`flyway info`). Phải thêm -Migrate mới ghi.
    ════════════════════════════════════════════════════════════════

        .\crm\tools\prod_migrate.ps1              # xem sẽ chạy gì, KHÔNG ghi
        .\crm\tools\prod_migrate.ps1 -Migrate     # chạy thật, có hỏi xác nhận

    Thứ tự bắt buộc:
        1. .\crm\tools\prod_preflight.ps1     (chỉ đọc)
        2. .\crm\tools\prod_dump.ps1          (backup — đường lùi duy nhất)
        3. .\crm\tools\prod_migrate.ps1       (xem)
        4. .\crm\tools\prod_migrate.ps1 -Migrate

    -Migrate từ chối chạy nếu không tìm thấy bản dump nào trong tools\dump\ tạo
    trong vòng 24 giờ. Không có backup thì không có đường lùi: V6 rewrite bảng
    customers, V9 UPDATE bảng contracts — không đảo ngược bằng DROP COLUMN được.

    Về kết nối: application.yml trỏ vào pooler Supabase ở PORT 5432, tức
    SESSION mode — giữ được advisory lock ở mức session nên Flyway chạy đúng.
    Chỉ port 6543 (transaction mode) mới làm mất lock giữa chừng. Muốn dùng
    kết nối trực tiếp thì truyền -DbHost / -DbUser (lưu ý direct host của
    Supabase thường chỉ có IPv6).

    Đã diễn tập trọn chuỗi trên bản sao production ngày 23/09 — xem
    docs/handoffs/PROD-V6-V10.md mục 2.
#>

param(
    [switch]$Migrate,
    [switch]$SkipBackupCheck,
    [string]$DbHost,
    [string]$DbUser
)

$ErrorActionPreference = 'Stop'

$repo      = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$cfg       = Join-Path $repo 'src\main\resources\application.yml'
$sqlDir    = Join-Path $repo 'src\main\resources\db\migration'
$dumpDir   = Join-Path $repo 'tools\dump'

if (-not (Test-Path $cfg))    { throw "Không thấy $cfg" }
if (-not (Test-Path $sqlDir)) { throw "Không thấy $sqlDir" }
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Không thấy docker. Mở Docker Desktop rồi chạy lại."
}

# ── Đọc kết nối ──────────────────────────────────────────────────────────
$lines = Get-Content $cfg
$start = ($lines | Select-String -Pattern '^\s{2}datasource:' | Select-Object -First 1).LineNumber
if (-not $start) { throw "Không thấy khối datasource trong $cfg" }
$block = $lines[($start)..([Math]::Min($start + 12, $lines.Count - 1))]

# application.yml ghi dạng ${BIEN:mặc_định}: lấy biến môi trường BIEN nếu có, không thì lấy mặc_định
# (cùng luật với Spring). Giá trị ghi trần vẫn dùng nguyên.
function Resolve-Placeholder([string]$v) {
    if ($v -match '^\$\{([A-Za-z0-9_]+)(?::(.*))?\}$') {
        $tuEnv = [Environment]::GetEnvironmentVariable($Matches[1])
        if ($tuEnv) { return $tuEnv }
        return $Matches[2]
    }
    return $v
}
function Get-Val([string]$key) {
    $m = $block | Select-String -Pattern "^\s*$key`:\s*(.+)$" | Select-Object -First 1
    if (-not $m) { return $null }
    return (Resolve-Placeholder $m.Matches[0].Groups[1].Value.Trim())
}

$url  = Get-Val 'url'
$user = Get-Val 'username'
$pass = Get-Val 'password'
if (-not $url -or -not $user -or -not $pass) { throw "Không đọc được kết nối từ $cfg" }

$noproto  = $url -replace '^jdbc:postgresql://', ''
$hostport = $noproto.Split('/')[0]
$dbhost   = $hostport.Split(':')[0]
$dbport   = if ($hostport.Contains(':')) { $hostport.Split(':')[1] } else { '5432' }
$dbname   = $noproto.Substring($noproto.IndexOf('/') + 1).Split('?')[0]

if ($DbHost) { $dbhost = $DbHost }
if ($DbUser) { $user   = $DbUser }

if ($dbport -eq '6543') {
    throw "Port 6543 là transaction pooler — Flyway mất advisory lock giữa chừng. Dùng 5432."
}

$jdbc = "jdbc:postgresql://$dbhost`:$dbport/$dbname`?sslmode=require"

Write-Host ""
Write-Host "── Đích:   $user@$dbhost`:$dbport/$dbname"
Write-Host "── SQL:    $sqlDir"
Write-Host "── Chế độ: $(if ($Migrate) { 'MIGRATE — SẼ GHI VÀO PRODUCTION' } else { 'info — chỉ xem, không ghi' })"
Write-Host ""

function Invoke-Flyway([string]$verb) {
    $prevEAP = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $out = & docker run --rm `
        -v "$($sqlDir)`:/flyway/sql" `
        flyway/flyway:10 `
        "-url=$jdbc" "-user=$user" "-password=$pass" `
        '-baselineOnMigrate=true' '-baselineVersion=0' `
        '-validateOnMigrate=true' '-outOfOrder=false' `
        '-cleanDisabled=true' '-table=flyway_schema_history' `
        $verb 2>&1 | ForEach-Object { $_.ToString() }
    $ErrorActionPreference = $prevEAP
    return $out
}

# ── Luôn xem trước ───────────────────────────────────────────────────────
Write-Host "═══ flyway info ═══"
$info = Invoke-Flyway 'info'
$info | ForEach-Object { Write-Host $_ }

if (-not $Migrate) {
    Write-Host ""
    Write-Host "── Chưa ghi gì. Kỳ vọng: các phiên bản 0.1 → 10 đều Pending."
    Write-Host "── Khớp rồi thì chạy lại với -Migrate."
    exit 0
}

# ── Bắt buộc có backup ───────────────────────────────────────────────────
if (-not $SkipBackupCheck) {
    $recent = @()
    if (Test-Path $dumpDir) {
        $recent = Get-ChildItem $dumpDir -Filter '*.dump' |
                  Where-Object { $_.LastWriteTime -gt (Get-Date).AddHours(-24) }
    }
    if (-not $recent) {
        Write-Host ""
        Write-Host "DỪNG: không thấy bản dump nào trong 24 giờ qua ở $dumpDir"
        Write-Host "      Chạy .\crm\tools\prod_dump.ps1 trước."
        Write-Host "      Đây là đường lùi DUY NHẤT: V6 rewrite customers, V9 UPDATE contracts."
        exit 1
    }
    $newest = $recent | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Write-Host ""
    Write-Host "── Backup: $($newest.Name)  ($([Math]::Round($newest.Length/1KB,1)) KB, $($newest.LastWriteTime))"
}

Write-Host ""
Write-Host "Sắp GHI vào production: $dbhost/$dbname"
$answer = Read-Host "Gõ MIGRATE để xác nhận"
if ($answer -ne 'MIGRATE') { Write-Host "Đã huỷ, không ghi gì."; exit 1 }

Write-Host ""
Write-Host "═══ flyway migrate ═══"
$res = Invoke-Flyway 'migrate'
$res | ForEach-Object { Write-Host $_ }

Write-Host ""
Write-Host "═══ flyway info (sau khi chạy) ═══"
Invoke-Flyway 'info' | ForEach-Object { Write-Host $_ }

Write-Host ""
Write-Host "── Còn lại, theo docs/handoffs/PROD-V6-V10.md:"
Write-Host "   · bước 4: kiểm bảng mới + mã ACCOUNT_* có mặt"
Write-Host "   · bước 5: hai view khoảng hở (diễn tập cho thấy cả hai rỗng → VALIDATE được ngay)"
Write-Host "   · bước 6: bật lại ddl-auto=validate, deploy backend"
Write-Host "   · mục 5: cấp ACCOUNT_* cho vai trò quản trị — màn Tài khoản chưa hiện nếu bỏ qua"
