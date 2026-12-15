package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.dto.lopnhom.LopNhomViews;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.dto.tien.PhieuThuViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.baocao.BaoCaoChotNgayService;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.service.lopnhom.LopNhomService;
import vn.vfl.crm.service.pos.HuyPhieuThuService;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.service.thongbao.ThongBaoJobService;
import vn.vfl.crm.service.tien.DoiSoatThangService;
import vn.vfl.crm.service.tien.PhieuThuService;
import vn.vfl.crm.service.tien.pdf.PhieuThuPdfService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Chỉnh sửa sau demo 24/10/2026 (SRS v2.2, V46) trên DB thật: phiếu thu nhiều hợp đồng xác nhận ngay (PAY-22),
 * in lại / huỷ báo Quản lý CLB, đối soát tháng (PAY-23), buổi tặng PT (PTB-02), lớp nhóm (CLS-01…03),
 * báo cáo chốt ngày (RPT-09), cảnh báo hội viên (MEM-16).
 */
@RequiresTestDatabase
@DisplayName("Sau demo 24/10: phiếu thu, đối soát tháng, buổi tặng, lớp nhóm, báo cáo ngày, cảnh báo")
class SauDemoIT {

    /** PNG 1×1 — ảnh bill nhỏ nhất hợp lệ. */
    private static final String ANH_PNG = "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";


    private static final long TENANT = 991L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private PhieuThuService phieuThu;
    @Autowired private PhieuThuPdfService pdf;
    @Autowired private DoiSoatThangService doiSoat;
    @Autowired private HuyPhieuThuService huy;
    @Autowired private HopDongCommandService hopDongCommand;
    @Autowired private vn.vfl.crm.service.catalog.sanpham.SanPhamCommandService sanPhamCommand;
    @Autowired private LichPtService lichPt;
    @Autowired private LopNhomService lopNhom;
    @Autowired private BaoCaoChotNgayService baoCao;
    @Autowired private ThongBaoJobService thongBaoJob;

    private CustomerScopeFixtures world;
    private long admin;
    private long quanLy;
    private long b1;
    private long khach1;
    private long khach2;
    private long dichVu;
    private int soDon;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t991");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        quanLy = world.userId(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        b1 = world.branch1(TENANT);
        khach1 = world.customerAtB1(TENANT);
        khach2 = world.customerAtB2(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'PT991', 'PT', true, now(), now()) RETURNING id");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    // ═══════════════════════════════ PAY-22 / PAY-23 ═══════════════════════════════

    @Test
    @DisplayName("PAY-22: một phiếu BN- cho hai hợp đồng của hai khách, xác nhận ngay; in lại / huỷ báo Quản lý CLB")
    void phieuThuNhieuHopDong() throws Exception {
        long pv = sanPham("SP-991", "membership");
        long hd1 = hopDong(khach1, pv, "HD-991-1");
        long hd2 = hopDong(khach2, pv, "HD-991-2");

        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        var conNo = phieuThu.hopDongConNo(String.valueOf(b1), null);
        assertThat(conNo).extracting(PhieuThuViews.HopDongConNo::maHopDong).contains("HD-991-1", "HD-991-2");

        var lap = new PhieuThuViews.LapPhieu(String.valueOf(b1), String.valueOf(khach1), null, null, "chuyen-khoan",
                "FT991", "Trả hộ", List.of(new PhieuThuViews.DongLap(String.valueOf(hd1), 300_000L),
                new PhieuThuViews.DongLap(String.valueOf(hd2), 400_000L)), "k-991-1");
        PhieuThuViews.PhieuThu ph = phieuThu.lap(lap, null);
        assertThat(ph.soPhieu()).matches("BN-t991-b1-\\d{4}");
        assertThat(ph.coAnhBill()).isFalse();
        assertThat(ph.tongTien()).isEqualTo(700_000L);
        assertThat(ph.trangThai()).isEqualTo("da-xac-nhan");
        assertThat(ph.loaiThanhToan()).isEqualTo("dat_coc");
        assertThat(ph.dong()).hasSize(2).allMatch(d -> "da-xac-nhan".equals(d.trangThai()));
        assertThat(ph.phiHoiVien()).isEqualTo(700_000L);
        assertThat(ph.bangChu()).isNotBlank();
        // Gửi lại cùng khoá → đúng phiếu cũ.
        assertThat(phieuThu.lap(lap, null).id()).isEqualTo(ph.id());
        // Màn Hợp đồng cũng phải chặn thu vượt, không tách phần dư thành yêu cầu hoàn.
        assertThatThrownBy(() -> hopDongCommand.thuTien(hd1,
                new HopDongCommandService.ThuTien(800_000L, "chuyen-khoan", null), "k-991-hop-dong-vuot"))
                .hasMessageContaining("AMOUNT_EXCEEDS_OUTSTANDING");
        // Vượt số còn phải thu ở phiếu nhiều hợp đồng → chặn.
        assertThatThrownBy(() -> phieuThu.lap(new PhieuThuViews.LapPhieu(String.valueOf(b1), null, "Khách lẻ", null,
                "the", null, null, List.of(new PhieuThuViews.DongLap(String.valueOf(hd1), 5_000_000L)), "k-991-2"), null))
                .hasMessageContaining("AMOUNT_EXCEEDS_OUTSTANDING");
        // Lần thu sau của hợp đồng 1 là "TT phần thiếu".
        // Số biên nhận gõ theo cuống giấy (chỉ phần số) + ảnh bill quẹt thẻ.
        var ph2 = phieuThu.lap(new PhieuThuViews.LapPhieu(String.valueOf(b1), null, "C1", null, "the", null, null,
                List.of(new PhieuThuViews.DongLap(String.valueOf(hd1), 100_000L)), "k-991-3", "57", ANH_PNG), null);
        assertThat(ph2.loaiThanhToan()).isEqualTo("thanh_toan_phan_thieu");
        assertThat(ph2.soPhieu()).isEqualTo("BN-t991-b1-0057");
        assertThat(ph2.coAnhBill()).isTrue();
        assertThat(phieuThu.anhBill(ph2.id()).loai()).isEqualTo("image/png");
        // Số kế tiếp đi sau số lớn nhất đã dùng; số đã dùng báo trùng (cả khi gõ đủ tiền tố, khác hoa thường).
        var kiem = phieuThu.soBienNhan(String.valueOf(b1), "bn-T991-B1-0057");
        assertThat(kiem.goiY()).isEqualTo("BN-t991-b1-0058");
        assertThat(kiem.trung()).isTrue();
        assertThat(kiem.phieuTrungSo()).isEqualTo("BN-t991-b1-0057");
        assertThat(phieuThu.soBienNhan(String.valueOf(b1), "GD12").loi()).isNotNull();
        assertThatThrownBy(() -> phieuThu.lap(new PhieuThuViews.LapPhieu(String.valueOf(b1), null, "C1", null, "the",
                null, null, List.of(new PhieuThuViews.DongLap(String.valueOf(hd2), 10_000L)), "k-991-trung", "0057",
                null), null))
                .hasMessageContaining("Số biên nhận đã dùng");

        // Bộ lọc 04/11/2026: loại thanh toán, khoảng tiền, người thu, khung giờ trong ngày (kể cả qua nửa đêm).
        java.util.function.Function<PhieuThuService.BoLocThem, List<String>> loc = bt ->
                phieuThu.danhSach(String.valueOf(b1), null, null, null, null, null, bt, null, null).items().stream()
                        .map(PhieuThuViews.PhieuThu::soPhieu).toList();
        assertThat(loc.apply(new PhieuThuService.BoLocThem(null, null, "dat_coc", null, null, null)))
                .containsExactly(ph.soPhieu());
        assertThat(loc.apply(new PhieuThuService.BoLocThem(null, null, "thanh-toan-phan-thieu", null, null, null)))
                .containsExactly(ph2.soPhieu());
        assertThat(loc.apply(new PhieuThuService.BoLocThem(null, null, null, null, 500_000L, null)))
                .containsExactly(ph.soPhieu());
        assertThat(loc.apply(new PhieuThuService.BoLocThem(null, null, null, null, null, 500_000L)))
                .containsExactly(ph2.soPhieu());
        assertThat(loc.apply(new PhieuThuService.BoLocThem(null, null, null, ph.nguoiThuId(), null, null)))
                .containsExactlyInAnyOrder(ph.soPhieu(), ph2.soPhieu());
        assertThat(loc.apply(new PhieuThuService.BoLocThem(null, null, null, "999999999", null, null))).isEmpty();
        long phut = soLong("SELECT (extract(hour FROM ph.collected_at AT TIME ZONE b.timezone) * 60"
                + " + extract(minute FROM ph.collected_at AT TIME ZONE b.timezone))::bigint FROM phieu_thu ph"
                + " JOIN branches b ON b.tenant_id = ph.tenant_id AND b.id = ph.branch_id WHERE ph.id = " + ph.id());
        String gio = String.format("%02d:%02d", phut / 60, phut % 60);
        String sau = String.format("%02d:%02d", ((phut + 1) % 1440) / 60, ((phut + 1) % 1440) % 60);
        String truoc = String.format("%02d:%02d", ((phut + 1439) % 1440) / 60, ((phut + 1439) % 1440) % 60);
        assertThat(loc.apply(new PhieuThuService.BoLocThem(gio, gio, null, null, null, null))).contains(ph.soPhieu());
        // Khung "phút sau → phút trước" bao trọn ngày TRỪ đúng phút thu phiếu 1 (đi qua nửa đêm).
        assertThat(loc.apply(new PhieuThuService.BoLocThem(sau, truoc, null, null, null, null))).doesNotContain(ph.soPhieu());
        assertThatThrownBy(() -> loc.apply(new PhieuThuService.BoLocThem("25:00", null, null, null, null, null)))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class);

        // Sửa phần không đụng tiền.
        var sua = phieuThu.sua(ph.id(), new PhieuThuViews.SuaPhieu("Nguyễn Văn Nộp", "0909", null, "Đã sửa"));
        assertThat(sua.nguoiNopTen()).isEqualTo("Nguyễn Văn Nộp");
        assertThat(sua.ghiChu()).isEqualTo("Đã sửa");

        // In lần 1 không báo; in lại báo Quản lý CLB.
        assertThat(phieuThu.in(ph.id()).banSao()).isFalse();
        assertThat(phieuThu.in(ph.id()).banSao()).isTrue();
        assertThat(soThongBao("canh_bao.in_lai_phieu", quanLy)).isEqualTo(1);
        assertThat(pdf.in(phieuThu.choPdf(ph.id()))).isNotEmpty();

        // Huỷ phiếu: một yêu cầu cho mỗi khoản; Quản lý duyệt → khoản huỷ, báo Quản lý khác (ở đây: admin).
        var choHuy = phieuThu.yeuCauHuy(ph2.id(), new PhieuThuViews.LyDo("Nhập sai"));
        assertThat(choHuy.dong()).allMatch(PhieuThuViews.Dong::choDuyetHuy);
        long yeuCau = soLong("SELECT id FROM payment_void_requests WHERE tenant_id = " + TENANT + " AND status = 'pending'");
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR));
        huy.duyet(String.valueOf(yeuCau), new PosViews.GhiChu("OK"));
        assertThat(phieuThu.xem(ph2.id()).trangThai()).isEqualTo("da-huy");
        assertThat(soThongBao("canh_bao.huy_phieu", admin)).isEqualTo(1);

        // Đợt 8b — phân trang trong SQL: total / tongTien theo bộ lọc, trang không chồng nhau, lọc trạng thái.
        var haiPhieu = new PhieuThuService.BoLocThem(null, null, null, ph.nguoiThuId(), null, null);
        var tr1 = phieuThu.danhSach(String.valueOf(b1), null, null, null, null, null, haiPhieu, 1, 1);
        var tr2 = phieuThu.danhSach(String.valueOf(b1), null, null, null, null, null, haiPhieu, 2, 1);
        assertThat(tr1.total()).isEqualTo(2);
        assertThat(tr1.totalPages()).isEqualTo(2);
        assertThat(tr1.items()).hasSize(1);
        assertThat(tr2.items()).hasSize(1);
        assertThat(List.of(tr1.items().getFirst().soPhieu(), tr2.items().getFirst().soPhieu()))
                .containsExactlyInAnyOrder(ph.soPhieu(), ph2.soPhieu());
        assertThat(tr1.tongTien()).as("phiếu đã huỷ không cộng vào tổng").isEqualTo(phieuThu.xem(ph.id()).tongTien());
        var daHuy = phieuThu.danhSach(String.valueOf(b1), null, null, null, "da-huy", null, haiPhieu, 1, 20);
        assertThat(daHuy.total()).isEqualTo(1);
        assertThat(daHuy.items()).extracting(PhieuThuViews.PhieuThu::soPhieu).containsExactly(ph2.soPhieu());
        assertThat(phieuThu.danhSach(String.valueOf(b1), null, null, null, null, null, haiPhieu, 1, 500).pageSize())
                .as("pageSize kẹp trong 1..100").isEqualTo(100);
    }

    @Test
    @DisplayName("S-15: activation threshold by minimum amount, set in bulk; percent mode clears it")
    void activationMinAmountInBulk() throws Exception {
        long pv = sanPham("SP-991-NK", "membership");
        long cheap = sanPham("SP-991-RE", "membership");
        sql("UPDATE product_versions SET list_price_gross = 200000 WHERE id = " + cheap);
        long hd = hopDong(khach1, pv, "HD-991-NK");
        String productId = String.valueOf(soLong("SELECT product_id FROM product_versions WHERE id = " + pv));
        String cheapId = String.valueOf(soLong("SELECT product_id FROM product_versions WHERE id = " + cheap));
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        var empty = new vn.vfl.crm.dto.sales.HopDongViews.LuuLichTraGop(List.of());

        var result = sanPhamCommand.setActivationThreshold(new vn.vfl.crm.dto.sanpham.SanPhamCommands
                .ActivationThresholdInput(List.of(productId, cheapId), "amount", 300_000L, null));
        assertThat(result.updated()).isEqualTo(1);
        assertThat(result.skipped()).extracting(vn.vfl.crm.dto.sanpham.SanPhamViews.SkippedProduct::productId)
                .as("the minimum amount is above this product's price").containsExactly(cheapId);
        assertThat(hopDongCommand.luuLichTraGop(hd, empty).nguongPhatHanh()).isEqualTo(300_000L);

        sanPhamCommand.setActivationThreshold(new vn.vfl.crm.dto.sanpham.SanPhamCommands
                .ActivationThresholdInput(List.of(productId), "percent", null, 50));
        assertThat(soLong("SELECT count(*) FROM product_versions WHERE activation_min_amount IS NOT NULL AND id = " + pv))
                .isZero();
        assertThat(hopDongCommand.luuLichTraGop(hd, empty).nguongPhatHanh()).isEqualTo(500_000L);

        assertThatThrownBy(() -> sanPhamCommand.setActivationThreshold(new vn.vfl.crm.dto.sanpham.SanPhamCommands
                .ActivationThresholdInput(List.of(), "amount", null, null))).isInstanceOf(ProblemException.class);
    }

    @Test
    @DisplayName("03/11 đặt cọc / trả góp: ngưỡng theo % của gói, lịch kỳ góp (kiểm tổng, tình trạng), quá hạn báo Sale")
    void datCocTraGop() throws Exception {
        long pv = sanPham("SP-991-TG", "membership");
        long hd = hopDong(khach1, pv, "HD-991-TG");
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));

        // Gói đòi thu đủ (100%): ngưỡng = tổng hợp đồng.
        assertThat(hopDongCommand.luuLichTraGop(hd, new vn.vfl.crm.dto.sales.HopDongViews.LuuLichTraGop(List.of()))
                .nguongPhatHanh()).isEqualTo(1_000_000L);
        sql("UPDATE product_versions SET activation_payment_ratio = 0.3 WHERE id = " + pv);

        LocalDate homNay = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        // Tổng các kỳ khác tổng hợp đồng → từ chối.
        assertThatThrownBy(() -> hopDongCommand.luuLichTraGop(hd, lich(homNay.minusDays(40), 300_000L,
                homNay.minusDays(10), 600_000L))).hasMessageContaining("phải bằng tổng hợp đồng");
        // Hạn không tăng dần → từ chối.
        assertThatThrownBy(() -> hopDongCommand.luuLichTraGop(hd, lich(homNay.minusDays(10), 300_000L,
                homNay.minusDays(40), 700_000L))).hasMessageContaining("sau kỳ trước");

        var sau = hopDongCommand.luuLichTraGop(hd, lich(homNay.minusDays(40), 300_000L, homNay.minusDays(10), 700_000L));
        assertThat(sau.nguongPhatHanh()).as("30% của 1.000.000").isEqualTo(300_000L);
        assertThat(sau.lichTraGop()).extracting(vn.vfl.crm.dto.sales.HopDongViews.KyTraGop::loai)
                .containsExactly("deposit", "final");
        assertThat(sau.lichTraGop()).extracting(vn.vfl.crm.dto.sales.HopDongViews.KyTraGop::trangThai)
                .containsExactly("qua-han", "qua-han");

        // Kỳ quá hạn chưa thu → Sale (ở đây: người giữ LEAD_ASSIGN, đơn chưa gán người bán) nhận thông báo.
        thongBaoJob.sinh(TENANT);
        assertThat(soThongBao("hop_dong.tra_gop_qua_han", admin)).isEqualTo(1);

        // Bỏ lịch → hết quá hạn, thông báo tự đóng.
        assertThat(hopDongCommand.luuLichTraGop(hd, new vn.vfl.crm.dto.sales.HopDongViews.LuuLichTraGop(List.of()))
                .lichTraGop()).isEmpty();
        thongBaoJob.sinh(TENANT);
        assertThat(soThongBao("hop_dong.tra_gop_qua_han", admin)).isZero();
    }

    private static vn.vfl.crm.dto.sales.HopDongViews.LuuLichTraGop lich(LocalDate han1, long tien1,
                                                                       LocalDate han2, long tien2) {
        return new vn.vfl.crm.dto.sales.HopDongViews.LuuLichTraGop(List.of(
                new vn.vfl.crm.dto.sales.HopDongViews.KyNhap(han1.toString(), tien1, null),
                new vn.vfl.crm.dto.sales.HopDongViews.KyNhap(han2.toString(), tien2, null)));
    }

    @Test
    @DisplayName("PAY-23: kế toán đánh dấu khớp / lệch (lệch báo Quản lý), chốt tháng; tháng đã chốt không sửa phiếu")
    void doiSoatThang() throws Exception {
        long pv = sanPham("SP-991B", "membership");
        long hd1 = hopDong(khach1, pv, "HD-991-3");
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        var ph = phieuThu.lap(new PhieuThuViews.LapPhieu(String.valueOf(b1), String.valueOf(khach1), null, null,
                "chuyen-khoan", null, null, List.of(new PhieuThuViews.DongLap(String.valueOf(hd1), 200_000L)),
                "k-991-4"), null);
        var ph2 = phieuThu.lap(new PhieuThuViews.LapPhieu(String.valueOf(b1), String.valueOf(khach1), null, null,
                "the", null, null, List.of(new PhieuThuViews.DongLap(String.valueOf(hd1), 100_000L)),
                "k-991-5"), null);
        String ky = YearMonth.now(VN).toString();
        var bang = doiSoat.bang(String.valueOf(b1), ky);
        assertThat(bang.soChua()).isEqualTo(2);
        assertThat(bang.tong()).extracting(PhieuThuViews.TongPhuongThuc::phuongThuc).contains("chuyen-khoan", "the");

        assertThatThrownBy(() -> doiSoat.chot(new PhieuThuViews.ChotThang(String.valueOf(b1), ky, null)))
                .hasMessageContaining("chưa đối soát");
        assertThatThrownBy(() -> doiSoat.danhDau(String.valueOf(b1),
                new PhieuThuViews.DanhDau(List.of(ph2.dong().getFirst().khoanThuId()), "lech", null)))
                .isInstanceOf(ProblemException.class);

        doiSoat.danhDau(String.valueOf(b1), new PhieuThuViews.DanhDau(List.of(ph.dong().getFirst().khoanThuId()), "khop", null));
        bang = doiSoat.danhDau(String.valueOf(b1), new PhieuThuViews.DanhDau(
                List.of(ph2.dong().getFirst().khoanThuId()), "lech", "Không thấy trên máy POS"));
        assertThat(bang.soKhop()).isEqualTo(1);
        assertThat(bang.soLech()).isEqualTo(1);
        assertThat(soThongBao("canh_bao.doi_soat_lech", quanLy)).isEqualTo(1);

        bang = doiSoat.chot(new PhieuThuViews.ChotThang(String.valueOf(b1), ky, "Chốt"));
        assertThat(bang.daChot()).isTrue();
        assertThat(phieuThu.xem(ph.id()).suaDuoc()).isFalse();
        assertThatThrownBy(() -> phieuThu.sua(ph.id(), new PhieuThuViews.SuaPhieu(null, null, null, "x")))
                .hasMessageContaining("đã chốt");
        assertThatThrownBy(() -> doiSoat.danhDau(String.valueOf(b1),
                new PhieuThuViews.DanhDau(List.of(ph.dong().getFirst().khoanThuId()), "bo", null)))
                .hasMessageContaining("đã chốt");
    }

    // ═══════════════════════════════ PTB-02 loại hình ═══════════════════════════════

    @Test
    @DisplayName("PTB-02: gift sessions are booked first, then paid sessions of the package")
    void buoiTang() throws Exception {
        long pv = sanPham("PT-991", "pt_package");
        long[] g = goi(khach1, pv, "now() + interval '60 day'", 10, 1);
        long hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        sql("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT + ", 'PT', 'PT') ON CONFLICT DO NOTHING");
        sql("INSERT INTO employee_job_roles (tenant_id, employee_id, job_role_id, branch_id, valid_from)"
                + " SELECT " + TENANT + ", " + hlv + ", id, " + b1 + ", current_date - 30 FROM job_roles"
                + " WHERE tenant_id = " + TENANT + " AND code = 'PT'");
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        LocalDate mai = LocalDate.now(VN).plusDays(1);

        var goiPt = lichPt.goiPt(String.valueOf(b1), null, null, false).stream()
                .filter(x -> x.entitlementId().equals(String.valueOf(g[3]))).findFirst().orElseThrow();
        assertThat(goiPt.buoiTang()).isEqualTo(1);
        assertThat(goiPt.buoiTangConLai()).isEqualTo(1);

        // Staff ask for a paid session, the server still uses the gift one first.
        var buoi = lichPt.datLich(new LichPtViews.DatLich(String.valueOf(g[3]), null, String.valueOf(hlv),
                mai.atTime(9, 0).atZone(VN).toOffsetDateTime().toString(), 60, null, null, "goi"));
        assertThat(buoi.loaiBuoi()).isEqualTo("tang");
        // Gift sessions used up: the next booking takes a paid session.
        assertThat(lichPt.datLich(new LichPtViews.DatLich(String.valueOf(g[3]), null, String.valueOf(hlv),
                mai.atTime(13, 0).atZone(VN).toOffsetDateTime().toString(), 60, null, null, null)).loaiBuoi())
                .isEqualTo("goi");
        // Cancelling the gift booking gives the gift session back.
        lichPt.huy(buoi.id(), new LichPtViews.GhiChu("CLB đổi lịch HLV", true));
        assertThat(lichPt.datLich(new LichPtViews.DatLich(String.valueOf(g[3]), null, String.valueOf(hlv),
                mai.atTime(15, 0).atZone(VN).toOffsetDateTime().toString(), 60, null, null, null)).loaiBuoi())
                .isEqualTo("tang");
    }

    // ═══════════════════════════════ CLS-01…03 ═══════════════════════════════

    @Test
    @DisplayName("CLS: tạo lớp sinh buổi; đăng ký cần gói hội viên có lớp nhóm đang hiệu lực, không vượt sĩ số")
    void lopNhom() throws Exception {
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        var dm = lopNhom.luuDanhMuc(null, new LopNhomViews.LuuDanhMuc("Yoga 991", null));
        var st = lopNhom.taoStudio(new LopNhomViews.LuuStudio(String.valueOf(b1), "S991", "Studio 991", 20));
        long hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        long keToan = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT);
        LocalDate homNay = LocalDate.now(VN);

        // Danh sách HLV chỉ gồm HLV (vai trò COACH / vị trí PT), không phải mọi nhân viên của CLB.
        assertThat(lopNhom.hlv(String.valueOf(b1))).extracting(LopNhomViews.Hlv::id)
                .contains(String.valueOf(hlv)).doesNotContain(String.valueOf(keToan));
        assertThatThrownBy(() -> lopNhom.taoLop(new LopNhomViews.LuuLop("Kế toán dạy", dm.id(), String.valueOf(b1),
                String.valueOf(keToan), st.id(), 5, homNay.toString(), homNay.plusDays(27).toString(), "06:00", 60,
                List.of(1), null))).hasMessageContaining("HLV không hợp lệ");

        var lop = lopNhom.taoLop(new LopNhomViews.LuuLop("Yoga sáng", dm.id(), String.valueOf(b1), String.valueOf(hlv),
                st.id(), 1, homNay.toString(), homNay.plusDays(27).toString(), "23:30", 60, List.of(1, 3, 5), null));
        assertThat(lop.thu()).containsExactly(1, 3, 5);
        assertThat(lop.soBuoiConLai()).isBetween(11, 13);
        assertThat(lopNhom.buoi(String.valueOf(b1), homNay.toString(), homNay.plusDays(6).toString(), lop.id()))
                .hasSizeBetween(2, 4);

        // Trùng HLV: lớp khác cùng giờ, cùng HLV.
        assertThatThrownBy(() -> lopNhom.taoLop(new LopNhomViews.LuuLop("Trùng", dm.id(), String.valueOf(b1),
                String.valueOf(hlv), st.id(), 5, homNay.toString(), homNay.plusDays(27).toString(), "23:30", 30,
                List.of(1, 3, 5), null))).hasMessageContaining("Trùng");

        // Chưa có gói hội viên → NOT_ELIGIBLE.
        assertThatThrownBy(() -> lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach1))))
                .hasMessageContaining("NOT_ELIGIBLE");
        // Gói chỉ Gym (chỉ quyền vào cửa) → không đăng ký lớp được (RV-Q108).
        long pv = sanPham("SP-991C", "membership");
        long[] g1 = goi(khach1, pv, "now() + interval '60 day'", 0, 0);
        quyenLoi(g1, "access");
        assertThatThrownBy(() -> lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach1))))
                .hasMessageContaining("NOT_ELIGIBLE")
                .satisfies(e -> assertThat(((ProblemException) e).getErrors().toString()).contains("chỉ có Gym"));
        assertThat(lopNhom.hoiVienHopLe(String.valueOf(b1), null)).extracting(LopNhomViews.HoiVienChon::khachId)
                .doesNotContain(String.valueOf(khach1));
        // Gym + Class.
        quyenLoi(g1, "class");
        quyenLoi(goi(khach2, pv, "now() + interval '60 day'", 0, 0), "class");
        assertThat(lopNhom.hoiVienHopLe(String.valueOf(b1), null)).extracting(LopNhomViews.HoiVienChon::khachId)
                .contains(String.valueOf(khach1));
        var dk = lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach1)));
        assertThat(dk.trangThai()).isEqualTo("registered");
        assertThatThrownBy(() -> lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach2))))
                .hasMessageContaining("CLASS_FULL");
        lopNhom.huyDangKy(dk.id(), null);
        assertThat(lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach2))).trangThai())
                .isEqualTo("registered");

        // V66 — đăng ký từng buổi. Sĩ số 1: khoach2 đang giữ chỗ cả khoá nên mọi buổi đều đầy.
        assertThat(lop.hanHuyPhut()).isEqualTo(120);
        var buoi = lopNhom.buoi(String.valueOf(b1), homNay.plusDays(1).toString(), homNay.plusDays(14).toString(), lop.id());
        String buoiA = buoi.get(0).id();
        String buoiB = buoi.get(1).id();
        assertThatThrownBy(() -> lopNhom.taoDangKyBuoi(buoiA, new LopNhomViews.TaoDangKy(String.valueOf(khach1))))
                .hasMessageContaining("CLASS_FULL");
        assertThatThrownBy(() -> lopNhom.taoDangKyBuoi(buoiA, new LopNhomViews.TaoDangKy(String.valueOf(khach2))))
                .hasMessageContaining("cả khoá");
        lopNhom.huyDangKy(lopNhom.dangKy(lop.id()).getFirst().id(), null);
        var le = lopNhom.taoDangKyBuoi(buoiA, new LopNhomViews.TaoDangKy(String.valueOf(khach1)));
        assertThat(le.buoiId()).isEqualTo(buoiA);
        assertThatThrownBy(() -> lopNhom.taoDangKyBuoi(buoiA, new LopNhomViews.TaoDangKy(String.valueOf(khach2))))
                .hasMessageContaining("CLASS_FULL");
        // Buổi khác còn chỗ; đăng ký cả khoá thì không được vì buổi A đã kín.
        assertThat(lopNhom.taoDangKyBuoi(buoiB, new LopNhomViews.TaoDangKy(String.valueOf(khach2))).buoiId()).isEqualTo(buoiB);
        assertThatThrownBy(() -> lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach2))))
                .hasMessageContaining("CLASS_FULL");
        assertThat(lopNhom.dangKyBuoi(buoiA)).filteredOn(d -> "registered".equals(d.trangThai()))
                .extracting(LopNhomViews.DangKy::khachId).containsExactly(String.valueOf(khach1));
        assertThat(lopNhom.dangKy(lop.id())).allMatch(d -> d.buoiId() == null);
        assertThat(lopNhom.xemLop(lop.id()).soDangKy()).isZero();
        // khach1 chuyển sang cả khoá: đăng ký lẻ tự huỷ. Buổi B đang có khach2 nên cần nhấc khach2 ra trước.
        lopNhom.huyDangKy(lopNhom.dangKyBuoi(buoiB).stream().filter(d -> "registered".equals(d.trangThai()))
                .findFirst().orElseThrow().id(), null);
        assertThat(lopNhom.taoDangKy(lop.id(), new LopNhomViews.TaoDangKy(String.valueOf(khach1))).buoiId()).isNull();
        assertThat(lopNhom.dangKyBuoi(buoiA)).filteredOn(d -> "registered".equals(d.trangThai())).hasSize(1)
                .allMatch(d -> d.buoiId() == null);

        // Sửa lịch: đổi sang T2 + T4 → buổi tương lai sinh lại.
        var sua = lopNhom.suaLop(lop.id(), new LopNhomViews.LuuLop("Yoga sáng", dm.id(), String.valueOf(b1),
                String.valueOf(hlv), st.id(), 2, homNay.toString(), homNay.plusDays(27).toString(), "22:00", 45,
                List.of(1, 3), "đổi lịch"));
        assertThat(sua.gioBatDau()).isEqualTo("22:00");
        assertThat(sua.thu()).containsExactly(1, 3);

        // Đợt 8b — danh sách lớp phân trang, trạng thái lọc trong SQL.
        var ds = lopNhom.danhSachLop(String.valueOf(b1), null, null, "Yoga sáng", 1, 20);
        assertThat(ds.total()).isEqualTo(1);
        assertThat(ds.items()).extracting(LopNhomViews.Lop::id).containsExactly(lop.id());
        assertThat(lopNhom.danhSachLop(String.valueOf(b1), null, "dang-dien-ra", "Yoga sáng", 1, 20).total()).isEqualTo(1);
        assertThat(lopNhom.danhSachLop(String.valueOf(b1), null, "ngung", "Yoga sáng", 1, 20).items()).isEmpty();
        assertThat(lopNhom.danhSachLop(String.valueOf(b1), null, null, "Yoga sáng", 2, 20).items()).isEmpty();
    }

    @Test
    @DisplayName("Studio: class size cannot exceed capacity; capacity cannot drop below a running class; deactivate only when unused")
    void studioCapacityAndDeactivate() throws Exception {
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        var dm = lopNhom.luuDanhMuc(null, new LopNhomViews.LuuDanhMuc("Yoga 992", null));
        var st = lopNhom.taoStudio(new LopNhomViews.LuuStudio(String.valueOf(b1), "S992", "Studio 992", 10));
        long hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        LocalDate today = LocalDate.now(VN);

        assertThatThrownBy(() -> lopNhom.taoLop(new LopNhomViews.LuuLop("Too big", dm.id(), String.valueOf(b1),
                String.valueOf(hlv), st.id(), 11, today.toString(), today.plusDays(13).toString(), "05:00", 60,
                List.of(2), null))).hasMessageContaining("vượt sức chứa");
        lopNhom.taoLop(new LopNhomViews.LuuLop("Fits", dm.id(), String.valueOf(b1), String.valueOf(hlv),
                st.id(), 8, today.toString(), today.plusDays(13).toString(), "05:00", 60, List.of(2), null));

        assertThatThrownBy(() -> lopNhom.updateStudio(st.id(), new LopNhomViews.UpdateStudio(null, 5, null)))
                .hasMessageContaining("Sức chứa nhỏ hơn");
        assertThat(lopNhom.updateStudio(st.id(), new LopNhomViews.UpdateStudio("Studio 992 A", 8, null)).sucChua()).isEqualTo(8);
        assertThatThrownBy(() -> lopNhom.updateStudio(st.id(), new LopNhomViews.UpdateStudio(null, null, false)))
                .hasMessageContaining("còn lớp");

        var small = lopNhom.taoStudio(new LopNhomViews.LuuStudio(String.valueOf(b1), "S992C", "Studio 992 C", 3));
        var session = lopNhom.buoi(String.valueOf(b1), today.toString(), today.plusDays(13).toString(), null).stream()
                .filter(x -> st.id().equals(x.studioId()) && Instant.parse(x.batDau()).isAfter(Instant.now()))
                .findFirst().orElseThrow();
        assertThatThrownBy(() -> lopNhom.suaBuoi(session.id(), new LopNhomViews.SuaBuoi(null, null, null, small.id())))
                .hasMessageContaining("vượt sức chứa");

        var spare = lopNhom.taoStudio(new LopNhomViews.LuuStudio(String.valueOf(b1), "S992B", "Studio 992 B", 10));
        assertThat(lopNhom.updateStudio(spare.id(), new LopNhomViews.UpdateStudio(null, null, false)).dangDung()).isFalse();
        assertThat(lopNhom.studio(String.valueOf(b1), false)).extracting(LopNhomViews.Studio::id).doesNotContain(spare.id());
        assertThat(lopNhom.studio(String.valueOf(b1), true)).extracting(LopNhomViews.Studio::id).contains(spare.id());
        assertThatThrownBy(() -> lopNhom.suaBuoi(session.id(), new LopNhomViews.SuaBuoi(null, null, null, spare.id())))
                .hasMessageContaining("đã ngừng");
        assertThat(lopNhom.updateStudio(spare.id(), new LopNhomViews.UpdateStudio(null, null, true)).dangDung()).isTrue();
    }

    // ═══════════════════════════════ RPT-09, MEM-16 ═══════════════════════════════

    @Test
    @DisplayName("RPT-09 báo cáo chốt ngày đọc được; MEM-16 cảnh báo hội viên 15 ngày không check-in")
    void baoCaoVaCanhBao() throws Exception {
        long pv = sanPham("SP-991D", "membership");
        goi(khach1, pv, "now() + interval '60 day'", 0, 0);
        long hd = hopDong(khach2, pv, "HD-991-9");
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        phieuThu.lap(new PhieuThuViews.LapPhieu(String.valueOf(b1), null, "Khách", null, "chuyen-khoan", null, null,
                List.of(new PhieuThuViews.DongLap(String.valueOf(hd), 250_000L)), "k-991-9"), null);

        var bc = baoCao.xem(String.valueOf(b1), null);
        assertThat(bc.goiConHan().hoiVien()).isGreaterThanOrEqualTo(1);
        assertThat(bc.doanhSo()).isNotNull();
        assertThat(bc.doanhSo().sale()).isEqualTo(250_000L);
        assertThat(bc.doanhSo().tong()).isEqualTo(250_000L);
        assertThat(bc.doanhSo().chuyenKhoan()).isEqualTo(250_000L);

        SecurityContextHolder.clearContext();
        thongBaoJob.sinh(TENANT);
        assertThat(soLong("SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT
                + " AND event_code = 'hoi_vien.vang_15_ngay' AND entity_id = " + khach1 + " AND resolved_at IS NULL"))
                .isGreaterThanOrEqualTo(1);
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private long sanPham(String ma, String loai) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", '" + ma + "', '" + ma + "', '" + loai + "', '"
                    + ("pt_package".equals(loai) ? "PT" : "MBS") + "') RETURNING id");
            return mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
        }
    }

    /** Hợp đồng Chờ thu tiền 1.000.000đ tại CLB 1. */
    private long hopDong(long khach, long pv, String ma) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", 'O-" + ma + "', " + b1 + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            st.executeUpdate("INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gói " + ma + "', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000)");
            return mot(st, "INSERT INTO contracts (tenant_id, contract_no, order_id, contract_type, status, workflow_status)"
                    + " VALUES (" + TENANT + ", '" + ma + "', " + don + ", 'new', 'draft', 'awaiting_payment') RETURNING id");
        }
    }

    /** @return {orderId, membershipId, participantId, entitlementId} */
    private long[] goi(long khach, long pv, String hetHanSql, int soBuoi, int buoiTang) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String so = "IT991-" + (++soDon);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + so + "', " + b1 + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gói', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + so + "', " + dong + ", 'active', now() - interval '100 day',"
                    + " now() - interval '100 day', " + hetHanSql + ", 1, 1, 0, false, false) RETURNING id");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                    + ", false, now() - interval '100 day', now(), now()) RETURNING id");
            long quyen = 0;
            if (soBuoi > 0) {
                quyen = mot(st, "INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                        + " service_type_id, usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + TENANT + ", "
                        + goi + ", " + ghe + ", " + dichVu + ", 'pt', false, " + soBuoi + ") RETURNING id");
                st.executeUpdate("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units,"
                        + " created_by, idempotency_key) VALUES (" + TENANT + ", " + quyen + ", 'grant', " + soBuoi
                        + ", " + admin + ", 'grant-" + quyen + "')");
                if (buoiTang > 0) {
                    st.executeUpdate("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units,"
                            + " created_by, idempotency_key) VALUES (" + TENANT + ", " + quyen + ", 'bonus', " + buoiTang
                            + ", " + admin + ", 'bonus-" + quyen + "')");
                }
            }
            return new long[]{don, goi, ghe, quyen};
        }
    }

    /** Quyền lợi không giới hạn của gói hội viên: 'access' = Gym, 'class' = lớp nhóm. */
    private void quyenLoi(long[] goi, String loai) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited) VALUES (" + TENANT + ", " + goi[1] + ", " + goi[2]
                    + ", " + dichVu + ", '" + loai + "', true)");
        }
    }

    private int soThongBao(String suKien, long nguoiNhan) throws Exception {
        return (int) soLong("SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT + " AND event_code = '"
                + suKien + "' AND recipient_user_id = " + nguoiNhan + " AND resolved_at IS NULL");
    }

    private void lamNguoi(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void sql(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate(s);
        }
    }

    private long soLong(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM payment_void_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM receipts WHERE tenant_id = " + TENANT,
                    "DELETE FROM receipt_counters WHERE tenant_id = " + TENANT,
                    "DELETE FROM refund_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM payment_allocations WHERE tenant_id = " + TENANT,
                    "DELETE FROM payment_installments WHERE tenant_id = " + TENANT,
                    "DELETE FROM payments WHERE tenant_id = " + TENANT,
                    "DELETE FROM doi_soat_thang WHERE tenant_id = " + TENANT,
                    "DELETE FROM phieu_thu_anh_bill WHERE tenant_id = " + TENANT,
                    "DELETE FROM phieu_thu WHERE tenant_id = " + TENANT,
                    "DELETE FROM phieu_thu_counters WHERE tenant_id = " + TENANT,
                    "DELETE FROM class_registrations WHERE tenant_id = " + TENANT,
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM session_staff WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM class_series WHERE tenant_id = " + TENANT,
                    "DELETE FROM class_categories WHERE tenant_id = " + TENANT,
                    "DELETE FROM spaces WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT,
                    "DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT,
                    "DELETE FROM job_roles WHERE tenant_id = " + TENANT,
                    "DELETE FROM notifications WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(s);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private void nguCanh(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
    }

    private static long mot(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
