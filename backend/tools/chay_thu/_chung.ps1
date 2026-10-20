# =============================================================================
# Hàm dùng chung cho các script trong VLF_CRM_Backend\tools\chay_thu (15/10/2026).
# Không chạy file này trực tiếp — các script khác nạp nó bằng: . "$PSScriptRoot\_chung.ps1"
#
# Kết nối Supabase:
#   - Nếu máy đã đặt biến môi trường CRM_DB_URL / CRM_DB_USERNAME / CRM_DB_PASSWORD (cách
#     backend gốc đọc) thì dùng luôn.
#   - Nếu chưa, script hỏi: host pooler, user, mật khẩu (gõ ẩn, không ghi ra file nào).
#   psql / pg_dump / flyway chạy trong Docker (postgres:17, flyway/flyway:10), không cần cài gì.
# =============================================================================

[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

$script:BeGoc    = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)   # ...\VLF_CRM_Backend
$script:GocVfl   = Split-Path -Parent $script:BeGoc                         # E:\VFL Alpha Management
$script:FeGoc    = Join-Path $script:GocVfl 'CRM-VFL'
$script:NhanhMoi = 'hop-nhat-vfl-test'

function Mo-Log([string]$ten) {
    $dir = Join-Path $PSScriptRoot 'log'
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $script:LogDir = $dir
    $script:TomTat = Join-Path $dir "$ten`_00_tom_tat.txt"
    "$ten — chạy lúc $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')" | Out-File -Encoding utf8 $script:TomTat
}

function Ghi([string]$dong) {
    Write-Host $dong
    if ($script:TomTat) { Add-Content -Path $script:TomTat -Value $dong -Encoding utf8 }
}

function Dung([string]$lyDo) {
    Ghi ''
    Ghi "DỪNG: $lyDo"
    Ghi "Log: $script:LogDir"
    exit 1
}

function Kiem-Docker {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { Dung 'Không thấy docker. Mở Docker Desktop rồi chạy lại.' }
    $eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    & docker info *> $null
    $ma = $LASTEXITCODE
    $ErrorActionPreference = $eap
    if ($ma -ne 0) { Dung 'Docker Desktop chưa chạy. Mở Docker Desktop, đợi biểu tượng xanh rồi chạy lại.' }
}

# ---- Kết nối Supabase --------------------------------------------------------
function Lay-KetNoi {
    $kn = [ordered]@{ Host = ''; Port = '5432'; Db = 'postgres'; User = ''; Pass = '' }
    $url = $env:CRM_DB_URL
    if ($url -and $url -match 'supabase') {
        $bo = $url -replace '^jdbc:postgresql://', ''
        $hp = $bo.Split('/')[0]
        $kn.Host = $hp.Split(':')[0]
        if ($hp.Contains(':')) { $kn.Port = $hp.Split(':')[1] }
        $kn.Db = $bo.Substring($bo.IndexOf('/') + 1).Split('?')[0]
        $kn.User = $env:CRM_DB_USERNAME
        $kn.Pass = $env:CRM_DB_PASSWORD
        Ghi "Dùng biến môi trường CRM_DB_URL: $($kn.User)@$($kn.Host):$($kn.Port)/$($kn.Db)"
    } else {
        Write-Host ''
        Write-Host 'Nhập kết nối Supabase (Supabase Dashboard -> Connect -> Session pooler). Enter = giữ giá trị trong ngoặc.'
        $h = Read-Host 'Host [aws-0-ap-southeast-1.pooler.supabase.com]'
        if (-not $h) { $h = 'aws-0-ap-southeast-1.pooler.supabase.com' }
        $u = Read-Host 'User [postgres.qiqmbijuyrsxcxotfvmi]'
        if (-not $u) { $u = 'postgres.qiqmbijuyrsxcxotfvmi' }
        $kn.Host = $h; $kn.User = $u
    }
    if ($kn.Port -eq '6543') { Dung 'Cổng 6543 là transaction pooler. Dùng cổng 5432 (Session pooler).' }
    if (-not $kn.Pass) {
        $s = Read-Host 'Mật khẩu database (gõ ẩn)' -AsSecureString
        $kn.Pass = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
    }
    if (-not $kn.Pass) { Dung 'Chưa có mật khẩu database.' }
    return $kn
}

# Chạy psql trong Docker. $thuMuc được gắn vào /work (đọc file .sql, file kế hoạch).
# $thamSo: tham số psql (-v ten=giatri, -f /work/x.sql…). $envThem: biến môi trường thêm cho container.
function Chay-Psql($kn, [string]$thuMuc, [string[]]$thamSo, [string]$logFile, $envThem) {
    $eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $env:PGPASSWORD = $kn.Pass
    $dsEnv = @('-e', 'PGPASSWORD', '-e', 'PGSSLMODE=require', '-e', 'PGCLIENTENCODING=UTF8')
    if ($envThem) { foreach ($k in $envThem.Keys) { Set-Item -Path "env:$k" -Value $envThem[$k]; $dsEnv += @('-e', $k) } }
    $lenh = @('run', '--rm', '-i') + $dsEnv + @('-v', "$($thuMuc):/work", 'postgres:17',
              'psql', '-X', '-h', $kn.Host, '-p', $kn.Port, '-U', $kn.User, '-d', $kn.Db,
              '-v', 'ON_ERROR_STOP=1', '-P', 'pager=off') + $thamSo
    & docker @lenh 2>&1 | ForEach-Object { $_.ToString() } | Out-File -Encoding utf8 $logFile
    $ma = $LASTEXITCODE
    Remove-Item env:PGPASSWORD -ErrorAction SilentlyContinue
    if ($envThem) { foreach ($k in $envThem.Keys) { Remove-Item "env:$k" -ErrorAction SilentlyContinue } }
    $ErrorActionPreference = $eap
    return $ma
}

# Hỏi 1 câu nhanh, trả về dòng kết quả (-At). Dùng để kiểm đích kết nối.
function Hoi-Db($kn, [string]$sql) {
    $tmp = Join-Path $script:LogDir '_hoi.log'
    $ma = Chay-Psql $kn $script:LogDir @('-At', '-c', $sql) $tmp $null
    $kq = Get-Content $tmp -Encoding utf8
    Remove-Item $tmp -ErrorAction SilentlyContinue
    if ($ma -ne 0) { Ghi ($kq -join "`n"); Dung 'Không kết nối / truy vấn được database.' }
    return $kq
}

# In thông tin đích và bắt người dùng xác nhận đúng DB trước khi ghi.
function Xac-Nhan-Dich($kn) {
    $kq = Hoi-Db $kn "SELECT current_database() || ' | flyway V' || coalesce((SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1),'?') || ' | ' || (SELECT count(*) FROM branches) || ' CLB | ' || (SELECT count(*) FROM leads) || ' lead | ' || (SELECT count(*) FROM users) || ' tài khoản'"
    Ghi "Đích: $($kn.User)@$($kn.Host) -> $kq"
    return $kq
}

function Ban-Sao-Luu-Moi {
    $dir = Join-Path $script:BeGoc 'tools\dump'
    if (-not (Test-Path $dir)) { return $null }
    return Get-ChildItem $dir -Filter 'supabase-*.dump' |
           Where-Object { $_.LastWriteTime -gt (Get-Date).AddHours(-24) -and $_.Length -gt 10KB } |
           Sort-Object LastWriteTime -Descending | Select-Object -First 1
}

function Bat-Buoc-Sao-Luu {
    $f = Ban-Sao-Luu-Moi
    if (-not $f) { Dung 'Chưa có bản sao lưu Supabase trong 24 giờ qua (VLF_CRM_Backend\tools\dump\supabase-*.dump). Chạy 2_SAO_LUU_SUPABASE.cmd trước.' }
    Ghi "Sao lưu gần nhất: $($f.Name) ($([Math]::Round($f.Length/1KB,1)) KB, $($f.LastWriteTime))"
}

function Hoi-Xac-Nhan([string]$tu, [string]$cau) {
    Write-Host ''
    $tl = Read-Host "$cau Gõ $tu để tiếp tục (gõ khác = huỷ)"
    if ($tl -cne $tu) { Ghi 'Đã huỷ, không ghi gì.'; exit 1 }
}
