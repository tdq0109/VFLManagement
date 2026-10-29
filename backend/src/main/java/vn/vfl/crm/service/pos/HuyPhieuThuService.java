package vn.vfl.crm.service.pos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Huỷ phiếu thu nhập sai có duyệt (SRS PAY-13) — đợt B, việc 10.
 *
 * <h2>Luồng</h2>
 * Người lập (thu ngân / lễ tân, quyền {@code PAYMENT_VOID_REQUEST}) gửi yêu cầu kèm lý do → yêu cầu ở
 * {@code pending}, phiếu VẪN tính vào ca và doanh thu. Người duyệt ({@code PAYMENT_VOID_APPROVE}, thường
 * là Quản lý CLB) duyệt → phiếu sang {@code payments.status = 'void'}: rơi khỏi tiền mặt kỳ vọng của
 * ca, khỏi doanh thu, và khỏi công nợ ({@code v_order_balance} chỉ cộng phiếu {@code confirmed}; phần
 * kích hoạt gói đọc {@code payment_allocations} cũng chỉ cộng phiếu {@code confirmed}). Đơn bán tại
 * quầy chuyển {@code cancelled} khi phiếu duy nhất của nó bị huỷ. Từ chối thì phiếu giữ nguyên.
 * Người gửi tự rút được yêu cầu của mình khi còn chờ.
 *
 * <h2>Chặn</h2>
 * <ul>
 *   <li>Người duyệt / từ chối phải KHÁC người gửi và khác người lập phiếu (bốn mắt). DB chặn lại lần nữa
 *       bằng {@code ck_pvr_four_eyes} cho người gửi.</li>
 *   <li>Chỉ phiếu thu {@code pending} / {@code confirmed}. Phiếu đã vào ca thì ca phải còn mở (đóng ca
 *       là đã đếm két theo phiếu này). Ngày đã chốt thì trigger V28 chặn.</li>
 *   <li>Đơn đã cấp gói (hợp đồng {@code completed} hoặc đã có gói từ đơn) thì không huỷ phiếu được —
 *       phải đi luồng huỷ gói + hoàn tiền (đợt C).</li>
 * </ul>
 *
 * <p>Bảng {@code payment_void_requests} có từ V34. DB chưa chạy V34 thì các lệnh ở đây trả 409 rõ
 * ràng; phần còn lại của ca thu ngân vẫn chạy.
 */
@Service
public class HuyPhieuThuService {

    /** FAIL-04: đóng việc "chờ duyệt" ngay khi quyết định, không chờ SYS-05. Không bắt buộc: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    static final String QUYEN_YEU_CAU = "PAYMENT_VOID_REQUEST";
    static final String QUYEN_DUYET = "PAYMENT_VOID_APPROVE";
    static final String QUYEN_XEM = "SHIFT_RECONCILE";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    public HuyPhieuThuService(PermissionEvaluator permissionEvaluator, AuditService auditService) {
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
    }

    /** DB đã có bảng của V34 chưa. */
    static boolean coBang(EntityManager em) {
        Object r = em.createNativeQuery("select to_regclass('public.payment_void_requests') is not null")
                .getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    private void canBang() {
        if (!coBang(em)) {
            throw ProblemException.conflict("Chức năng huỷ phiếu thu cần migration V34 — DB chưa chạy V34.");
        }
    }

    private record Nguoi(TenantUserPrincipal principal, long tenantId, long userId) {
        static Nguoi hienTai() {
            TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
            if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
            return new Nguoi(p, p.getActiveTenantId(), p.getUserId());
        }
    }

    private boolean co(Nguoi n, long branch, String ma) {
        return permissionEvaluator.hasPermission(n.principal(), ma, branch);
    }

    /* ════════════════════════ Gửi yêu cầu ════════════════════════ */

    /**
     * Gửi yêu cầu huỷ một phiếu thu.
     *
     * @param caId ca mà màn quầy đang mở — phiếu phải thuộc đúng ca đó; null khi gọi từ nơi khác
     */
    @Transactional
    public PosViews.YeuCauHuy yeuCau(String paymentId, String caId, PosViews.LyDo in) {
        Nguoi n = Nguoi.hienTai();
        canBang();
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.reason());
        if (lyDo == null) throw ProblemException.field(400, "Ghi lý do huỷ.", "reason", "Ghi lý do huỷ phiếu.");
        if (lyDo.length() > 500) throw ProblemException.field(400, "Lý do quá dài.", "reason", "Tối đa 500 ký tự.");

        Object[] p = CaThuNganService.motDong(em.createNativeQuery("""
                        select p.id, p.receipt_no, p.direction, p.status, p.cash_session_id, o.branch_id, o.id, o.channel,
                               c.status
                          from payments p
                          join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                          left join cash_sessions c on c.tenant_id = p.tenant_id and c.id = p.cash_session_id
                         where p.tenant_id = :t and p.id = :p
                         for update of p
                        """)
                .setParameter("t", n.tenantId()).setParameter("p", CaThuNganService.idBatBuoc(paymentId, "paymentId")),
                "Không tìm thấy phiếu thu.");
        long pid = ((Number) p[0]).longValue();
        long branch = ((Number) p[5]).longValue();
        Long caCuaPhieu = p[4] == null ? null : ((Number) p[4]).longValue();
        if (!co(n, branch, QUYEN_YEU_CAU) && !co(n, branch, QUYEN_DUYET)) {
            throw new ProblemException(403, "Bạn không có quyền yêu cầu huỷ phiếu thu ở CLB này.");
        }
        if (caId != null && (caCuaPhieu == null || caCuaPhieu != CaThuNganService.idBatBuoc(caId, "caId"))) {
            throw ProblemException.notFound("Không tìm thấy giao dịch trong ca này.");
        }
        if (!"receipt".equals(p[2])) throw ProblemException.conflict("Chỉ huỷ được phiếu thu, không phải phiếu chi.");
        if ("void".equals(p[3])) throw ProblemException.conflict("Phiếu " + p[1] + " đã huỷ.");
        if (!"pending".equals(p[3]) && !"confirmed".equals(p[3])) {
            throw ProblemException.conflict("Phiếu " + p[1] + " không ở trạng thái huỷ được.");
        }
        if (caCuaPhieu != null && !"open".equals(p[8])) {
            throw ProblemException.conflict("Ca của phiếu " + p[1] + " đã đóng — không huỷ phiếu của ca đã đếm két.");
        }
        chanNeuDaCapGoi(n.tenantId(), ((Number) p[6]).longValue(), (String) p[1]);

        boolean daCo = !em.createNativeQuery("""
                        select 1 from payment_void_requests where tenant_id = :t and payment_id = :p and status = 'pending'
                        """)
                .setParameter("t", n.tenantId()).setParameter("p", pid).getResultList().isEmpty();
        if (daCo) throw ProblemException.conflict("Phiếu " + p[1] + " đã có yêu cầu huỷ đang chờ duyệt.");

        long id = ((Number) em.createNativeQuery(
                        "select nextval(pg_get_serial_sequence('public.payment_void_requests', 'id'))")
                .getSingleResult()).longValue();
        em.createNativeQuery("""
                        insert into payment_void_requests (id, tenant_id, payment_id, branch_id, cash_session_id, reason,
                                                           status, requested_by, requested_at)
                        values (:id, :t, :p, :b, cast(nullif(:c, 0) as bigint), :ld, 'pending', :u, now())
                        """)
                .setParameter("id", id).setParameter("t", n.tenantId()).setParameter("p", pid)
                .setParameter("b", branch).setParameter("c", caCuaPhieu == null ? 0L : caCuaPhieu)
                .setParameter("ld", lyDo).setParameter("u", n.userId())
                .executeUpdate();
        auditService.log("Payment", pid, "VOID_REQUEST", null, Map.of("yeuCau", id, "lyDo", lyDo), branch);
        return motYeuCau(n, id);
    }

    /* ════════════════════════ Duyệt / từ chối / rút ════════════════════════ */

    @Transactional
    public PosViews.YeuCauHuy duyet(String yeuCauId, PosViews.GhiChu in) {
        Nguoi n = Nguoi.hienTai();
        canBang();
        Object[] r = khoaYeuCau(n, yeuCauId);
        long id = ((Number) r[0]).longValue();
        long pid = ((Number) r[1]).longValue();
        long branch = ((Number) r[2]).longValue();
        kiemNguoiQuyet(n, r);

        Object[] p = CaThuNganService.motDong(em.createNativeQuery("""
                        select p.status, p.cash_session_id, c.status, p.order_id, o.channel, p.receipt_no
                          from payments p
                          join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                          left join cash_sessions c on c.tenant_id = p.tenant_id and c.id = p.cash_session_id
                         where p.tenant_id = :t and p.id = :p for update of p
                        """)
                .setParameter("t", n.tenantId()).setParameter("p", pid), "Không tìm thấy phiếu thu.");
        if (!"pending".equals(p[0]) && !"confirmed".equals(p[0])) {
            throw ProblemException.conflict("Phiếu " + p[5] + " không còn ở trạng thái huỷ được.");
        }
        if (p[1] != null && !"open".equals(p[2])) {
            throw ProblemException.conflict("Ca của phiếu " + p[5] + " đã đóng — không huỷ được nữa. Từ chối yêu cầu "
                    + "và xử lý chênh lệch ở bước đối soát.");
        }
        long orderId = ((Number) p[3]).longValue();
        chanNeuDaCapGoi(n.tenantId(), orderId, (String) p[5]);

        String ghiChu = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        try {
            em.createNativeQuery("update payments set status = 'void', updated_at = now() where tenant_id = :t and id = :p")
                    .setParameter("t", n.tenantId()).setParameter("p", pid).executeUpdate();
            if ("pos".equals(p[4])) {
                /* Đơn quầy chỉ có một phiếu thu: phiếu huỷ thì đơn cũng huỷ, để không treo "còn phải thu". */
                em.createNativeQuery("""
                                update orders set status = 'cancelled', updated_at = now()
                                 where tenant_id = :t and id = :o and channel = 'pos'
                                   and not exists (select 1 from payments x where x.tenant_id = :t and x.order_id = :o
                                                     and x.status in ('pending', 'confirmed'))
                                """)
                        .setParameter("t", n.tenantId()).setParameter("o", orderId).executeUpdate();
            }
            quyet(n, id, "approved", ghiChu);
        } catch (RuntimeException e) {
            throw CaThuNganService.doiLoiDb(e);
        }
        auditService.log("Payment", pid, "VOID", Map.of("status", String.valueOf(p[0])),
                ghiChu == null ? Map.of("yeuCau", id) : Map.of("yeuCau", id, "ghiChu", ghiChu), branch);
        if (thongBaoGhi != null) {
            thongBaoGhi.dongViecDuyet("huy_phieu", id);
            /* SRS v2.2 (sau demo): phiếu thu bị huỷ → cảnh báo Quản lý CLB (trừ người vừa duyệt). */
            Object soPhieu = em.createNativeQuery("""
                            select coalesce(ph.so_phieu, x.receipt_no) from payments x
                              left join phieu_thu ph on ph.tenant_id = x.tenant_id and ph.id = x.phieu_thu_id
                             where x.tenant_id = :t and x.id = :p
                            """)
                    .setParameter("t", n.tenantId()).setParameter("p", pid).getSingleResult();
            thongBaoGhi.baoQuanLyClb(n.tenantId(), branch, n.userId(), "canh_bao.huy_phieu", "payment", pid,
                    "Phiếu thu " + soPhieu + " đã bị huỷ",
                    "Khoản " + p[5] + " đã huỷ" + (ghiChu == null ? "." : " — " + ghiChu + "."));
        }
        return motYeuCau(n, id);
    }

    @Transactional
    public PosViews.YeuCauHuy tuChoi(String yeuCauId, PosViews.GhiChu in) {
        Nguoi n = Nguoi.hienTai();
        canBang();
        Object[] r = khoaYeuCau(n, yeuCauId);
        kiemNguoiQuyet(n, r);
        String ghiChu = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        if (ghiChu == null) throw ProblemException.field(400, "Ghi lý do từ chối.", "ghiChu", "Ghi lý do từ chối.");
        long id = ((Number) r[0]).longValue();
        quyet(n, id, "rejected", ghiChu);
        auditService.log("Payment", ((Number) r[1]).longValue(), "VOID_REJECT", null,
                Map.of("yeuCau", id, "ghiChu", ghiChu), ((Number) r[2]).longValue());
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("huy_phieu", id);
        return motYeuCau(n, id);
    }

    /** Người gửi rút yêu cầu của chính mình khi còn chờ. */
    @Transactional
    public PosViews.YeuCauHuy rut(String yeuCauId) {
        Nguoi n = Nguoi.hienTai();
        canBang();
        Object[] r = khoaYeuCau(n, yeuCauId);
        if (((Number) r[3]).longValue() != n.userId()) {
            throw new ProblemException(403, "Chỉ người gửi mới rút được yêu cầu này.");
        }
        long id = ((Number) r[0]).longValue();
        quyet(n, id, "cancelled", null);
        auditService.log("Payment", ((Number) r[1]).longValue(), "VOID_WITHDRAW", null, Map.of("yeuCau", id),
                ((Number) r[2]).longValue());
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("huy_phieu", id);
        return motYeuCau(n, id);
    }

    /** Khoá một yêu cầu đang chờ. Cột: id, payment_id, branch_id, requested_by, received_by. */
    private Object[] khoaYeuCau(Nguoi n, String yeuCauId) {
        Object[] r = CaThuNganService.motDong(em.createNativeQuery("""
                        select r.id, r.payment_id, r.branch_id, r.requested_by, p.received_by, r.status
                          from payment_void_requests r
                          join payments p on p.tenant_id = r.tenant_id and p.id = r.payment_id
                         where r.tenant_id = :t and r.id = :r
                         for update of r
                        """)
                .setParameter("t", n.tenantId()).setParameter("r", CaThuNganService.idBatBuoc(yeuCauId, "id")),
                "Không tìm thấy yêu cầu huỷ.");
        long branch = ((Number) r[2]).longValue();
        boolean thay = co(n, branch, QUYEN_DUYET) || co(n, branch, QUYEN_XEM)
                || ((Number) r[3]).longValue() == n.userId();
        if (!thay) throw ProblemException.notFound("Không tìm thấy yêu cầu huỷ.");
        if (!"pending".equals(r[5])) throw ProblemException.conflict("Yêu cầu này đã được xử lý.");
        return r;
    }

    private void kiemNguoiQuyet(Nguoi n, Object[] r) {
        long branch = ((Number) r[2]).longValue();
        if (!co(n, branch, QUYEN_DUYET)) {
            throw new ProblemException(403, "Bạn không có quyền duyệt huỷ phiếu thu ở CLB này.");
        }
        if (((Number) r[3]).longValue() == n.userId()) {
            throw new ProblemException(403, "Người duyệt phải khác người gửi yêu cầu.");
        }
        if (((Number) r[4]).longValue() == n.userId()) {
            throw new ProblemException(403, "Người duyệt phải khác người lập phiếu.");
        }
    }

    private void quyet(Nguoi n, long id, String trangThai, String ghiChu) {
        em.createNativeQuery("""
                        update payment_void_requests
                           set status = :s, decided_by = :u, decided_at = now(), decision_note = nullif(:g, ''),
                               updated_at = now()
                         where tenant_id = :t and id = :id and status = 'pending'
                        """)
                .setParameter("s", trangThai).setParameter("u", n.userId()).setParameter("g", ghiChu == null ? "" : ghiChu)
                .setParameter("t", n.tenantId()).setParameter("id", id)
                .executeUpdate();
    }

    /** Đơn đã cấp gói → không huỷ phiếu được, phải đi luồng huỷ gói + hoàn tiền. */
    private void chanNeuDaCapGoi(long tenantId, long orderId, String soPhieu) {
        Object r = em.createNativeQuery("""
                        select (exists (select 1 from contracts k where k.tenant_id = :t and k.order_id = :o
                                          and k.workflow_status = 'completed'))
                            or (exists (select 1 from memberships m
                                          join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
                                         where m.tenant_id = :t and oi.order_id = :o))
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
        if (Boolean.TRUE.equals(r)) {
            throw ProblemException.conflict("Đơn của phiếu " + soPhieu + " đã cấp gói — không huỷ phiếu được. "
                    + "Dùng luồng huỷ gói + hoàn tiền.");
        }
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    /**
     * Hàng chờ duyệt / lịch sử yêu cầu huỷ. Người duyệt và người đối soát thấy mọi yêu cầu của CLB mình;
     * người khác chỉ thấy yêu cầu do chính mình gửi.
     */
    @Transactional(readOnly = true)
    public List<PosViews.YeuCauHuy> danhSach(String locationId, String trangThai) {
        Nguoi n = Nguoi.hienTai();
        canBang();
        String tt = LeadFlow.trimToNull(trangThai);
        String loc = tt == null ? "pending" : switch (tt) {
            case "cho-duyet", "pending" -> "pending";
            case "da-duyet", "approved" -> "approved";
            case "tu-choi", "rejected" -> "rejected";
            case "da-rut", "cancelled" -> "cancelled";
            case "tat-ca" -> "";
            default -> throw ProblemException.field(400, "Trạng thái không hợp lệ.", "status",
                    "Chọn cho-duyet, da-duyet, tu-choi, da-rut hoặc tat-ca.");
        };
        long clbLoc = CaThuNganService.idLoc(locationId);

        List<Long> clbXemHet = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t order by id")
                .setParameter("t", n.tenantId()).getResultList()) {
            long b = ((Number) o).longValue();
            if (co(n, b, QUYEN_DUYET) || co(n, b, QUYEN_XEM)) clbXemHet.add(b);
        }
        List<Object> ids = em.createNativeQuery("""
                        select r.id from payment_void_requests r
                         where r.tenant_id = :t
                           and (r.branch_id in (:ds) or r.requested_by = :u)
                           and (:loc = '' or r.status = :loc)
                           and (:b = 0 or r.branch_id = :b)
                         order by r.requested_at desc
                         limit 200
                        """)
                .setParameter("t", n.tenantId()).setParameter("ds", clbXemHet.isEmpty() ? List.of(-1L) : clbXemHet)
                .setParameter("u", n.userId()).setParameter("loc", loc).setParameter("b", clbLoc)
                .getResultList();
        return doc(n, ids.stream().map(o -> ((Number) o).longValue()).toList());
    }

    private PosViews.YeuCauHuy motYeuCau(Nguoi n, long id) {
        em.flush();
        List<PosViews.YeuCauHuy> ds = doc(n, List.of(id));
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy yêu cầu huỷ.");
        return ds.getFirst();
    }

    private static final String SQL_YEU_CAU = """
            select r.id, r.status, p.id, p.receipt_no, p.amount, p.method, o.channel, c.id, c.session_code,
                   r.branch_id, b.name, r.reason, r.requested_by, coalesce(e1.full_name, u1.login),
                   cast(extract(epoch from r.requested_at) * 1000 as bigint), p.received_by,
                   coalesce(e2.full_name, u2.login), r.decided_by, coalesce(e3.full_name, u3.login),
                   cast(extract(epoch from r.decided_at) * 1000 as bigint), r.decision_note
              from payment_void_requests r
              join payments p on p.tenant_id = r.tenant_id and p.id = r.payment_id
              join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
              join branches b on b.tenant_id = r.tenant_id and b.id = r.branch_id
              left join cash_sessions c on c.tenant_id = r.tenant_id and c.id = r.cash_session_id
              join users u1 on u1.tenant_id = r.tenant_id and u1.id = r.requested_by
              left join employees e1 on e1.tenant_id = u1.tenant_id and e1.id = u1.employee_id
              join users u2 on u2.tenant_id = p.tenant_id and u2.id = p.received_by
              left join employees e2 on e2.tenant_id = u2.tenant_id and e2.id = u2.employee_id
              left join users u3 on u3.tenant_id = r.tenant_id and u3.id = r.decided_by
              left join employees e3 on e3.tenant_id = u3.tenant_id and e3.id = u3.employee_id
             where r.tenant_id = :t and r.id in (:ids)
            """;

    private List<PosViews.YeuCauHuy> doc(Nguoi n, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        Map<Long, PosViews.YeuCauHuy> theoId = new HashMap<>();
        Map<Long, Boolean> duyetDuoc = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery(SQL_YEU_CAU).setParameter("t", n.tenantId()).setParameter("ids", ids)
                .getResultList()) {
            Object[] r = (Object[]) row;
            long id = ((Number) r[0]).longValue();
            long branch = ((Number) r[9]).longValue();
            long nguoiGui = ((Number) r[12]).longValue();
            long nguoiLap = ((Number) r[15]).longValue();
            boolean duoc = "pending".equals(r[1])
                    && duyetDuoc.computeIfAbsent(branch, b -> co(n, b, QUYEN_DUYET))
                    && nguoiGui != n.userId() && nguoiLap != n.userId();
            String trangThai = switch ((String) r[1]) {
                case "pending" -> "cho-duyet";
                case "approved" -> "da-duyet";
                case "rejected" -> "tu-choi";
                default -> "da-rut";
            };
            theoId.put(id, new PosViews.YeuCauHuy(
                    String.valueOf(id), trangThai, String.valueOf(((Number) r[2]).longValue()), (String) r[3],
                    CaThuNganService.vnd(r[4]), CaThuNganService.PHUONG_THUC_RA.getOrDefault((String) r[5], "chuyen-khoan"),
                    "pos".equals(r[6]) ? "quay" : "hop-dong",
                    r[7] == null ? null : String.valueOf(((Number) r[7]).longValue()), (String) r[8],
                    String.valueOf(branch), (String) r[10], (String) r[11], String.valueOf(nguoiGui), (String) r[13],
                    CaThuNganService.isoMs(r[14]), String.valueOf(nguoiLap), (String) r[16],
                    r[17] == null ? null : String.valueOf(((Number) r[17]).longValue()), (String) r[18],
                    CaThuNganService.isoMs(r[19]), (String) r[20], duoc));
        }
        return ids.stream().map(theoId::get).filter(Objects::nonNull).toList();
    }
}
