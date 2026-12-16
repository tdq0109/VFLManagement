package vn.vfl.crm.dto.sales;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Hợp đồng dây của màn Hợp đồng (`CRM-VFL/src/features/hop-dong/types.ts`).
 *
 * <h2>Vì sao DTO mang tên tiếng Việt</h2>
 *
 * Cùng quy ước với {@code SanPhamViews} và {@code LeadViews}: các màn này có DTO khớp đúng
 * hình dạng frontend, nên không cần tầng map ở giữa. Tầng map là chỗ hai contract lặng lẽ
 * trôi khỏi nhau — và màn Hợp đồng vừa trả giá cho điều đó: form gửi
 * {@code hoiVienId/locationId/dong[]} trong khi backend chờ {@code customerId/branchId/items[]},
 * nên chưa lần nào tạo được hợp đồng thật.
 *
 * <h2>Hai lớp trạng thái, một trường hiển thị</h2>
 *
 * Nguồn sự thật ở DB là {@code contracts.workflow_status} (8 trạng thái từ V35) cộng với tình
 * trạng phiếu thu. Frontend dùng 8 trạng thái, trong đó {@code cho-xac-minh} là trạng thái
 * <strong>suy ra</strong> — "đã ghi phiếu thu, chưa ai xác minh" — chứ không phải một cột
 * trong bảng. FL07 nói đúng điều đó: <em>"Pending verification tính từ tình trạng phiếu và
 * hiển thị trong bước thanh toán"</em>.
 *
 * <p>{@code trangThai} dưới đây là giá trị đã suy xong. Không thêm cột DB cho nó: một trạng
 * thái vừa được lưu vừa được suy ra là hai nguồn sự thật cho cùng một câu hỏi.
 */
public final class HopDongViews {

    private HopDongViews() {
    }

    /** Tiền VND gửi dưới dạng số nguyên, khớp kiểu {@code Vnd = number} của frontend. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongHopDong(
            String sanPhamId,
            /** Phiên bản giá đã bán. Hợp đồng cũ có thể trống. */
            String phienBanId,
            String ten,
            /** QĐ1: chưa VAT (dòng cũ trước V39: đã gồm VAT — xem {@code giaGomThue}). */
            long giaNiemYet,
            long giaSan,
            /** Đơn giá thực bán sau mọi khoản giảm phân bổ về dòng, cùng cơ sở thuế với giaNiemYet. */
            long donGia,
            int soLuong,
            int soNguoiToiDa,
            List<NguoiThamGia> nguoiThamGia,
            /** Thuế suất của dòng (0..1). */
            double thueSuat,
            /** VAT cộng thêm của dòng; dòng cũ (giaGomThue) = 0 vì thuế đã nằm trong giá. */
            long thue,
            /** Số khách trả của dòng (gross = sau giảm + VAT). */
            long thanhTien,
            /** Dòng lập trước V39: giá đã gồm VAT. */
            boolean giaGomThue,
            /** Ngày bắt đầu hẹn của gói (yyyy-MM-dd, giờ VN) — {@code order_items.requested_start_at}; null = từ lúc kích hoạt. */
            String ngayBatDau,
            /** Thời hạn gói theo tháng = phiên bản giá + tháng tặng của dòng; null khi dòng không có thời hạn. */
            Integer soThang,
            /** Thời hạn gói theo ngày = phiên bản giá + ngày tặng của dòng; null khi dòng không có thời hạn. */
            Integer soNgay,
            /**
             * Hiệu lực THẬT của gói sinh từ dòng (yyyy-MM-dd, giờ VN) — {@code memberships.valid_from /
             * valid_until}. Null khi gói chưa kích hoạt: màn chi tiết khi đó tính từ {@code ngayBatDau}.
             * Mỗi dòng một khoảng, vì mua cùng lúc nhiều gói thì mỗi gói một ngày bắt đầu / kết thúc.
             */
            String hieuLucTu,
            String hieuLucDen,
            /** Tháng tặng của dòng ({@code order_items.bonus_months}, đã gồm trong {@code soThang}); null = 0. */
            Integer tangThang,
            /** Buổi PT tặng của dòng ({@code order_items.bonus_sessions}); null = 0. */
            Integer tangBuoi,
            /** Vật phẩm / ghi chú quà tặng của dòng ({@code order_items.gift_description}). */
            String quaTang,
            /** Gift days of the line ({@code order_items.bonus_days}, already inside {@code soNgay}); null = 0. */
            Integer tangNgay,
            /** V80: hand-typed part of tangThang / tangNgay / tangBuoi; null = 0. */
            Integer tangTayThang,
            Integer tangTayNgay,
            Integer tangTayBuoi,
            /** Order line id, for the start date approval actions. */
            String orderItemId,
            /** V88: director approval of a far start date — pending | approved | rejected; null = not needed. */
            String startApprovalStatus,
            String startApprovalNote,
            /** A package of this line that can be activated early (scheduled, or waiting for the director). */
            String earlyActivationMembershipId) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NguoiThamGia(
            String customerId,
            String hoTen,
            String soDienThoai,
            String relationshipLabel) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KhuyenMaiApDung(
            String id,
            String ma,
            String ten,
            /** {@code phan-tram} | {@code so-tien} — từ vựng của frontend. */
            String loaiGiam,
            double giaTri) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ThanhToanHopDong(
            String id,
            long soTien,
            /** {@code tien-mat} | {@code chuyen-khoan} | {@code the}. */
            String phuongThuc,
            String luc,
            String nguoiThuId,
            String nguoiThuTen,
            String ghiChu,
            /** Huỷ phiếu thu là ghi cờ, không xoá dòng — sổ tiền là append-only. */
            boolean daHuy,
            String lyDoHuy,
            /**
             * Phiếu này đã được XÁC MINH là tiền về chưa.
             *
             * <p>Thiếu trường này (bản trước 24/09) thì frontend không có cách nào phân biệt
             * phiếu {@code pending} với phiếu {@code confirmed}, nên nó cộng tất cả vào "đã
             * thu". Hậu quả đo được: thu 4 triệu đã xác minh rồi ghi thêm 6 triệu chờ xác
             * minh, màn báo "đã thu đủ", ẩn nút xác nhận và hiện nút phát hành — trong khi
             * backend chỉ thấy 4 triệu và từ chối phát hành. Luồng kẹt cứng, không nút nào đi
             * tiếp được.
             *
             * <p>Ghi phiếu KHÔNG phải nhận tiền. Hai con số đó phải tách bạch ở mọi nơi hiển
             * thị, nên trường này là bắt buộc chứ không phải tiện ích.
             */
            boolean daXacMinh) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChuKyHopDong(String anh, String luc, String nguoiKyTen) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MocHopDong(
            String trangThai,
            String luc,
            String nguoiId,
            String nguoiTen,
            String ghiChu) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HopDong(
            String id,
            String maHopDong,
            /**
             * {@code new} | {@code renew} | {@code upgrade} | {@code extension}.
             *
             * <p>Trả về để màn sửa hợp đồng giữ đúng loại thay vì lùi về {@code new}, và để
             * preview lọc phạm vi chương trình theo cùng giá trị mà lệnh lưu dùng (D10).
             */
            String loaiHopDong,
            /** ID hồ sơ hội viên; null khi khách chưa là hội viên. */
            String hoiVienId,
            /** ID khách hàng — thứ đơn hàng thực sự gắn vào. KHÔNG thay cho hoiVienId. */
            String customerId,
            String hoiVienTen,
            String hoiVienSdt,
            String locationId,
            String locationName,
            String nguoiLapId,
            String nguoiLapTen,
            List<DongHopDong> dong,
            KhuyenMaiApDung khuyenMai,
            /** {@code none} | {@code program} | {@code manual}. */
            String discountSource,
            String promotionId,
            String manualAmount,
            String manualReason,
            String quoteDigest,
            List<ThanhToanHopDong> thanhToan,
            /** Trạng thái đã suy xong cho frontend — xem javadoc lớp. */
            String trangThai,
            String ngayLap,
            String ngayBatDau,
            String ngayKetThuc,
            String ngayPhatHanh,
            String ngayKy,
            ChuKyHopDong chuKy,
            String nguoiXacMinhId,
            String nguoiXacMinhTen,
            String ghiChu,
            List<MocHopDong> lichSu,
            /**
             * Hành động backend cho phép ở trạng thái hiện tại.
             *
             * <p>Frontend hiện nút theo danh sách này. Nó là gợi ý hiển thị, không phải sự cho
             * phép: mỗi lệnh vẫn kiểm quyền và kiểm trạng thái lại khi ghi.
             */
            List<String> allowedActions,
            /** Gói hội viên sinh từ hợp đồng này; rỗng khi chưa cấp. */
            List<GoiDaCap> goiDaCap,
            /** Bản PDF đã lưu (phát hành, đã ký); rỗng khi chưa phát hành. */
            List<TaiLieuHopDong> taiLieu,
            /**
             * ORD-01: tình trạng duyệt giảm tay của báo giá — {@code khong-can} | {@code cho-duyet} |
             * {@code da-duyet} | {@code tu-choi}. FE chặn nút Chốt bán khi {@code cho-duyet} /
             * {@code tu-choi}; backend chặn lại bằng {@code PENDING_DISCOUNT_APPROVAL}.
             */
            String duyetGiamTay,
            /**
             * 6.12: hợp đồng "Chờ kích hoạt" hiện ngày bắt đầu dự kiến = ngày bắt đầu sớm nhất của
             * các gói chưa sống (ngày hẹn trên gói, hoặc ngày hẹn trên dòng đơn khi gói còn vướng).
             * Null ở mọi trạng thái khác.
             */
            String ngayBatDauDuKien,
            /**
             * Từng nguồn giảm của đơn (đợt C: KM và giảm tay CỘNG DỒN; 31/10: mỗi chương trình một dòng
             * {@code contract_discounts}). Rỗng khi không có giảm hoặc người xem không có quyền tiền.
             */
            List<NguonGiam> nguonGiam,
            /** Tổng các nguồn giảm cấp hợp đồng (VND); null khi không có quyền tiền. */
            Long tongGiamNguon,
            /** CRM-12: ngày hợp đồng chấm dứt (mọi gói đã huỷ). */
            String ngayChamDut,
            String lyDoChamDut,
            /** 30/10: sale bán của hợp đồng (tối đa 2, chia đều doanh số); rỗng = hợp đồng chưa khai. */
            List<SaleBan> saleBan,
            /**
             * 31/10: MỌI chương trình đã áp (mỗi chương trình một dòng {@code program}), theo thứ tự ghi.
             * {@code khuyenMai} / {@code promotionId} vẫn là chương trình đầu, cho chỗ đọc cũ.
             */
            List<KhuyenMaiApDung> dsKhuyenMai,
            List<String> promotionIds,
            /**
             * 03/11 — đặt cọc / trả góp: số tiền tối thiểu phải thu để phát hành / ký / kích hoạt (Σ dòng × % thu
             * tối thiểu của gói). Bằng tổng hợp đồng khi mọi gói đòi thu đủ. Null khi không có quyền tiền.
             */
            Long nguongPhatHanh,
            /** 03/11 — lịch kỳ góp kèm tình trạng; rỗng = không chia kỳ hoặc không có quyền tiền. */
            List<KyTraGop> lichTraGop,
            /** 14/12 — party B details still empty (email, date of birth, ID card…), to add later; empty = complete. */
            List<String> thongTinKhachThieu) {
    }

    /**
     * Một kỳ góp. {@code trangThai}: {@code da-tra} | {@code mot-phan} | {@code chua-den-han} | {@code den-han} |
     * {@code qua-han}. {@code daTra}: phần đã trả của kỳ (tiền thu thuần trả dần từ kỳ 1).
     */
    public record KyTraGop(String id, int soThuTu, String loai, String hanTra, long soTien, long daTra,
                           String trangThai) {
    }

    /** Lưu lịch kỳ góp: thay toàn bộ. Rỗng = bỏ lịch. */
    public record LuuLichTraGop(List<KyNhap> ky) {
    }

    /** Một kỳ gửi lên: hạn trả yyyy-MM-dd, số tiền VND. */
    public record KyNhap(String hanTra, Long soTien, String ghiChu) {
    }

    /** Một sale bán của hợp đồng ({@code sales_attributions}, nhóm SALE). */
    public record SaleBan(String id, String hoTen) {
    }

    /**
     * Một nguồn giảm cấp hợp đồng. {@code nguon}: {@code program} | {@code manual}.
     * {@code soTien} = phần giảm của chính nguồn đó ({@code source_discount}); {@code ma}/{@code ten}
     * là snapshot chương trình, {@code lyDo} là lý do giảm tay.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NguonGiam(String nguon, long soTien, String ma, String ten, String lyDo) {
    }

    /**
     * Một bản PDF đã lưu. {@code loai}: {@code phat-hanh} | {@code da-ky} — cũng là giá trị
     * {@code ?loai=} của {@code GET /contracts/{id}/document}.
     */
    public record TaiLieuHopDong(String loai, String tenTep, int kichThuoc, String sha256, String luc,
                                 /* In bù: in sau thời điểm phát hành/ký của nó (V18 `reprinted`). */
                                 boolean inBu) {
    }

    /**
     * Gói hội viên do hợp đồng này sinh ra.
     *
     * <p>§16.1 của thiết kế: màn hợp đồng phải link được sang gói. Thiếu nó, khi kích hoạt bị
     * chặn người dùng đọc được "Chờ kích hoạt" mà không có đường đi tới chỗ sửa.
     *
     * <p>{@code trangThai} là trạng thái của GÓI (pending/active/…), không phải của hợp đồng —
     * hai thứ khác nhau, và việc gộp chúng chính là nhầm lẫn mà thiết kế muốn xoá.
     *
     * <p>{@code maVuong} / {@code lyDoVuong}: vướng mắc của lượt kích hoạt gần nhất (cột
     * {@code activation_block_code/detail} của gói), null khi gói không vướng. Phản hồi 30/10: bấm
     * "Kích hoạt gói" ở màn Hợp đồng mà gói vẫn pending, màn không nói vì sao — người dùng phải
     * sang màn Hội viên mới thấy lý do.
     */
    public record GoiDaCap(String id, String maGoi, String trangThai,
                           String maVuong, String lyDoVuong) {
    }

    /**
     * Lead CHƯA đóng của khách mà màn Hợp đồng sắp lập hợp đồng cho — để cảnh báo người lập.
     * Lưu hợp đồng thì đơn được gắn vào lead này; phiếu thu đầu tiên được xác nhận thì lead thành
     * công và doanh thu (phiếu thu của đơn) tính cho lead. {@code giaiDoan} là stage của lead
     * ({@code new}, {@code contacted}…).
     */
    public record LeadDangMo(String id, String giaiDoan, String locationTen, String saleTen) {
    }

    /** Trang danh sách. Cùng khuôn {@code Paged<T>} mà frontend dùng ở các màn khác. */
    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {
    }
}
