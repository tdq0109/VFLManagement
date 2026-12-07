package vn.vfl.crm.service.tien;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.dto.tien.PhieuThuViews;
import vn.vfl.crm.dto.tien.TienViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.pos.CaThuNganService;
import vn.vfl.crm.service.pos.HuyPhieuThuService;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.service.sales.contract.pdf.SoThanhChu;
import vn.vfl.crm.service.thongbao.ThongBaoGhi;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quản lý phiếu thu (PAY-22, SRS v2.2 — sau demo 24/10/2026).
 *
 * <h2>Phiếu và khoản thu</h2>
 * Phiếu thu là chứng từ khách cầm về (mẫu Biên nhận, số {@code BN-<CLB>-0001}). Bên dưới mỗi hợp đồng có một khoản thu
 * {@code payments} riêng — để công nợ, phân bổ dòng đơn, kích hoạt gói và ca thu ngân chạy đúng như cũ.
 * Một phiếu gộp được nhiều hợp đồng, kể cả hợp đồng của người khác (người nộp tiền đứng tên phiếu).
 *
 * <h2>CRUD</h2>
 * <ul>
 *   <li>Tạo: {@link #lap} — người thu xác nhận ngay khi giữ {@code PAYMENT_CONFIRM} (không chờ kế toán).</li>
 *   <li>Đọc: {@link #danhSach}, {@link #xem}.</li>
 *   <li>Sửa: {@link #sua} — chỉ phần không đụng tới tiền (người nộp, mã giao dịch, ghi chú).</li>
 *   <li>Xoá: không xoá chứng từ tiền. "Xoá" là HUỶ có lý do và có duyệt ({@link #yeuCauHuy}, PAY-13);
 *       huỷ xong báo Quản lý CLB.</li>
 * </ul>
 * In lại (lần 2 trở đi, ghi "BẢN SAO") báo Quản lý CLB.
 */
@Service
@Slf4j
public class PhieuThuService {

    static final String QUYEN_THU = "PAYMENT_COLLECT";
    static final String QUYEN_IN = "RECEIPT_PRINT";
    static final String QUYEN_QL = "PAYMENT_VOID_APPROVE";
    /** Ai xem được danh sách phiếu ở một CLB. */
    static final List<String> QUYEN_XEM = List.of(QUYEN_THU, QUYEN_QL, "SHIFT_RECONCILE", "REPORT_FINANCE",
            "PAYMENT_RECONCILE_MONTH");

    static final Map<String, String> PT_VAO = Map.of("tien-mat", "cash", "chuyen-khoan", "bank_transfer", "the", "card");
    static final Map<String, String> PT_RA = Map.of("cash", "tien-mat", "bank_transfer", "chuyen-khoan", "card", "the",
            "other", "khac");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final HopDongCommandService hopDong;
    private final PhieuThuGhi ghi;
    private final HuyPhieuThuService huy;
    private final ThongBaoGhi thongBao;
    private final ObjectMapper objectMapper;
    private final AnhBillPhieuThu anhBill;

    public PhieuThuService(PermissionEvaluator permissionEvaluator, AuditService auditService,
                           HopDongCommandService hopDong, PhieuThuGhi ghi, HuyPhieuThuService huy,
                           ThongBaoGhi thongBao, ObjectMapper objectMapper, AnhBillPhieuThu anhBill) {
        this.anhBill = anhBill;
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.hopDong = hopDong;
        this.ghi = ghi;
        this.huy = huy;
        this.thongBao = thongBao;
        this.objectMapper = objectMapper;
    }

    private static TenantUserPrincipal nguoi() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        return p;
    }

    private boolean co(TenantUserPrincipal p, long branch, String ma) {
        return permissionEvaluator.hasPermission(p, ma, branch);
    }

    private boolean xemDuoc(TenantUserPrincipal p, long branch) {
        for (String q : QUYEN_XEM) if (co(p, branch, q)) return true;
        return false;
    }

    /* ════════════════════════ Tạo ════════════════════════ */

    /**
     * Lập một phiếu thu cho một hoặc nhiều hợp đồng cùng CLB.
     *
     * <p>Mỗi dòng ghi một khoản thu cho đúng hợp đồng đó, không được vượt số còn phải thu của hợp đồng
     * (không tách thu thừa ở phiếu nhiều hợp đồng — người thu phải chia lại). Lỗi ở một dòng thì cả phiếu
     * lùi. Gửi lại cùng {@code idempotencyKey} trả đúng phiếu đã lập.
     */
    @Transactional
    public PhieuThuViews.PhieuThu lap(PhieuThuViews.LapPhieu in, String khoaHeader) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        if (in == null) throw ProblemException.badRequest("Thiếu nội dung phiếu thu.");
        String khoa = LeadFlow.trimToNull(in.idempotencyKey() != null ? in.idempotencyKey() : khoaHeader);
        if (khoa == null) {
            throw ProblemException.field(422, "Thiếu khoá chống lặp.", "idempotencyKey",
                    "Gửi idempotencyKey ổn định cho mỗi lần lập phiếu.");
        }
        Long daCo = ghi.theoKhoa(t, "nhieu:" + khoa);
        if (daCo != null) return doc(p, daCo, false);

        List<PhieuThuViews.DongLap> dong = in.dong() == null ? List.of() : in.dong();
        if (dong.isEmpty()) throw ProblemException.field(400, "Chọn hợp đồng.", "dong", "Chọn ít nhất một hợp đồng.");
        if (dong.size() > 20) throw ProblemException.field(400, "Quá nhiều hợp đồng.", "dong", "Tối đa 20 hợp đồng một phiếu.");
        String method = PT_VAO.get(LeadFlow.trimToNull(in.phuongThuc()));
        if (method == null) {
            throw ProblemException.field(400, "Chọn phương thức.", "phuongThuc", "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        AnhBillPhieuThu.Anh anh = AnhBillPhieuThu.doc(in.anhBill());

        Set<Long> daChon = new HashSet<>();
        List<Long> hopDongIds = new ArrayList<>();
        for (int i = 0; i < dong.size(); i++) {
            Long id = LeadFlow.parseIdOrNull(dong.get(i).hopDongId());
            if (id == null) throw ProblemException.field(400, "Hợp đồng không hợp lệ.", "dong[" + i + "].hopDongId", "Chọn hợp đồng.");
            if (!daChon.add(id)) {
                throw ProblemException.field(400, "Một hợp đồng chọn hai lần.", "dong[" + i + "].hopDongId",
                        "Mỗi hợp đồng chỉ một dòng.");
            }
            Long soTien = dong.get(i).soTien();
            if (soTien == null || soTien <= 0) {
                throw ProblemException.field(400, "Số tiền phải lớn hơn 0.", "dong[" + i + "].soTien", "Nhập số tiền lớn hơn 0.");
            }
            hopDongIds.add(id);
        }

        /* Mọi hợp đồng phải cùng CLB: tiền mặt vào két của MỘT ca, phiếu mang số của MỘT CLB. */
        @SuppressWarnings("unchecked")
        List<Object[]> clb = em.createNativeQuery("""
                        select k.id, o.branch_id from contracts k join orders o on o.tenant_id = k.tenant_id and o.id = k.order_id
                         where k.tenant_id = :t and k.id = any(cast(:ids as bigint[]))
                        """)
                .setParameter("t", t).setParameter("ids", hopDongIds.toArray(new Long[0])).getResultList();
        if (clb.size() != hopDongIds.size()) throw ProblemException.notFound("Không tìm thấy hợp đồng.");
        Set<Long> cacClb = new HashSet<>();
        for (Object[] r : clb) cacClb.add(((Number) r[1]).longValue());
        if (cacClb.size() > 1) {
            throw ProblemException.field(400, "Các hợp đồng thuộc nhiều CLB.", "dong",
                    "Một phiếu chỉ gồm hợp đồng của cùng một CLB.");
        }
        long branch = cacClb.iterator().next();
        if (!co(p, branch, QUYEN_THU)) throw new ProblemException(403, "Bạn không có quyền thu tiền ở CLB này.");

        /* Người nộp tiền. */
        Long khachId = LeadFlow.parseIdOrNull(in.nguoiNopKhachId());
        String ten = LeadFlow.trimToNull(in.nguoiNopTen());
        String sdt = LeadFlow.trimToNull(in.nguoiNopSdt());
        if (khachId != null) {
            List<?> r = em.createNativeQuery("select full_name, phone from customers where tenant_id = :t and id = :c")
                    .setParameter("t", t).setParameter("c", khachId).getResultList();
            if (r.isEmpty()) throw ProblemException.field(400, "Không tìm thấy người nộp.", "nguoiNopKhachId", "Chọn lại người nộp.");
            Object[] x = (Object[]) r.getFirst();
            if (ten == null) ten = (String) x[0];
            if (sdt == null) sdt = (String) x[1];
        }
        if (ten == null) throw ProblemException.field(400, "Ghi tên người nộp.", "nguoiNopTen", "Ghi tên người nộp tiền.");

        /* Ghi từng khoản (pending), rồi đầu phiếu, rồi xác nhận ngay. */
        String ghiChu = LeadFlow.trimToNull(in.ghiChu());
        List<HopDongCommandService.KhoanThuMoi> khoan = new ArrayList<>();
        BigDecimal tong = BigDecimal.ZERO;
        List<String> loai = new ArrayList<>();
        for (int i = 0; i < dong.size(); i++) {
            Long hd = hopDongIds.get(i);
            var k = hopDong.ghiKhoanThu(p, hd, dong.get(i).soTien(), method, ghiChu, khoa + ":" + hd);
            khoan.add(k);
            tong = tong.add(k.payment().getAmount());
            if (k.loaiThanhToan() != null) loai.add(k.loaiThanhToan());
        }
        long ph = ghi.tao(new PhieuThuGhi.DauPhieu(t, branch, khachId, ten, sdt, method,
                LeadFlow.trimToNull(in.maGiaoDich()), tong, PhieuThuGhi.loaiPhieu(loai), ghiChu, p.getUserId(),
                "nhieu:" + khoa, in.soBienNhan()));
        ghi.gan(t, ph, khoan.stream().map(k -> k.payment().getId()).toList());
        if (anh != null) anhBill.luu(t, ph, anh, p.getUserId());
        if (LeadFlow.trimToNull(in.maGiaoDich()) != null) {
            em.createNativeQuery("update payments set external_reference = :gd where tenant_id = :t and phieu_thu_id = :ph")
                    .setParameter("gd", LeadFlow.trimToNull(in.maGiaoDich())).setParameter("t", t).setParameter("ph", ph)
                    .executeUpdate();
        }
        for (int i = 0; i < khoan.size(); i++) {
            hopDong.xacNhanNgayNeuDuoc(p, hopDongIds.get(i), branch, khoan.get(i).payment().getIdempotencyKey());
        }
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("hopDong", hopDongIds);
        sau.put("tong", tong.toPlainString());
        sau.put("phuongThuc", method);
        auditService.log("PhieuThu", ph, "CREATE", null, sau, branch);
        return doc(p, ph, false);
    }

    /* ════════════════════════ Số biên nhận ════════════════════════ */

    /**
     * Số kế tiếp của CLB và (khi gửi {@code so}) kết quả kiểm số đó: đúng mẫu chưa, đã ai dùng chưa. Chỉ
     * đọc — lúc lập phiếu {@link PhieuThuGhi#tao} kiểm lại dưới khoá, nên hai người gõ cùng số thì người
     * sau vẫn bị chặn.
     */
    @Transactional(readOnly = true)
    public PhieuThuViews.SoBienNhan soBienNhan(String locationId, String so) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long branch = CaThuNganService.idLoc(locationId);
        if (branch <= 0) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
        if (!co(p, branch, QUYEN_THU) && !xemDuoc(p, branch)) {
            throw new ProblemException(403, "Bạn không có quyền thu tiền ở CLB này.");
        }
        String ma = ghi.maClb(t, branch);
        String tienTo = "BN-" + ma + "-";
        String goiY = ghi.soKeTiep(t, branch);
        String vao = LeadFlow.trimToNull(so);
        if (vao == null) return new PhieuThuViews.SoBienNhan(tienTo, goiY, null, null, false, null, null, null, null);
        PhieuThuGhi.SoDoc d = PhieuThuGhi.docSo(vao, ma);
        if (d.loi() != null) {
            return new PhieuThuViews.SoBienNhan(tienTo, goiY, null, d.loi(), false, null, null, null, null);
        }
        PhieuThuGhi.PhieuTrung tr = ghi.timTrung(t, branch, d.so(), d.seq());
        if (tr == null) return new PhieuThuViews.SoBienNhan(tienTo, goiY, d.so(), null, false, null, null, null, null);
        Object luc = tr.lucThu();
        String lucIso = luc instanceof java.time.OffsetDateTime o ? o.toInstant().toString()
                : luc instanceof java.time.Instant i ? i.toString()
                : luc instanceof java.sql.Timestamp ts ? ts.toInstant().toString() : null;
        return new PhieuThuViews.SoBienNhan(tienTo, goiY, d.so(), null, true, String.valueOf(tr.id()), tr.soPhieu(),
                tr.nguoiNop(), lucIso);
    }

    /* ════════════════════════ Ảnh bill ════════════════════════ */

    /** Ảnh bill của phiếu — ai xem được phiếu thì xem được ảnh. Null khi phiếu chưa có ảnh. */
    @Transactional(readOnly = true)
    public AnhBillPhieuThu.Anh anhBill(String id) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long ph = idPhieu(id);
        long branch = clbCuaPhieu(t, ph);
        if (!xemDuoc(p, branch) && !laNguoiThu(p, ph)) throw new ProblemException(403, "Bạn không có quyền xem phiếu thu này.");
        return anhBill.lay(t, ph);
    }

    /**
     * Đính kèm / thay ảnh bill sau khi lập phiếu (khách gửi bill muộn). Cùng điều kiện với {@link #sua}:
     * người lập hoặc Quản lý CLB, phiếu chưa huỷ, tháng chưa chốt đối soát.
     */
    @Transactional
    public PhieuThuViews.PhieuThu dinhKemAnh(String id, PhieuThuViews.DinhKemAnh in) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long ph = idPhieu(id);
        Object[] r = khoaPhieu(t, ph);
        long branch = ((Number) r[1]).longValue();
        long nguoiThu = ((Number) r[2]).longValue();
        if (!co(p, branch, QUYEN_THU) && !co(p, branch, QUYEN_QL)) {
            throw new ProblemException(403, "Bạn không có quyền sửa phiếu thu ở CLB này.");
        }
        if (nguoiThu != p.getUserId() && !co(p, branch, QUYEN_QL)) {
            throw new ProblemException(403, "Chỉ người lập phiếu hoặc Quản lý CLB mới đính kèm được ảnh bill.");
        }
        PhieuThuViews.PhieuThu cu = doc(p, ph, false);
        if (!cu.suaDuoc()) {
            throw ProblemException.conflict("Phiếu " + cu.soPhieu() + " đã huỷ hoặc thuộc tháng đã chốt đối soát.");
        }
        AnhBillPhieuThu.Anh anh = AnhBillPhieuThu.doc(in == null ? null : in.anhBill());
        if (anh == null) throw ProblemException.field(400, "Chọn ảnh bill.", "anhBill", "Chọn ảnh bill để đính kèm.");
        anhBill.luu(t, ph, anh, p.getUserId());
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("loai", anh.loai());
        sau.put("kichThuoc", anh.duLieu().length);
        sau.put("thay", cu.coAnhBill());
        auditService.log("PhieuThu", ph, "BILL_ATTACH", null, sau, branch);
        return doc(p, ph, false);
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    /**
     * Bộ lọc thêm 04/11/2026. {@code tuGio}/{@code denGio} (HH:mm) là khung giờ trong MỖI ngày của
     * khoảng ngày, theo giờ CLB; từ &gt; đến = qua nửa đêm. Hai đầu tính cả.
     */
    public record BoLocThem(String tuGio, String denGio, String loaiThanhToan, String nguoiThuId,
                            Long soTienTu, Long soTienDen) {
        public static final BoLocThem TRONG = new BoLocThem(null, null, null, null, null, null);
    }

    private static final java.util.Set<String> LOAI_THANH_TOAN = java.util.Set.of("dat_coc", "thanh_toan_du", "thanh_toan_phan_thieu");

    /** "HH:mm" → số phút từ 0:00; trống → null. */
    static Integer phutTrongNgay(String truong, String v) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return null;
        var m = java.util.regex.Pattern.compile("^([01]?\\d|2[0-3]):([0-5]\\d)$").matcher(s);
        if (!m.matches()) throw new vn.vfl.crm.exception.FieldValidationException(truong, "Giờ phải có dạng HH:mm (00:00 – 23:59)");
        return Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2));
    }

    /** Trạng thái phiếu suy từ các khoản thu — cùng luật với {@link #doc}; để lọc và đếm trong SQL. */
    private static final String SQL_TRANG_THAI = """
            case when st.n = 0 then 'da-xac-nhan'
                 when st.huy = st.n then 'da-huy'
                 when st.huy > 0 then 'huy-mot-phan'
                 when st.cho > 0 then 'cho-xac-nhan'
                 else 'da-xac-nhan' end""";

    @Transactional(readOnly = true)
    public PhieuThuViews.DanhSach danhSach(String locationId, String tuNgay, String denNgay, String phuongThuc,
                                           String trangThai, String q) {
        return danhSach(locationId, tuNgay, denNgay, phuongThuc, trangThai, q, BoLocThem.TRONG, null, null);
    }

    /**
     * Một trang phiếu thu, mới nhất trước (thứ tự ổn định theo giờ thu + id). Trạng thái lọc trong SQL nên
     * {@code total} và {@code tongTien} đúng với bộ lọc, không bị giới hạn số dòng như bản cũ (300).
     */
    @Transactional(readOnly = true)
    public PhieuThuViews.DanhSach danhSach(String locationId, String tuNgay, String denNgay, String phuongThuc,
                                           String trangThai, String q, BoLocThem them, Integer page, Integer pageSize) {
        BoLocThem bt = them != null ? them : BoLocThem.TRONG;
        int trang = Paged.trang(page);
        int co = Paged.co(pageSize);
        Integer tuPhut = phutTrongNgay("tuGio", bt.tuGio());
        Integer denPhut = phutTrongNgay("denGio", bt.denGio());
        String loaiTT = LeadFlow.trimToNull(bt.loaiThanhToan());
        if (loaiTT != null) loaiTT = loaiTT.replace('-', '_');
        if (loaiTT != null && !LOAI_THANH_TOAN.contains(loaiTT)) {
            throw new vn.vfl.crm.exception.FieldValidationException("loaiThanhToan", "Giá trị hợp lệ: " + LOAI_THANH_TOAN);
        }
        long nguoiThu;
        try {
            nguoiThu = LeadFlow.trimToNull(bt.nguoiThuId()) == null ? 0L : Long.parseLong(bt.nguoiThuId().trim());
        } catch (NumberFormatException e) {
            throw new vn.vfl.crm.exception.FieldValidationException("nguoiThuId", "Mã người thu không hợp lệ");
        }
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long loc = CaThuNganService.idLoc(locationId);
        List<Long> clb = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t order by id")
                .setParameter("t", t).getResultList()) {
            long b = ((Number) o).longValue();
            if ((loc == 0 || loc == b) && xemDuoc(p, b)) clb.add(b);
        }
        if (clb.isEmpty()) {
            if (loc != 0) throw new ProblemException(403, "Bạn không có quyền xem phiếu thu ở CLB này.");
            return new PhieuThuViews.DanhSach(List.of(), trang, co, 0, 1, 0);
        }
        String method = phuongThuc == null || phuongThuc.isBlank() ? "" : PT_VAO.getOrDefault(phuongThuc, phuongThuc);
        String tim = LeadFlow.trimToNull(q);
        String tt = LeadFlow.trimToNull(trangThai);
        final Integer tuP = tuPhut, denP = denPhut;
        final String loaiTTf = loaiTT;
        /* Các phiếu khớp bộ lọc, kèm trạng thái và tiền còn hiệu lực tính từ khoản thu của phiếu. */
        String cte = """
                with loc as (
                  select ph.id, ph.collected_at, %s as tt, st.con
                    from phieu_thu ph
                    join branches b on b.tenant_id = ph.tenant_id and b.id = ph.branch_id
                    cross join lateral (
                      select count(*) as n,
                             count(*) filter (where x.status in ('void', 'failed')) as huy,
                             count(*) filter (where x.status = 'pending') as cho,
                             coalesce(sum(x.amount) filter (where x.status not in ('void', 'failed')), 0) as con
                        from payments x where x.tenant_id = ph.tenant_id and x.phieu_thu_id = ph.id) st
                   where ph.tenant_id = :t and ph.branch_id = any(cast(:ds as bigint[]))
                     and (:den = '' or (ph.collected_at at time zone b.timezone)::date <= cast(:den as date))
                     and (:tu = '' or (ph.collected_at at time zone b.timezone)::date >= cast(:tu as date))
                     and (:pt = '' or ph.method = :pt)
                     and (:coGio = false or (case when :tuPhut <= :denPhut
                           then (extract(hour from ph.collected_at at time zone b.timezone) * 60
                                 + extract(minute from ph.collected_at at time zone b.timezone)) between :tuPhut and :denPhut
                           else (extract(hour from ph.collected_at at time zone b.timezone) * 60
                                 + extract(minute from ph.collected_at at time zone b.timezone)) >= :tuPhut
                             or (extract(hour from ph.collected_at at time zone b.timezone) * 60
                                 + extract(minute from ph.collected_at at time zone b.timezone)) <= :denPhut end))
                     and (:loaiTT = '' or ph.loai_thanh_toan = :loaiTT)
                     and (:nguoiThu = 0 or ph.collected_by = :nguoiThu)
                     and ph.tong_tien >= :tienTu and ph.tong_tien <= :tienDen
                     and (:q = '' or ph.so_phieu ilike :tim or vfl_fold(ph.payer_name) like vfl_fold(:tim) or coalesce(ph.payer_phone, '') ilike :tim
                          or exists (select 1 from payments x join contracts k on k.tenant_id = x.tenant_id and k.order_id = x.order_id
                                      where x.tenant_id = ph.tenant_id and x.phieu_thu_id = ph.id and k.contract_no ilike :tim))
                )
                """.formatted(SQL_TRANG_THAI);
        java.util.function.Function<String, jakarta.persistence.Query> cau = sql -> em.createNativeQuery(cte + sql)
                .setParameter("t", t).setParameter("ds", clb.toArray(new Long[0]))
                .setParameter("tu", tuNgay == null ? "" : tuNgay.trim())
                .setParameter("den", denNgay == null ? "" : denNgay.trim())
                .setParameter("pt", method)
                .setParameter("q", tim == null ? "" : tim)
                .setParameter("tim", "%" + (tim == null ? "" : tim) + "%")
                .setParameter("coGio", tuP != null || denP != null)
                .setParameter("tuPhut", tuP == null ? 0 : tuP)
                .setParameter("denPhut", denP == null ? 1439 : denP)
                .setParameter("loaiTT", loaiTTf == null ? "" : loaiTTf)
                .setParameter("nguoiThu", nguoiThu)
                .setParameter("tienTu", java.math.BigDecimal.valueOf(bt.soTienTu() == null ? 0L : bt.soTienTu()))
                .setParameter("tienDen", java.math.BigDecimal.valueOf(bt.soTienDen() == null ? Long.MAX_VALUE : bt.soTienDen()))
                .setParameter("tt", tt == null ? "" : tt);
        Object[] dem = (Object[]) cau.apply("select count(*), coalesce(sum(con), 0) from loc where (:tt = '' or tt = :tt)")
                .getSingleResult();
        long total = ((Number) dem[0]).longValue();
        @SuppressWarnings("unchecked")
        List<Object> ids = cau.apply("""
                        select id from loc where (:tt = '' or tt = :tt)
                         order by collected_at desc, id desc
                         limit :lim offset :off""")
                .setParameter("lim", co).setParameter("off", Paged.boQua(trang, co))
                .getResultList();
        List<PhieuThuViews.PhieuThu> kq = new ArrayList<>();
        for (Object o : ids) kq.add(doc(p, ((Number) o).longValue(), false));
        return new PhieuThuViews.DanhSach(kq, trang, co, total, Paged.soTrang(total, co), vnd(dem[1]));
    }

    @Transactional(readOnly = true)
    public PhieuThuViews.PhieuThu xem(String id) {
        TenantUserPrincipal p = nguoi();
        long ph = idPhieu(id);
        long branch = clbCuaPhieu(p.getActiveTenantId(), ph);
        if (!xemDuoc(p, branch) && !laNguoiThu(p, ph)) throw ProblemException.notFound("Không tìm thấy phiếu thu.");
        return doc(p, ph, false);
    }

    /**
     * Hợp đồng còn phải thu ở một CLB — để chọn khi lập phiếu. {@code q}: mã hợp đồng, tên hoặc SĐT khách.
     * Chỉ hợp đồng chưa đóng (chưa kích hoạt xong / chưa huỷ / chưa chấm dứt).
     */
    @Transactional(readOnly = true)
    public List<PhieuThuViews.HopDongConNo> hopDongConNo(String locationId, String q) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long branch = CaThuNganService.idBatBuoc(locationId, "locationId");
        if (!co(p, branch, QUYEN_THU)) throw new ProblemException(403, "Bạn không có quyền thu tiền ở CLB này.");
        String tim = LeadFlow.trimToNull(q);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        with tong as (
                          select k.id as hd, k.contract_no, o.id as order_id, o.customer_id, o.status,
                                 coalesce((select sum(oi.gross_amount) from order_items oi
                                            where oi.tenant_id = o.tenant_id and oi.order_id = o.id), 0) as tong,
                                 coalesce((select sum(case when x.direction = 'receipt' then x.amount else -x.amount end)
                                             from payments x where x.tenant_id = o.tenant_id and x.order_id = o.id
                                              and x.status = 'confirmed'), 0) as da_thu,
                                 coalesce((select sum(x.amount) from payments x where x.tenant_id = o.tenant_id
                                              and x.order_id = o.id and x.status = 'pending' and x.direction = 'receipt'), 0) as cho
                            from contracts k join orders o on o.tenant_id = k.tenant_id and o.id = k.order_id
                           where k.tenant_id = :t and o.branch_id = :b
                             and coalesce(k.workflow_status, 'draft') not in ('completed', 'void', 'terminated')
                        )
                        select tg.hd, tg.contract_no, c.id, c.full_name, c.phone, tg.tong, tg.da_thu,
                               case when tg.status = 'confirmed'
                                    then coalesce((select v.con_phai_tra - v.cho_xac_minh from v_cong_no_don v
                                                    where v.tenant_id = :t and v.order_id = tg.order_id), 0)
                                    else greatest(tg.tong - tg.da_thu - tg.cho, 0) end as con,
                               (select string_agg(oi.description_snapshot, ', ' order by oi.line_no) from order_items oi
                                 where oi.tenant_id = :t and oi.order_id = tg.order_id)
                          from tong tg left join customers c on c.tenant_id = :t and c.id = tg.customer_id
                         where (:q = '' or tg.contract_no ilike :tim or vfl_fold(c.full_name) like vfl_fold(:tim) or coalesce(c.phone, '') ilike :tim)
                         order by tg.hd desc
                         limit 100
                        """)
                .setParameter("t", t).setParameter("b", branch)
                .setParameter("q", tim == null ? "" : tim).setParameter("tim", "%" + (tim == null ? "" : tim) + "%")
                .getResultList();
        List<PhieuThuViews.HopDongConNo> kq = new ArrayList<>();
        for (Object[] r : rows) {
            long con = vnd(r[7]);
            if (con <= 0) continue;
            kq.add(new PhieuThuViews.HopDongConNo(str(r[0]), (String) r[1], str(r[2]), (String) r[3], (String) r[4],
                    String.valueOf(branch), vnd(r[5]), vnd(r[6]), con,
                    r[8] == null ? List.of() : List.of(((String) r[8]).split(", "))));
        }
        return kq;
    }

    /* ════════════════════════ Sửa ════════════════════════ */

    @Transactional
    public PhieuThuViews.PhieuThu sua(String id, PhieuThuViews.SuaPhieu in) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long ph = idPhieu(id);
        Object[] r = khoaPhieu(t, ph);
        long branch = ((Number) r[1]).longValue();
        long nguoiThu = ((Number) r[2]).longValue();
        if (!co(p, branch, QUYEN_THU) && !co(p, branch, QUYEN_QL)) {
            throw new ProblemException(403, "Bạn không có quyền sửa phiếu thu ở CLB này.");
        }
        if (nguoiThu != p.getUserId() && !co(p, branch, QUYEN_QL)) {
            throw new ProblemException(403, "Chỉ người lập phiếu hoặc Quản lý CLB mới sửa được phiếu này.");
        }
        PhieuThuViews.PhieuThu cu = doc(p, ph, false);
        if ("da-huy".equals(cu.trangThai())) throw ProblemException.conflict("Phiếu " + cu.soPhieu() + " đã huỷ.");
        if (!cu.suaDuoc()) {
            throw ProblemException.conflict("Phiếu " + cu.soPhieu() + " thuộc tháng kế toán đã chốt đối soát — không sửa được.");
        }
        if (in == null) throw ProblemException.badRequest("Thiếu nội dung sửa.");
        String ten = LeadFlow.trimToNull(in.nguoiNopTen());
        if (in.nguoiNopTen() != null && ten == null) {
            throw ProblemException.field(400, "Ghi tên người nộp.", "nguoiNopTen", "Tên người nộp không được trống.");
        }
        em.createNativeQuery("""
                        update phieu_thu
                           set payer_name = coalesce(nullif(:ten, ''), payer_name),
                               payer_phone = case when :doiSdt then nullif(:sdt, '') else payer_phone end,
                               ma_giao_dich = case when :doiGd then nullif(:gd, '') else ma_giao_dich end,
                               ghi_chu = case when :doiGc then nullif(:gc, '') else ghi_chu end,
                               updated_at = now()
                         where tenant_id = :t and id = :id
                        """)
                .setParameter("ten", ten == null ? "" : ten)
                .setParameter("doiSdt", in.nguoiNopSdt() != null).setParameter("sdt", strim(in.nguoiNopSdt()))
                .setParameter("doiGd", in.maGiaoDich() != null).setParameter("gd", strim(in.maGiaoDich()))
                .setParameter("doiGc", in.ghiChu() != null).setParameter("gc", strim(in.ghiChu()))
                .setParameter("t", t).setParameter("id", ph).executeUpdate();
        if (in.maGiaoDich() != null) {
            em.createNativeQuery("update payments set external_reference = nullif(:gd, ''), updated_at = now() "
                            + "where tenant_id = :t and phieu_thu_id = :ph")
                    .setParameter("gd", strim(in.maGiaoDich())).setParameter("t", t).setParameter("ph", ph).executeUpdate();
        }
        Map<String, Object> truoc = new LinkedHashMap<>();
        truoc.put("nguoiNop", cu.nguoiNopTen());
        truoc.put("sdt", cu.nguoiNopSdt());
        truoc.put("maGiaoDich", cu.maGiaoDich());
        truoc.put("ghiChu", cu.ghiChu());
        auditService.log("PhieuThu", ph, "UPDATE", truoc, in, branch);
        return doc(p, ph, false);
    }

    /* ════════════════════════ Huỷ (= "xoá") ════════════════════════ */

    /**
     * Yêu cầu huỷ cả phiếu: một yêu cầu huỷ (PAY-13) cho mỗi khoản thu còn hiệu lực của phiếu. Quản lý CLB
     * duyệt ở hàng chờ huỷ phiếu; khoản thu nào bị huỷ thì Quản lý CLB nhận cảnh báo.
     */
    @Transactional
    public PhieuThuViews.PhieuThu yeuCauHuy(String id, PhieuThuViews.LyDo in) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long ph = idPhieu(id);
        Object[] r = khoaPhieu(t, ph);
        long branch = ((Number) r[1]).longValue();
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.lyDo());
        if (lyDo == null) throw ProblemException.field(400, "Ghi lý do huỷ.", "lyDo", "Ghi lý do huỷ phiếu.");
        @SuppressWarnings("unchecked")
        List<Object> khoan = em.createNativeQuery("""
                        select x.id from payments x
                         where x.tenant_id = :t and x.phieu_thu_id = :ph and x.status in ('pending', 'confirmed')
                           and not exists (select 1 from payment_void_requests v
                                            where v.tenant_id = x.tenant_id and v.payment_id = x.id and v.status = 'pending')
                         order by x.id
                        """)
                .setParameter("t", t).setParameter("ph", ph).getResultList();
        if (khoan.isEmpty()) throw ProblemException.conflict("Phiếu không còn khoản thu nào huỷ được (đã huỷ hoặc đang chờ duyệt huỷ).");
        for (Object o : khoan) {
            huy.yeuCau(String.valueOf(((Number) o).longValue()), null,
                    new PosViews.LyDo("Huỷ phiếu " + r[3] + ": " + lyDo));
        }
        auditService.log("PhieuThu", ph, "VOID_REQUEST", null, Map.of("lyDo", lyDo, "soKhoan", khoan.size()), branch);
        return doc(p, ph, false);
    }

    /* ════════════════════════ In ════════════════════════ */

    /** In / in lại. Lần 2 trở đi là BẢN SAO và báo Quản lý CLB (SRS v2.2). */
    @Transactional
    public PhieuThuViews.PhieuThu in(String id) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long ph = idPhieu(id);
        Object[] r = khoaPhieu(t, ph);
        long branch = ((Number) r[1]).longValue();
        if (!co(p, branch, QUYEN_IN) && !co(p, branch, QUYEN_THU)) {
            throw new ProblemException(403, "Bạn không có quyền in phiếu thu ở CLB này.");
        }
        PhieuThuViews.PhieuThu hienTai = doc(p, ph, false);
        if ("da-huy".equals(hienTai.trangThai())) {
            throw new ProblemException(409, "Phiếu " + hienTai.soPhieu() + " đã huỷ — không in được nữa.", null, "PAYMENT_VOIDED");
        }
        int truoc = ((Number) r[4]).intValue();
        em.createNativeQuery("""
                        update phieu_thu set print_count = print_count + 1, last_printed_at = now(), last_printed_by = :u,
                                             updated_at = now()
                         where tenant_id = :t and id = :id
                        """)
                .setParameter("u", p.getUserId()).setParameter("t", t).setParameter("id", ph).executeUpdate();
        auditService.log("PhieuThu", ph, "PRINT", Map.of("lanIn", truoc), Map.of("lanIn", truoc + 1, "banSao", truoc > 0), branch);
        if (truoc > 0) {
            baoQuanLy(t, branch, p.getUserId(), "canh_bao.in_lai_phieu", "phieu_thu", ph,
                    "In lại phiếu thu " + r[3] + " (lần " + (truoc + 1) + ")",
                    "Người in: " + tenNguoi(t, p.getUserId()) + ". Bản in lại ghi BẢN SAO.");
        }
        return doc(p, ph, truoc > 0);
    }

    /** Bản dựng cho PDF — không tăng số lần in. */
    @Transactional(readOnly = true)
    public PhieuThuViews.PhieuThu choPdf(String id) {
        TenantUserPrincipal p = nguoi();
        long ph = idPhieu(id);
        long branch = clbCuaPhieu(p.getActiveTenantId(), ph);
        if (!xemDuoc(p, branch) && !laNguoiThu(p, ph)) throw ProblemException.notFound("Không tìm thấy phiếu thu.");
        Number lan = (Number) em.createNativeQuery("select print_count from phieu_thu where tenant_id = :t and id = :id")
                .setParameter("t", p.getActiveTenantId()).setParameter("id", ph).getSingleResult();
        return doc(p, ph, lan.intValue() > 1);
    }

    /**
     * Cảnh báo Quản lý CLB (người giữ PAYMENT_VOID_APPROVE tại CLB) — trừ chính người vừa làm. Đóng cảnh báo
     * cũ cùng loại của đối tượng trước, để mỗi lần xảy ra là một thông báo mới (ux_notifications_open_once).
     */
    public void baoQuanLy(long t, long branch, Long tru, String suKien, String loaiDoiTuong, long doiTuong,
                          String tieuDe, String noiDung) {
        thongBao.baoQuanLyClb(t, branch, tru, suKien, loaiDoiTuong, doiTuong, tieuDe, noiDung);
    }

    /* ════════════════════════ Dựng view ════════════════════════ */

    private PhieuThuViews.PhieuThu doc(TenantUserPrincipal p, long ph, boolean banSao) {
        long t = p.getActiveTenantId();
        List<?> hs = em.createNativeQuery("""
                        select ph.id, ph.so_phieu, ph.branch_id, b.code, b.name, b.address, b.phone,
                               ph.payer_customer_id, ph.payer_name, ph.payer_phone, ph.method, ph.ma_giao_dich,
                               ph.tong_tien, ph.loai_thanh_toan, ph.ghi_chu, ph.collected_by,
                               coalesce(eu.full_name, u.login), cast(floor(extract(epoch from ph.collected_at) * 1000) as bigint),
                               ph.print_count, cast(floor(extract(epoch from ph.last_printed_at) * 1000) as bigint),
                               coalesce(ei.full_name, ui.login), tn.name, cast(tn.settings as text),
                               to_char(ph.collected_at at time zone b.timezone, 'YYYY-MM'),
                               exists (select 1 from phieu_thu_anh_bill a where a.tenant_id = ph.tenant_id and a.phieu_thu_id = ph.id)
                          from phieu_thu ph
                          join branches b on b.tenant_id = ph.tenant_id and b.id = ph.branch_id
                          join tenants tn on tn.id = ph.tenant_id
                          join users u on u.tenant_id = ph.tenant_id and u.id = ph.collected_by
                          left join employees eu on eu.tenant_id = u.tenant_id and eu.id = u.employee_id
                          left join users ui on ui.tenant_id = ph.tenant_id and ui.id = ph.last_printed_by
                          left join employees ei on ei.tenant_id = ui.tenant_id and ei.id = ui.employee_id
                         where ph.tenant_id = :t and ph.id = :id
                        """)
                .setParameter("t", t).setParameter("id", ph).getResultList();
        if (hs.isEmpty()) throw ProblemException.notFound("Không tìm thấy phiếu thu.");
        Object[] h = (Object[]) hs.getFirst();

        @SuppressWarnings("unchecked")
        List<Object[]> ds = em.createNativeQuery("""
                        select x.id, x.receipt_no, k.id, k.contract_no, c.id, c.full_name,
                               (select string_agg(oi.description_snapshot, ', ' order by oi.line_no) from order_items oi
                                 where oi.tenant_id = x.tenant_id and oi.order_id = x.order_id),
                               (select pr.product_type from order_items oi
                                  join product_versions pv on pv.tenant_id = oi.tenant_id and pv.id = oi.product_version_id
                                  join products pr on pr.tenant_id = pv.tenant_id and pr.id = pv.product_id
                                 where oi.tenant_id = x.tenant_id and oi.order_id = x.order_id order by oi.line_no limit 1),
                               x.amount, x.status,
                               exists (select 1 from payment_void_requests v where v.tenant_id = x.tenant_id
                                         and v.payment_id = x.id and v.status = 'pending'),
                               x.doi_soat_trang_thai
                          from payments x
                          join orders o on o.tenant_id = x.tenant_id and o.id = x.order_id
                          left join contracts k on k.tenant_id = x.tenant_id and k.order_id = x.order_id
                          left join customers c on c.tenant_id = o.tenant_id and c.id = o.customer_id
                         where x.tenant_id = :t and x.phieu_thu_id = :id
                         order by x.id
                        """)
                .setParameter("t", t).setParameter("id", ph).getResultList();

        /* Nhóm tiền theo dòng của mẫu: Phí hội viên / Huấn luyện viên riêng / Phí khác — theo phân bổ của khoản
           thu xuống dòng đơn (khoản đã huỷ không tính). */
        @SuppressWarnings("unchecked")
        List<Object[]> nhom = em.createNativeQuery("""
                        select case when pr.product_type = 'pt_package' then 'pt'
                                    when pr.product_type in ('membership', 'class_pack', 'day_pass', 'pool_ticket') then 'hoi-vien'
                                    else 'khac' end,
                               sum(a.gross_amount), sum(a.net_amount), sum(a.tax_amount)
                          from payments x
                          join payment_allocations a on a.tenant_id = x.tenant_id and a.payment_id = x.id
                          join order_items oi on oi.tenant_id = a.tenant_id and oi.id = a.order_item_id
                          join product_versions pv on pv.tenant_id = oi.tenant_id and pv.id = oi.product_version_id
                          join products pr on pr.tenant_id = pv.tenant_id and pr.id = pv.product_id
                         where x.tenant_id = :t and x.phieu_thu_id = :id and x.status <> 'void'
                         group by 1
                        """)
                .setParameter("t", t).setParameter("id", ph).getResultList();
        long hoiVien = 0, pt = 0, khac = 0, truocThue = 0, thue = 0;
        for (Object[] n : nhom) {
            long g = vnd(n[1]);
            switch ((String) n[0]) {
                case "pt" -> pt += g;
                case "hoi-vien" -> hoiVien += g;
                default -> khac += g;
            }
            truocThue += vnd(n[2]);
            thue += vnd(n[3]);
        }

        List<PhieuThuViews.Dong> dong = new ArrayList<>();
        int soHuy = 0, soCho = 0;
        long conHieuLuc = 0;
        Set<String> loaiThe = new LinkedHashSet<>();
        for (Object[] d : ds) {
            String st = (String) d[9];
            String tt = switch (st) {
                case "confirmed" -> "da-xac-nhan";
                case "pending" -> "cho-xac-nhan";
                case "failed" -> "that-bai";
                default -> "da-huy";
            };
            if ("void".equals(st) || "failed".equals(st)) soHuy++;
            else conHieuLuc += vnd(d[8]);
            if ("pending".equals(st)) soCho++;
            String loaiSp = (String) d[7];
            String nhomDong = "pt_package".equals(loaiSp) ? "pt"
                    : (loaiSp != null && List.of("membership", "class_pack", "day_pass", "pool_ticket").contains(loaiSp))
                    ? "hoi-vien" : "khac";
            if (d[6] != null && !"void".equals(st)) loaiThe.add((String) d[6]);
            dong.add(new PhieuThuViews.Dong(str(d[0]), (String) d[1], str(d[2]), (String) d[3], str(d[4]),
                    (String) d[5], (String) d[6], nhomDong, vnd(d[8]), tt, Boolean.TRUE.equals(d[10]), (String) d[11]));
        }
        /* Phân bổ thiếu (dữ liệu cũ) → phần chưa vào nhóm dồn về "Phí khác" để tổng các dòng = tổng phiếu. */
        long daNhom = hoiVien + pt + khac;
        if (daNhom < conHieuLuc) khac += conHieuLuc - daNhom;
        if (truocThue + thue != conHieuLuc) {
            truocThue = conHieuLuc - thue;
        }
        String trangThai = ds.isEmpty() ? "da-xac-nhan"
                : soHuy == ds.size() ? "da-huy"
                : soHuy > 0 ? "huy-mot-phan"
                : soCho > 0 ? "cho-xac-nhan" : "da-xac-nhan";

        long branch = ((Number) h[2]).longValue();
        boolean thangDaChot = !em.createNativeQuery(
                        "select 1 from doi_soat_thang where tenant_id = :t and branch_id = :b and ky = :ky")
                .setParameter("t", t).setParameter("b", branch).setParameter("ky", h[23]).getResultList().isEmpty();

        JsonNode party = docParty((String) h[22]);
        String tenTenant = (String) h[21];
        TienViews.CongTy congTy = new TienViews.CongTy(chuoi(party, "brandName", tenTenant),
                chuoi(party, "legalName", tenTenant), chuoi(party, "taxCode", null), chuoi(party, "address", null),
                chuoi(party, "phone", null));
        long tong = "da-huy".equals(trangThai) ? vnd(h[12]) : conHieuLuc;
        return new PhieuThuViews.PhieuThu(str(h[0]), (String) h[1],
                new TienViews.Clb(String.valueOf(branch), (String) h[3], (String) h[4], (String) h[5], (String) h[6]),
                congTy, str(h[7]), (String) h[8], (String) h[9], PT_RA.getOrDefault((String) h[10], "khac"),
                (String) h[11], tong, (String) h[13], (String) h[14], trangThai, str(h[15]), (String) h[16],
                CaThuNganService.isoMs(h[17]), ((Number) h[18]).intValue(), CaThuNganService.isoMs(h[19]),
                (String) h[20], banSao, dong, hoiVien, pt, khac, truocThue, thue, SoThanhChu.dong(tong),
                new ArrayList<>(loaiThe), !"da-huy".equals(trangThai) && !thangDaChot, Boolean.TRUE.equals(h[24]));
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private static long idPhieu(String id) {
        Long v = LeadFlow.parseIdOrNull(id);
        if (v == null) throw ProblemException.notFound("Không tìm thấy phiếu thu.");
        return v;
    }

    private long clbCuaPhieu(long t, long ph) {
        List<?> r = em.createNativeQuery("select branch_id from phieu_thu where tenant_id = :t and id = :id")
                .setParameter("t", t).setParameter("id", ph).getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy phiếu thu.");
        return ((Number) r.getFirst()).longValue();
    }

    private boolean laNguoiThu(TenantUserPrincipal p, long ph) {
        return !em.createNativeQuery("select 1 from phieu_thu where tenant_id = :t and id = :id and collected_by = :u")
                .setParameter("t", p.getActiveTenantId()).setParameter("id", ph).setParameter("u", p.getUserId())
                .getResultList().isEmpty();
    }

    /** Khoá dòng phiếu. Cột: id, branch_id, collected_by, so_phieu, print_count. */
    private Object[] khoaPhieu(long t, long ph) {
        List<?> r = em.createNativeQuery("""
                        select id, branch_id, collected_by, so_phieu, print_count from phieu_thu
                         where tenant_id = :t and id = :id for update
                        """)
                .setParameter("t", t).setParameter("id", ph).getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy phiếu thu.");
        return (Object[]) r.getFirst();
    }

    private String tenNguoi(long t, long u) {
        List<?> r = em.createNativeQuery("""
                        select coalesce(e.full_name, u.login) from users u
                          left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                         where u.tenant_id = :t and u.id = :u
                        """)
                .setParameter("t", t).setParameter("u", u).getResultList();
        return r.isEmpty() ? "" : String.valueOf(r.getFirst());
    }

    private JsonNode docParty(String settings) {
        if (settings == null || settings.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(settings).path("contract").path("party");
        } catch (Exception e) {
            log.warn("settings của tenant không đọc được — phiếu thu in tên tenant");
            return objectMapper.createObjectNode();
        }
    }

    private static String chuoi(JsonNode n, String khoa, String macDinh) {
        JsonNode v = n == null ? null : n.get(khoa);
        if (v == null || v.isNull() || v.asText().isBlank()) return macDinh;
        return v.asText().trim();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(((Number) o).longValue());
    }

    private static String strim(String s) {
        return s == null ? "" : s.trim();
    }

    static long vnd(Object o) {
        if (o == null) return 0L;
        if (o instanceof BigDecimal b) return b.setScale(0, RoundingMode.HALF_UP).longValueExact();
        return ((Number) o).longValue();
    }
}
