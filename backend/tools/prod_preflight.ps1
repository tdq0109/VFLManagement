<#
    Chạy tools/preflight_v6_v10.sql lên database production.

    ════════════════════════════════════════════════════════════════
    CHỈ ĐỌC. Script này không chạy migration và không sửa gì.
    ════════════════════════════════════════════════════════════════

        .\crm\tools\prod_preflight.ps1

    Kết quả in ra màn hình VÀ ghi vào crm\tools\preflight.txt bằng UTF-8.
    Đừng dùng `> file.txt` của PowerShell: nó ghi UTF-16 và làm nát tiếng Việt.

    Thông tin kết nối đọc thẳng từ src/main/resources/application.yml nên không
    ai phải gõ mật khẩu ra dòng lệnh. Mật khẩu KHÔNG được in ra.

    Cần: Docker Desktop đang chạy (dùng image postgres:16 làm psql client),
    hoặc psql cài sẵn trong PATH.
#>

$ErrorActionPreference = 'Stop'

$repo    = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$cfg     = Join-Path $repo 'src\main\resources\application.yml'
$sqlDir  = Join-Path $repo 'tools'
$sqlName = 'preflight_v6_v10.sql'
$outFile = Join-Path $sqlDir 'preflight.txt'

if (-not (Test-Path $cfg))                        { throw "Không thấy $cfg" }
if (-not (Test-Path (Join-Path $sqlDir $sqlName))) { throw "Không thấy $sqlName" }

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

# jdbc:postgresql://HOST:PORT/DB?params
$noproto  = $url -replace '^jdbc:postgresql://', ''
$hostport = $noproto.Split('/')[0]
$dbhost   = $hostport.Split(':')[0]
$dbport   = if ($hostport.Contains(':')) { $hostport.Split(':')[1] } else { '5432' }
$dbname   = $noproto.Substring($noproto.IndexOf('/') + 1).Split('?')[0]

$head = @()
$head += "── Đích: $user@$dbhost`:$dbport/$dbname"
$head += "── Chỉ đọc. Không có lệnh ghi nào trong $sqlName."
$head += ""
if ($dbhost -like '*pooler*') {
    $head += "LƯU Ý: đây là connection pooler của Supabase."
    $head += "       Preflight qua pooler không sao, nhưng KHI CHẠY FLYWAY phải dùng kết nối"
    $head += "       TRỰC TIẾP (db.<project-ref>.supabase.co:5432). Flyway giữ advisory lock ở"
    $head += "       mức SESSION; qua pooler chế độ transaction thì lock đó mất giữa chừng."
    $head += ""
}
$head | ForEach-Object { Write-Host $_ }

# ── Chọn client ──────────────────────────────────────────────────────────
$psqlLocal = Get-Command psql   -ErrorAction SilentlyContinue
$dockerCmd = Get-Command docker -ErrorAction SilentlyContinue

# psql ghi NOTICE ra STDERR. PowerShell 5.1 bọc mỗi dòng stderr của native command
# thành ErrorRecord, nên với $ErrorActionPreference='Stop' script chết ngay dòng
# NOTICE đầu tiên — đúng thứ đã xảy ra ở lần chạy trước. Hạ xuống 'Continue' quanh
# lời gọi, và với Docker thì chuyển hướng NGAY TRONG container để stderr không bao
# giờ chạm tới PowerShell.
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = 'Continue'

$rawName = 'preflight.raw.txt'
$output  = $null

if ($psqlLocal) {
    Write-Host "── Dùng psql cài sẵn."
    $env:PGPASSWORD = $pass
    $env:PGSSLMODE  = 'require'
    $output = & psql -h $dbhost -p $dbport -U $user -d $dbname `
                     -f (Join-Path $sqlDir $sqlName) 2>&1 |
              ForEach-Object { $_.ToString() }
    Remove-Item Env:\PGPASSWORD -ErrorAction SilentlyContinue
}
elseif ($dockerCmd) {
    Write-Host "── Dùng postgres:16 trong Docker làm psql client."
    # Mount thư mục thay vì pipe qua stdin: PowerShell 5.1 pipe làm hỏng UTF-8.
    $inner = "psql -h $dbhost -p $dbport -U $user -d $dbname -f /sql/$sqlName > /sql/$rawName 2>&1"
    & docker run --rm `
        -e "PGPASSWORD=$pass" -e 'PGSSLMODE=require' `
        -v "$($sqlDir)`:/sql" `
        postgres:16 sh -c $inner | Out-Null
    $rawPath = Join-Path $sqlDir $rawName
    if (Test-Path $rawPath) {
        $output = Get-Content $rawPath -Encoding UTF8
        Remove-Item $rawPath -ErrorAction SilentlyContinue
    } else {
        $output = @("Không nhận được output nào từ container.")
    }
}
else {
    Write-Host ""
    Write-Host "KHÔNG tìm thấy psql lẫn docker trong PATH."
    Write-Host "Mở Docker Desktop rồi chạy lại, hoặc cài PostgreSQL client."
    exit 1
}

$ErrorActionPreference = $prevEAP

$clean = $output | ForEach-Object {
    ($_ -replace '^psql:[^:]*:[0-9]*: ', '') -replace '^NOTICE:  ', ''
}
$clean | ForEach-Object { Write-Host $_ }

($head + $clean) | Out-File -FilePath $outFile -Encoding utf8
Write-Host ""
Write-Host "── Đã ghi: $outFile (UTF-8)"
