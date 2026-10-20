# =============================================================================
# Đưa Supabase từ V33 lên V35 (đợt B + đợt C) + cấp quyền SRS mới.
#
#   Chạy:  bấm đúp 6_V34_V35_SUPABASE.cmd   (SAU 1_BUILD_BE_FE và 2_SAO_LUU_SUPABASE)
#
#   Vì sao cần: backend repo gốc từ 20/10 có entity của V35 (contracts.terminated_at, receipts,
#   refund_requests, discount_approval_requests…). Hibernate chạy ddl-auto=validate nên trỏ backend
#   vào DB chưa có V35 là KHÔNG khởi động được ("missing column [terminated_at] in table [contracts]").
#
#   1. Kiểm repo BE có V34, V35 và tools\srs_vai_tro_quyen.sql.
#   2. flyway info (chỉ xem) — kỳ vọng 34, 35 ở trạng thái Pending.
#   3. Bắt buộc có bản sao lưu trong 24 giờ; hỏi xác nhận (gõ MIGRATE).
#   4. flyway migrate -target=35:
#        V34 payment_void_requests (huỷ phiếu thu có duyệt — đợt B).
#        V35 đợt C: hợp đồng 8 trạng thái (thêm "Chờ kích hoạt", "Đã chấm dứt"; hợp đồng đã ký có
#        gói chưa bắt đầu được dời sang "Chờ kích hoạt", mỗi hợp đồng một dòng audit_logs
#        V35_CHO_KICH_HOAT), biên nhận theo CLB, yêu cầu hoàn có duyệt, duyệt giảm tay, trả lượt
#        voucher, view công nợ v_cong_no_don, mã quyền DISCOUNT_*.
#   5. tools\srs_vai_tro_quyen.sql cho tenant: cấp DISCOUNT_*, CONTRACT_VIEW… (chỉ THÊM, không xoá).
#   6. In bảng kiểm (sql\kiem_sau_v35.sql).
# Đã chạy thử trong sandbox: V0→V35 trên DB trống và trên DB có dữ liệu mẫu (6 hợp đồng, 2 được dời
# sang "Chờ kích hoạt"); backend repo gốc khởi động được và qua 286 ca kiểm thử đầu-cuối.
#
# Hoàn tác: restore bản sao lưu (xem đầu sao_luu_supabase.ps1).
# =============================================================================
param([int]$Tenant = 1)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\_chung.ps1"
Mo-Log 'v34_v35'
Kiem-Docker

# ---- 1. Repo gốc ---------------------------------------------------------------
$migDir = Join-Path $BeGoc 'src\main\resources\db\migration'
$eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
$nhanh = (& git -C $BeGoc rev-parse --abbrev-ref HEAD 2>$null) -join ''
$ErrorActionPreference = $eap
foreach ($v in 34..35) {
    if (-not (Get-ChildItem $migDir -Filter "V$($v)__*.sql")) { Dung "Thiếu V$v trong $migDir" }
}
$srsSql = Join-Path $BeGoc 'tools\srs_vai_tro_quyen.sql'
if (-not (Test-Path $srsSql)) { Dung "Thiếu $srsSql." }
Ghi "Repo BE: nhánh $nhanh, có V34, V35."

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
$log = Join-Path $LogDir 'v34_v35_01_info.log'
$ma = Chay-Flyway 'info' @() $log
Get-Content $log -Encoding utf8 | Where-Object { $_ -match '\|' } | Select-Object -Last 10 | ForEach-Object { Ghi $_ }
if ($ma -ne 0) { Get-Content $log -Encoding utf8 | Select-Object -Last 20 | ForEach-Object { Ghi $_ }; Dung 'flyway info lỗi.' }
$pending = @(Get-Content $log -Encoding utf8 | Where-Object { $_ -match '\|\s*(34|35)\s*\|.*Pending' })
if ($pending.Count -eq 0) {
    Ghi 'Không còn V34/V35 nào Pending (đã chạy rồi?). Chỉ chạy phần quyền + kiểm.'
} elseif ($pending.Count -ne 2) {
    Ghi "Chỉ thấy $($pending.Count)/2 bản Pending — có thể đã chạy dở. Đọc kỹ bảng trên trước khi tiếp."
}

# ---- 3. Xác nhận ------------------------------------------------------------------
Bat-Buoc-Sao-Luu
Hoi-Xac-Nhan 'MIGRATE' 'Sắp GHI vào Supabase: V34, V35 và cấp quyền SRS mới.'

# ---- 4. Migrate ------------------------------------------------------------------
if ($pending.Count -gt 0) {
    Ghi ''
    Ghi '=== flyway migrate -target=35'
    $log = Join-Path $LogDir 'v34_v35_02_migrate.log'
    $ma = Chay-Flyway 'migrate' @('-target=35') $log
    Get-Content $log -Encoding utf8 | Where-Object { $_ -match 'Migrating|Successfully|ERROR|WARN|NOTICE' } | ForEach-Object { Ghi "   $_" }
    if ($ma -ne 0) { Get-Content $log -Encoding utf8 | Select-Object -Last 25 | ForEach-Object { Ghi "   | $_" }; Dung 'flyway migrate lỗi. Bản lỗi đã ROLLBACK (mỗi migration một giao dịch); bản trước nó vẫn giữ.' }
}

# ---- 5. Quyền SRS ------------------------------------------------------------------
$datTenant = "SELECT set_config('crm.tenant_id', '$Tenant', false) AS tenant"
Ghi ''
Ghi "=== Vai trò + quyền SRS cho tenant $Tenant"
$log = Join-Path $LogDir 'v34_v35_03_quyen.log'
$ma = Chay-Psql $kn (Join-Path $BeGoc 'tools') @('-c', $datTenant, '-v', "tenant=$Tenant", '-f', '/work/srs_vai_tro_quyen.sql') $log $null
Get-Content $log -Encoding utf8 | Select-Object -Last 22 | ForEach-Object { Ghi "   $_" }
if ($ma -ne 0) { Dung 'Cấp quyền lỗi — giao dịch đã ROLLBACK, quyền giữ nguyên (V34, V35 đã chạy xong).' }

# ---- 6. Kiểm -------------------------------------------------------------------
Ghi ''
$log = Join-Path $LogDir 'v34_v35_04_kiem.log'
$ma = Chay-Psql $kn (Join-Path $PSScriptRoot 'sql') @('-v', "tenant=$Tenant", '-f', '/work/kiem_sau_v35.sql') $log $null
Get-Content $log -Encoding utf8 | ForEach-Object { Ghi $_ }

Ghi ''
Ghi 'XONG: Supabase ở V35. Chạy lại backend repo gốc (mvnw.cmd spring-boot:run) rồi thử màn Hợp đồng,'
Ghi 'Bán vé ngày, Giám sát ca, Duyệt giảm giá, Hoàn tiền.'
Ghi "Báo lại cho Claude: ""đã chạy V35"". Log ở $LogDir"
