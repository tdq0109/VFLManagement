package vn.vfl.crm.service.tien;

/**
 * Sự kiện đợt C: một gói vừa chuyển sang {@code active} mà KHÔNG đi qua
 * {@code MembershipActivationService} (đường đó đã tự gọi ContractCompletionService) — cụ thể là
 * lượt quét gói hẹn tới ngày ({@code MembershipScheduleService.chuyenMotGoi}).
 *
 * <p>ORD-02 / AC-107: gói của hợp đồng được kích hoạt thì hợp đồng "Chờ kích hoạt" → "Đã kích hoạt".
 * Nơi nghe: c_hopdong. Phát đồng bộ trong transaction REQUIRES_NEW của từng gói.
 */
public record GoiDaKichHoat(Long tenantId, Long membershipId, Long orderItemId) {
}
