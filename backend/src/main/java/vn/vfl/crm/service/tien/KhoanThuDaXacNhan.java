package vn.vfl.crm.service.tien;

/**
 * Sự kiện đợt C: một khoản thu ({@code payments.direction = 'receipt'}) vừa chuyển sang
 * {@code confirmed}. PAY-07: "khi một khoản thu được xác nhận, hệ thống ... sinh biên nhận".
 *
 * <p>Phát ĐỒNG BỘ, trong cùng transaction với lệnh xác nhận (listener thường {@code @EventListener}),
 * nên biên nhận hỏng thì lệnh xác nhận lùi theo — không có khoản thu đã xác nhận mà thiếu biên nhận.
 *
 * <p>Nơi phát (điểm móc giám sát đặt sẵn — KHÔNG xoá khi sửa các file này):
 * ContractPaymentConfirmationService.xacNhanDaThanhToan, PaymentService.confirmPayment,
 * LeadHopDongService.ghiPhieuThu (khi ghi thẳng confirmed), CaThuNganService.banHang.
 * Nơi nghe: c_tien (biên nhận PAY-08).
 */
public record KhoanThuDaXacNhan(Long tenantId, Long paymentId, Long orderId) {
}
