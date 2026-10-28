<#
    Kéo dữ liệu Supabase (schema `public`) về máy để test trên dữ liệu thật.

        .\crm\tools\supabase_pull.ps1

    CHỈ ĐỌC trên Supabase: pg_dump không sửa gì ở nguồn.

    Kết nối lấy từ biến môi trường nếu đã đặt, không thì hỏi (mật khẩu nhập ẩn,
    không ghi ra file, không lưu vào lịch sử lệnh):

        SUPA_HOST   mặc định aws-0-ap-southeast-1.pooler.supabase.com
        SUPA_PORT   mặc định 5432 (session pooler — ĐỪNG dùng 6543)
        SUPA_USER   postgres.<project-ref>   (Dashboard → Connect → Session pooler)
        SUPA_DB     mặc định postgres
        SUPA_PASSWORD

    Kết quả: crm\tools\dump\supabase-public-<thời điểm>.dump (thư mục dump/ đã
    nằm trong .gitignore — file chứa dữ liệu khách thật, KHÔNG commit, KHÔNG gửi đi).

    Cần: Docker Desktop đang chạy.
#>

$ErrorActionPreference = 'Stop'

$repo   = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$outDir = Join-Path $repo 'tools\dump'
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
$name = "supabase-public-$(Get-Date -Format 'yyyy-MM-dd-HHmm').dump"

function Get-Or-Ask([string]$envName, [string]$prompt, [string]$default) {
    $v = [Environment]::GetEnvironmentVariable($envName)
    if ($v) { return $v }
    $label = if ($default) { "$prompt [$default]" } else { $prompt }
    $v = Read-Host $label
    if (-not $v) { $v = $default }
    if (-not $v) { throw "Thiếu $envName." }
    return $v
}

$dbhost = Get-Or-Ask 'SUPA_HOST' 'Host (session pooler)' 'aws-0-ap-southeast-1.pooler.supabase.com'
$dbport = Get-Or-Ask 'SUPA_PORT' 'Port' '5432'
$dbuser = Get-Or-Ask 'SUPA_USER' 'User (postgres.<project-ref>)' ''
$dbname = Get-Or-Ask 'SUPA_DB'   'Database' 'postgres'

$pass = $env:SUPA_PASSWORD
if (-not $pass) {
    $sec  = Read-Host 'Mật khẩu' -AsSecureString
    $pass = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
}

Write-Host ""
Write-Host "── Nguồn: $dbuser@$dbhost`:$dbport/$dbname (schema public, chỉ đọc)"
Write-Host "── Đích:  $outDir\$name"
Write-Host ""

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Không thấy docker. Mở Docker Desktop rồi chạy lại."
}

# postgres:17: pg_dump từ chối dump server MỚI HƠN chính nó; 17 phủ được 15/16/17.
# Mật khẩu đi vào container qua biến môi trường của tiến trình, không nằm trên dòng lệnh.
$env:PGPASSWORD = $pass
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$inner = "pg_dump -h $dbhost -p $dbport -U $dbuser -d $dbname " +
         "-n public --no-owner --no-acl --format=custom " +
         "--file=/out/$name > /out/dump.log 2>&1; echo `$? > /out/dump.rc"
& docker run --rm -e PGPASSWORD -e 'PGSSLMODE=require' -v "$($outDir)`:/out" `
    postgres:17 sh -c $inner | Out-Null
$ErrorActionPreference = $prevEAP
Remove-Item Env:\PGPASSWORD -ErrorAction SilentlyContinue
$pass = $null

$rcFile  = Join-Path $outDir 'dump.rc'
$logFile = Join-Path $outDir 'dump.log'
$rc = if (Test-Path $rcFile) { (Get-Content $rcFile -Raw).Trim() } else { 'khong ro' }
if (Test-Path $logFile) { Get-Content $logFile | ForEach-Object { Write-Host $_ } }
Remove-Item $rcFile -ErrorAction SilentlyContinue

$dumpPath = Join-Path $outDir $name
if ($rc -eq '0' -and (Test-Path $dumpPath)) {
    $mb = [Math]::Round((Get-Item $dumpPath).Length / 1MB, 2)
    Write-Host ""
    Write-Host "── XONG: $dumpPath ($mb MB)"
} else {
    Write-Host ""
    Write-Host "── pg_dump KHÔNG thành công (rc=$rc). Xem $logFile."
    exit 1
}
