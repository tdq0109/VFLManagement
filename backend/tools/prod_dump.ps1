<#
    Dump schema `public` của production ra file.

    ════════════════════════════════════════════════════════════════
    CHỈ ĐỌC. pg_dump không sửa gì trên database nguồn.
    ════════════════════════════════════════════════════════════════

        .\crm\tools\prod_dump.ps1

    File này phục vụ HAI việc, và cả hai đều bắt buộc trước khi migrate:

      1. BẢN SAO để diễn tập — chạy thử trọn chuỗi V0.1 → V10 trên container
         cục bộ, xem nó thật sự làm gì trước khi đụng vào production.
      2. BACKUP — đường lùi duy nhất nếu migration hỏng giữa chừng.

    Chỉ lấy schema `public`: Supabase còn các schema riêng của nền tảng
    (auth, storage, realtime…) mà ứng dụng không sở hữu và không restore lại
    được ở máy khác. --no-owner --no-acl để restore vào container cục bộ không
    vướng role không tồn tại.

    Cần: Docker Desktop đang chạy.
#>

$ErrorActionPreference = 'Stop'

$repo = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$cfg  = Join-Path $repo 'src\main\resources\application.yml'
if (-not (Test-Path $cfg)) { throw "Không thấy $cfg" }

$outDir = Join-Path $repo 'tools\dump'
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
$stamp = Get-Date -Format 'yyyy-MM-dd-HHmm'
$name  = "prod-public-$stamp.dump"

# ── Đọc khối datasource đầu tiên (profile mặc định = production) ──────────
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

Write-Host "── Nguồn: $user@$dbhost`:$dbport/$dbname (schema public)"
Write-Host "── Đích:  $outDir\$name"
Write-Host "── Chỉ đọc. pg_dump không sửa gì trên nguồn."
Write-Host ""

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Host "KHÔNG tìm thấy docker. Mở Docker Desktop rồi chạy lại."
    exit 1
}

# postgres:17 chứ không phải 16: pg_dump từ chối dump một server MỚI HƠN chính
# nó. pg_dump mới hơn server thì luôn chạy được, nên 17 phủ được 15/16/17.
# Chuyển hướng trong container: PowerShell 5.1 biến stderr của native command
# thành ErrorRecord và sẽ giết script giữa chừng.
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = 'Continue'

$inner = "pg_dump -h $dbhost -p $dbport -U $user -d $dbname " +
         "-n public --no-owner --no-acl --format=custom " +
         "--file=/out/$name > /out/dump.log 2>&1; echo `$? > /out/dump.rc"

& docker run --rm `
    -e "PGPASSWORD=$pass" -e 'PGSSLMODE=require' `
    -v "$($outDir)`:/out" `
    postgres:17 sh -c $inner | Out-Null

$ErrorActionPreference = $prevEAP

$rcFile = Join-Path $outDir 'dump.rc'
$rc = if (Test-Path $rcFile) { (Get-Content $rcFile -Raw).Trim() } else { 'khong ro' }
$logFile = Join-Path $outDir 'dump.log'
if (Test-Path $logFile) {
    $log = Get-Content $logFile
    if ($log) { $log | ForEach-Object { Write-Host $_ } }
}

$dumpPath = Join-Path $outDir $name
if ($rc -eq '0' -and (Test-Path $dumpPath)) {
    $kb = [Math]::Round((Get-Item $dumpPath).Length / 1KB, 1)
    Write-Host ""
    Write-Host "── XONG: $dumpPath ($kb KB)"
    Write-Host "── Gửi đường dẫn này lại để diễn tập chuỗi migration trên bản sao."
} else {
    Write-Host ""
    Write-Host "── pg_dump KHÔNG thành công (rc=$rc). Đọc $logFile."
    exit 1
}

Remove-Item $rcFile -ErrorAction SilentlyContinue
