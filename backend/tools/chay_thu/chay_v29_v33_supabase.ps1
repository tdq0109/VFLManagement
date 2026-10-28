# =============================================================================
# Việc 7 (16/10): đưa Supabase từ V28 lên V33 + cấp quyền SRS + luật Lịch PT mặc định QĐ12.
#
#   Chạy:  bấm đúp 4_V29_V33_SUPABASE.cmd   (SAU 1_BUILD_BE_FE và 2_SAO_LUU)
#
#   1. Kiểm repo BE có đủ V29…V33.
#   2. flyway info (chỉ xem) — kỳ vọng 29, 30, 31, 32, 33 ở trạng thái Pending.
#   3. Bắt buộc có bản sao lưu trong 24 giờ; hỏi xác nhận (gõ MIGRATE).
#   4. flyway migrate -target=33 (Flyway ghi flyway_schema_history, checksum khớp file trong repo).
#        V29 bảng luật Lịch PT · V30 66 mã quyền SRS (chỉ danh mục) · V31 Lead 9 giai đoạn
#        (chuyển lead cũ, mỗi lead một dòng lịch sử) · V32 hồ sơ khách SRS · V33 Lead Bán thêm +
#        chống trùng theo nhu cầu.
#   5. tools\srs_vai_tro_quyen.sql cho tenant: 6 vai trò mới + cấp quyền (chỉ THÊM, không xoá).
#   6. Luật Lịch PT mặc định theo QĐ12: xác nhận ngay, check-in 30', ân hạn 15', đổi lịch 6 giờ.
#   7. In bảng kiểm.
# Đã chạy thử trọn chuỗi trên DB dựng lại từ V0→V28 (sandbox) và trên DB test (bản chép Supabase
# 04/10) ngày 15/10.
#
# Hoàn tác: restore bản sao lưu (xem đầu sao_luu_supabase.ps1). V31 đổi giá trị stage của lead cũ
# nên không có lệnh "đảo" đơn giản — đó là lý do bắt buộc sao lưu.
# =============================================================================
param([int]$Tenant = 1)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\_chung.ps1"
Mo-Log 'v29_v33'
Kiem-Docker

# ---- 1. Repo gốc ---------------------------------------------------------------
$migDir = Join-Path $BeGoc 'src\main\resources\db\migration'
$eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
$nhanh = (& git -C $BeGoc rev-parse --abbrev-ref HEAD 2>$null) -join ''
$ErrorActionPreference = $eap
foreach ($v in 29..33) {
    if (-not (Get-ChildItem $migDir -Filter "V$($v)__*.sql")) { Dung "Thiếu V$v trong $migDir" }
}
$srsSql = Join-Path $BeGoc 'tools\srs_vai_tro_quyen.sql'
if (-not (Test-Path $srsSql)) { Dung "Thiếu $srsSql." }
Ghi "Repo BE: nhánh $nhanh, có V29…V33."

$kn = Lay-KetNoi
Xac-Nhan-Dich $kn | Out-Null

function Chay-Flyway([string]$lenh, [string[]]$them, [string]$log) {
    $eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $env:FLYWAY_URL = "jdbc:postgresql://$($kn.Host):$($kn.Port)/$($kn.Db)?sslmode=require"
    $env:FLYWAY_USER = $kn.User
    $env:FLYWAY_PASSWORD = $kn.Pass
    $ts = @('run', '--rm', '-e', 'FLYWAY_URL', '-e', 'FLYWAY_USER', '-e', 'FLYWAY_PASSWORD',
            '-v', "$($migDir):/flyway/sql", 'flyway/flyway:10',
            '-baselineOnMigrate=true', '-baselineVersion=0', '-validateOnMigrate=true', '-outOfOrder=false',
            '-cleanDisabled=true', '-table=flyway_schema_history') + $them + @($lenh)
    & docker @ts 2>&1 | ForEach-Object { $_.ToString() } | Out-File -Encoding utf8 $log
    $ma = $LASTEXITCODE
    Remove-Item env:FLYWAY_PASSWORD, env:FLYWAY_USER, env:FLYWAY_URL -ErrorAction SilentlyContinue
    $ErrorActionPreference = $eap
    return $ma
}

# ---- 2. Xem trước ---------------------------------------------------------------
Ghi ''
Ghi '=== flyway info (chỉ xem)'
$log = Join-Path $LogDir 'v29_v33_01_info.log'
$ma = Chay-Flyway 'info' @() $log
Get-Content $log -Encoding utf8 | Where-Object { $_ -match '\|' } | Select-Object -Last 12 | ForEach-Object { Ghi $_ }
if ($ma -ne 0) { Get-Content $log -Encoding utf8 | Select-Object -Last 20 | ForEach-Object { Ghi $_ }; Dung 'flyway info lỗi.' }
$pending = @(Get-Content $log -Encoding utf8 | Where-Object { $_ -match '\|\s*(29|30|31|32|33)\s*\|.*Pending' })
if ($pending.Count -eq 0) {
    Ghi 'Không còn V29…V33 nào Pending (đã chạy rồi?). Chỉ chạy phần quyền + luật Lịch PT + kiểm.'
} elseif ($pending.Count -ne 5) {
    Ghi "Chỉ thấy $($pending.Count)/5 bản Pending — có thể đã chạy dở. Đọc kỹ bảng trên trước khi tiếp."
}

# ---- 3. Xác nhận ------------------------------------------------------------------
Bat-Buoc-Sao-Luu
Hoi-Xac-Nhan 'MIGRATE' 'Sắp GHI vào Supabase: V29…V33, cấp quyền SRS, luật Lịch PT mặc định.'

# ---- 4. Migrate ------------------------------------------------------------------
if ($pending.Count -gt 0) {
    Ghi ''
    Ghi '=== flyway migrate -target=33'
    $log = Join-Path $LogDir 'v29_v33_02_migrate.log'
    $ma = Chay-Flyway 'migrate' @('-target=33') $log
    Get-Content $log -Encoding utf8 | Where-Object { $_ -match 'Migrating|Successfully|ERROR|WARN|NOTICE' } | ForEach-Object { Ghi "   $_" }
    if ($ma -ne 0) { Get-Content $log -Encoding utf8 | Select-Object -Last 25 | ForEach-Object { Ghi "   | $_" }; Dung 'flyway migrate lỗi. Bản lỗi đã ROLLBACK (mỗi migration một giao dịch); các bản trước nó vẫn giữ.' }
}

# ---- 5. Quyền SRS ------------------------------------------------------------------
$datTenant = "SELECT set_config('crm.tenant_id', '$Tenant', false) AS tenant"
Ghi ''
Ghi "=== Vai trò + quyền SRS cho tenant $Tenant"
$log = Join-Path $LogDir 'v29_v33_03_quyen.log'
$ma = Chay-Psql $kn (Join-Path $BeGoc 'tools') @('-c', $datTenant, '-v', "tenant=$Tenant", '-f', '/work/srs_vai_tro_quyen.sql') $log $null
Get-Content $log -Encoding utf8 | Select-Object -Last 22 | ForEach-Object { Ghi "   $_" }
if ($ma -ne 0) { Dung 'Cấp quyền lỗi — giao dịch đã ROLLBACK, quyền giữ nguyên (V29…V33 đã chạy xong).' }

# ---- 6. Luật Lịch PT QĐ12 -------------------------------------------------------
Ghi ''
Ghi '=== Luật Lịch PT mặc định (QĐ12)'
$log = Join-Path $LogDir 'v29_v33_04_lich_pt.log'
$ma = Chay-Psql $kn (Join-Path $PSScriptRoot 'sql') @('-c', $datTenant, '-v', "tenant=$Tenant", '-f', '/work/lich_pt_mac_dinh_qd12.sql') $log $null
Get-Content $log -Encoding utf8 | ForEach-Object { Ghi "   $_" }
if ($ma -ne 0) { Dung 'Ghi luật Lịch PT lỗi.' }

# ---- 7. Kiểm -------------------------------------------------------------------
Ghi ''
$log = Join-Path $LogDir 'v29_v33_05_kiem.log'
$ma = Chay-Psql $kn (Join-Path $PSScriptRoot 'sql') @('-v', "tenant=$Tenant", '-f', '/work/kiem_sau_v33.sql') $log $null
Get-Content $log -Encoding utf8 | ForEach-Object { Ghi $_ }

Ghi ''
Ghi 'XONG việc 7: Supabase ở V33. Tiếp theo: 5_TAI_KHOAN_CHAY_THU.cmd, rồi chạy backend gốc'
Ghi '(biến CRM_DB_* trỏ Supabase) và thử từng vai trò (việc 8).'
Ghi "Báo lại cho Claude: ""đã chạy V33"". Log ở $LogDir"
