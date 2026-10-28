-- Kiểm tra TIỀN-MIGRATION cho chuỗi V6 → V10.
--
-- ════════════════════════════════════════════════════════════════════
-- File này CHỈ ĐỌC. Không DDL, không UPDATE, không DELETE.
-- ════════════════════════════════════════════════════════════════════
--
--   psql "<chuỗi kết nối production>" -f tools/preflight_v6_v10.sql
--
-- Chạy nó TRƯỚC khi chạy migration, và đọc hết output. Mỗi dòng có một trong ba mức:
--
--   [OK]    không có gì chặn
--   [WARN]  chạy được nhưng có hệ quả cần biết trước (khoá bảng, dữ liệu vào vùng NOT VALID)
--   [BLOCK] migration SẼ ĐỔ. Phải xử lý dữ liệu trước, không chạy migration.
--
-- Vì sao cần file này: toàn bộ chuỗi V6–V10 tới giờ mới chỉ chạy trên database TEST bắt đầu
-- từ RỖNG. Một migration xanh trên DB rỗng không nói gì về một DB có dữ liệu thật — hai ràng
-- buộc trong V9 đã suýt abort production đúng vì lý do đó (xem chú thích NOT VALID trong V9).

\pset pager off
SET search_path = public, pg_catalog;

DO $preflight$
DECLARE
  n            bigint;
  txt          text;
  co_bang      boolean;
  thieu_lichsu boolean := false;
BEGIN
  RAISE NOTICE '';
  RAISE NOTICE '══════════════════════════════════════════════════════════';
  RAISE NOTICE ' PREFLIGHT V6→V10  ·  database=%  ·  %', current_database(), now();
  RAISE NOTICE '══════════════════════════════════════════════════════════';

  -- ────────────────────────────────────────────────────────────────
  -- 0. Flyway đã từng chạy trên database này chưa  ← CÂU HỎI QUAN TRỌNG NHẤT
  -- ────────────────────────────────────────────────────────────────
  --
  -- Cấu hình thật trong application.yml (profile mặc định):
  --
  --     flyway.enabled:            false      ← production CHƯA TỪNG chạy Flyway
  --     flyway.baseline-on-migrate: true
  --     flyway.baseline-version:   "0"
  --
  -- `enabled: false` là cố ý (BE-13) và chính là lý do production thiếu `contract_discounts`:
  -- khởi động ứng dụng KHÔNG migrate. Bật nó lên là một hành động có chủ đích.
  --
  -- Điều dễ bỏ sót: với baseline-version = "0", Flyway chỉ bỏ qua các phiên bản <= 0. V0.1
  -- LỚN HƠN 0, nên nếu database chưa có `flyway_schema_history` thì chuỗi thực sự chạy là
  -- **V0.1 → V10**, không phải V6 → V10. V0_1 là file 1065 dòng thêm ràng buộc, UNIQUE INDEX
  -- và RLS lên các bảng đang có dữ liệu — và các lệnh `CREATE UNIQUE INDEX` trong đó KHÔNG có
  -- `IF NOT EXISTS`. Đó là một sự kiện lớn hơn hẳn "chạy V6→V10", và mục 7 kiểm riêng nó.
  RAISE NOTICE '';
  RAISE NOTICE '── 0. Trạng thái Flyway ──────────────────────────────────';
  IF to_regclass('public.flyway_schema_history') IS NULL THEN
    thieu_lichsu := true;
    RAISE NOTICE '[WARN]  KHÔNG có bảng flyway_schema_history.';
    RAISE NOTICE '        baseline-on-migrate=true + baseline-version=0 ⇒ Flyway đánh dấu 0 là';
    RAISE NOTICE '        mốc rồi áp dụng MỌI phiên bản > 0, tức là V0.1 CŨNG CHẠY.';
    RAISE NOTICE '        Chuỗi thực tế: V0.1 → V10, không phải V6 → V10. Đọc kỹ mục 7.';
  ELSE
    SELECT count(*) INTO n FROM flyway_schema_history WHERE success;
    SELECT string_agg(version, ', ' ORDER BY installed_rank) INTO txt
      FROM flyway_schema_history WHERE success AND version IS NOT NULL;
    RAISE NOTICE '[OK]    flyway_schema_history có, % bản ghi thành công.', n;
    RAISE NOTICE '        Đã áp dụng: %', COALESCE(txt, '(không có bản ghi versioned)');
    SELECT count(*) INTO n FROM flyway_schema_history WHERE NOT success;
    IF n > 0 THEN
      RAISE NOTICE '[BLOCK] Có % bản ghi FAILED trong lịch sử. Phải `flyway repair` trước.', n;
    END IF;
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 1. Bảng mà V6/V8/V9 định TẠO nhưng đã tồn tại sẵn
  -- ────────────────────────────────────────────────────────────────
  --
  -- Các migration dùng CREATE TABLE IF NOT EXISTS. Nếu Hibernate ddl-auto=update đã từng tạo
  -- các bảng này với hình dạng khác thì migration BỎ QUA chúng trong im lặng, và
  -- ddl-auto=validate sau đó sẽ từ chối khởi động vì schema lệch.
  RAISE NOTICE '';
  RAISE NOTICE '── 1. Bảng mới đã tồn tại sẵn? ───────────────────────────';
  SELECT string_agg(t, ', ') INTO txt
    FROM (VALUES ('promotions'), ('promotion_products'), ('promotion_branches'),
                 ('contract_discounts'), ('contract_addenda'), ('operation_requests'),
                 ('vouchers'), ('voucher_batches')) v(t)
   WHERE to_regclass('public.' || t) IS NOT NULL;
  IF txt IS NULL THEN
    RAISE NOTICE '[OK]    Không bảng nào trong nhóm V6–V9 tồn tại sẵn.';
  ELSE
    RAISE NOTICE '[WARN]  Đã tồn tại: %', txt;
    RAISE NOTICE '        CREATE TABLE IF NOT EXISTS sẽ BỎ QUA chúng. Phải so cột bằng tay';
    RAISE NOTICE '        với định nghĩa trong migration trước khi chạy.';
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 2. V6 · ux_customers_tenant_code — mã khách trùng
  -- ────────────────────────────────────────────────────────────────
  --
  -- Mã khách trước đây sinh ở tầng ứng dụng bằng MAX+1 — đúng cái kiểu sinh ra trùng khi có
  -- hai request đồng thời. UNIQUE INDEX sẽ đổ nếu đã có trùng.
  RAISE NOTICE '';
  RAISE NOTICE '── 2. V6 · trùng customers.customer_code ─────────────────';
  IF to_regclass('public.customers') IS NULL THEN
    RAISE NOTICE '[BLOCK] Không có bảng customers — schema không như mong đợi.';
  ELSE
    SELECT count(*) INTO n FROM (
      SELECT tenant_id, customer_code FROM customers
       GROUP BY tenant_id, customer_code HAVING count(*) > 1) d;
    IF n = 0 THEN
      RAISE NOTICE '[OK]    Không có mã khách trùng trong cùng tenant.';
    ELSE
      RAISE NOTICE '[BLOCK] % cặp (tenant_id, customer_code) bị trùng.', n;
      RAISE NOTICE '        ux_customers_tenant_code sẽ đổ. Liệt kê:';
      RAISE NOTICE '          SELECT tenant_id, customer_code, count(*) FROM customers';
      RAISE NOTICE '           GROUP BY 1,2 HAVING count(*) > 1;';
    END IF;

    SELECT count(*) INTO n FROM customers;
    RAISE NOTICE '[WARN]  customers có % dòng. Cột sinh has_phone (GENERATED … STORED)', n;
    RAISE NOTICE '        buộc REWRITE toàn bảng và giữ ACCESS EXCLUSIVE LOCK trong suốt';
    RAISE NOTICE '        thời gian đó — bảng không đọc/ghi được. Chạy ngoài giờ.';
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 3. V6 · ck_leads_stage — bước lead lạ
  -- ────────────────────────────────────────────────────────────────
  RAISE NOTICE '';
  RAISE NOTICE '── 3. V6 · leads.stage ngoài danh sách hợp nhất ──────────';
  IF to_regclass('public.leads') IS NULL THEN
    RAISE NOTICE '[WARN]  Không có bảng leads — bỏ qua.';
  ELSE
    SELECT count(*) INTO n FROM leads
     WHERE stage NOT IN ('new','contacted','appointment','visited','trial','consulting',
                         'won','lost','caring','booked','trial_club','trial_pt');
    IF n = 0 THEN
      RAISE NOTICE '[OK]    Mọi lead đều mang bước hợp lệ.';
    ELSE
      SELECT string_agg(DISTINCT stage, ', ') INTO txt FROM leads
       WHERE stage NOT IN ('new','contacted','appointment','visited','trial','consulting',
                           'won','lost','caring','booked','trial_club','trial_pt');
      RAISE NOTICE '[BLOCK] % lead mang bước ngoài danh sách: %', n, txt;
      RAISE NOTICE '        V6 DROP ck_leads_1 rồi ADD ck_leads_stage — sẽ đổ ở bước ADD.';
    END IF;
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 4. V9 · hợp đồng đã ký sẽ rơi vào vùng NOT VALID
  -- ────────────────────────────────────────────────────────────────
  --
  -- Không còn là BLOCK sau khi ck_contracts_signed_evidence chuyển sang NOT VALID, nhưng con
  -- số này là thứ nghiệp vụ phải đối soát sau đó (view contracts_signature_gap).
  RAISE NOTICE '';
  RAISE NOTICE '── 4. V9 · hợp đồng đã ký thiếu bằng chứng ký ────────────';
  IF to_regclass('public.contracts') IS NULL THEN
    RAISE NOTICE '[WARN]  Không có bảng contracts — bỏ qua.';
  ELSE
    SELECT count(*) INTO n FROM contracts WHERE status = 'signed';
    IF n = 0 THEN
      RAISE NOTICE '[OK]    Không có hợp đồng nào đang ở status=signed.';
    ELSE
      RAISE NOTICE '[WARN]  % hợp đồng status=signed sẽ lên workflow_status=signed và nằm', n;
      RAISE NOTICE '        trong contracts_signature_gap cho tới khi đối soát xong chữ ký.';
      RAISE NOTICE '        Migration KHÔNG đổ (ràng buộc là NOT VALID), nhưng ghi đè lên';
      RAISE NOTICE '        chính các hợp đồng đó sẽ bị từ chối cho tới khi có đủ bằng chứng.';
    END IF;
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 5. V9 · gói nhiều người chưa có chính sách quota
  -- ────────────────────────────────────────────────────────────────
  RAISE NOTICE '';
  RAISE NOTICE '── 5. V9 · gói nhiều người thiếu quota_policy ────────────';
  IF to_regclass('public.memberships') IS NULL THEN
    RAISE NOTICE '[WARN]  Không có bảng memberships — bỏ qua.';
  ELSE
    SELECT count(*) INTO n FROM memberships WHERE max_participants_snapshot > 1;
    IF n = 0 THEN
      RAISE NOTICE '[OK]    Không có gói nhiều người nào đang tồn tại.';
    ELSE
      RAISE NOTICE '[WARN]  % gói có max_participants_snapshot > 1, sẽ nằm trong', n;
      RAISE NOTICE '        memberships_quota_policy_gap. Phải điền shared/per_person theo';
      RAISE NOTICE '        nghiệp vụ THẬT — không đoán, hai giá trị tính quyền lợi khác nhau.';
    END IF;
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 6. Vai trò runtime và RLS
  -- ────────────────────────────────────────────────────────────────
  --
  -- V6 có cấp quyền và bật RLS cho bảng mới. Nếu production đang chạy bằng superuser thì RLS
  -- không có tác dụng gì và toàn bộ cách ly tenant chỉ là mã Java.
  RAISE NOTICE '';
  RAISE NOTICE '── 6. Vai trò runtime ────────────────────────────────────';
  SELECT rolsuper OR rolbypassrls INTO co_bang FROM pg_roles WHERE rolname = current_user;
  IF co_bang THEN
    RAISE NOTICE '[WARN]  Đang kết nối bằng "%" — role này SUPERUSER hoặc BYPASSRLS.', current_user;
    RAISE NOTICE '        Hợp lý để CHẠY migration, nhưng nếu ứng dụng cũng chạy bằng role';
    RAISE NOTICE '        này thì mọi policy RLS bị bỏ qua và không hề có cách ly ở tầng DB.';
  ELSE
    RAISE NOTICE '[OK]    "%" không bypass RLS.', current_user;
  END IF;

  -- ────────────────────────────────────────────────────────────────
  -- 7. Nếu thiếu lịch sử Flyway: V0.1 sẽ chạy lên dữ liệu đang có
  -- ────────────────────────────────────────────────────────────────
  --
  -- V0_1 tạo một loạt UNIQUE INDEX ĐƠN PHẦN trên các bảng vận hành. Trên DB rỗng chúng luôn
  -- thành công; trên dữ liệu thật thì đây đúng là loại ràng buộc mà vận hành hay vi phạm —
  -- một khách có hai lượt vào chưa check-out, một nhân viên có hai ca chưa chốt.
  RAISE NOTICE '';
  RAISE NOTICE '── 7. V0.1 trên dữ liệu đang có ──────────────────────────';
  IF NOT thieu_lichsu THEN
    RAISE NOTICE '[OK]    Có lịch sử Flyway nên V0.1 đã được ghi nhận — mục này không áp dụng.';
  ELSE
    RAISE NOTICE '        (chỉ kiểm khi thiếu flyway_schema_history)';

    IF to_regclass('public.access_visits') IS NOT NULL THEN
      SELECT count(*) INTO n FROM (
        SELECT tenant_id, branch_id, customer_id FROM access_visits
         WHERE checked_out_at IS NULL AND customer_id IS NOT NULL
         GROUP BY 1,2,3 HAVING count(*) > 1) d;
      IF n = 0 THEN RAISE NOTICE '[OK]    uq_access_open_customer: không trùng.';
      ELSE RAISE NOTICE '[BLOCK] uq_access_open_customer: % nhóm trùng (khách có >1 lượt chưa check-out).', n;
      END IF;
    END IF;

    IF to_regclass('public.employee_attendance') IS NOT NULL THEN
      SELECT count(*) INTO n FROM (
        SELECT tenant_id, employee_id FROM employee_attendance
         WHERE clock_out_at IS NULL AND approval_status <> 'rejected'
         GROUP BY 1,2 HAVING count(*) > 1) d;
      IF n = 0 THEN RAISE NOTICE '[OK]    uq_employee_open_attendance: không trùng.';
      ELSE RAISE NOTICE '[BLOCK] uq_employee_open_attendance: % nhân viên có >1 ca chưa chốt.', n;
      END IF;
    END IF;

    IF to_regclass('public.usage_ledger') IS NOT NULL THEN
      SELECT count(*) INTO n FROM (
        SELECT tenant_id, entitlement_id FROM usage_ledger
         WHERE entry_type = 'grant'
         GROUP BY 1,2 HAVING count(*) > 1) d;
      IF n = 0 THEN RAISE NOTICE '[OK]    uq_usage_initial_grant: không trùng.';
      ELSE RAISE NOTICE '[BLOCK] uq_usage_initial_grant: % entitlement có >1 dòng grant.', n;
      END IF;
    END IF;

    SELECT string_agg(i, ', ') INTO txt
      FROM (VALUES ('uq_entitlement_shared'), ('uq_entitlement_person'),
                   ('uq_access_open_customer'), ('uq_access_open_bearer'),
                   ('uq_employee_open_attendance'), ('uq_usage_booking_cycle'),
                   ('uq_usage_access'), ('uq_usage_initial_grant'), ('uq_target_club')) v(i)
     WHERE to_regclass('public.' || i) IS NOT NULL;
    IF txt IS NOT NULL THEN
      RAISE NOTICE '[BLOCK] Index của V0.1 đã tồn tại sẵn: %', txt;
      RAISE NOTICE '        V0_1 dùng CREATE UNIQUE INDEX KHÔNG có IF NOT EXISTS → sẽ đổ.';
    END IF;

    RAISE NOTICE '[WARN]  V0_1 dài 1065 dòng, thêm ràng buộc + RLS lên bảng đang có dữ liệu.';
    RAISE NOTICE '        Phải diễn tập trên BẢN SAO production trước, không chạy thẳng.';
  END IF;

  RAISE NOTICE '';
  RAISE NOTICE '══════════════════════════════════════════════════════════';
  RAISE NOTICE ' Còn một [BLOCK] nào thì KHÔNG chạy migration.';
  RAISE NOTICE '══════════════════════════════════════════════════════════';
  RAISE NOTICE '';
END
$preflight$;
