package vn.vfl.crm.dto.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateOrderRequest {
    @NotNull private Long branchId;
    /**
     * Khách của đơn. Bắt buộc, TRỪ KHI có {@link #newCustomer} — khi đó
     * {@code HopDongCommandService.tao} tạo khách + lead trước rồi mới điền trường này. Kiểm
     * bắt buộc nằm ở {@code OrderService.createOrder}, sau bước đó.
     */
    private Long customerId;
    private Long leadId;

    /**
     * Khách MỚI lập hợp đồng ngay (FN03 / FL02): một lần lưu tạo customer + lead nguồn bán
     * trực tiếp + order + contract, lỗi bước nào lùi cả. Chỉ nhận ở {@code POST /contracts},
     * và loại trừ {@link #customerId}/{@link #leadId}.
     */
    @Valid
    private KhachMoi newCustomer;

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor
    public static class KhachMoi {
        @jakarta.validation.constraints.NotBlank(message = "Nhập họ tên khách.")
        @jakarta.validation.constraints.Size(max = 150)
        private String fullName;
        @jakarta.validation.constraints.NotBlank(message = "Nhập số điện thoại khách.")
        @jakarta.validation.constraints.Size(max = 30)
        private String phone;
        @jakarta.validation.constraints.Email
        @jakarta.validation.constraints.Size(max = 254)
        private String email;
        private java.time.LocalDate dateOfBirth;
        @jakarta.validation.constraints.Size(max = 30)
        private String gender;
        private String address;
        /** ID card number (12 digits). Stored encrypted. */
        @jakarta.validation.constraints.Size(max = 20)
        private String cccd;
        /** ID card issue date, yyyy-MM-dd. */
        @jakarta.validation.constraints.Size(max = 10)
        private String ngayCapCccd;
        private String notes;
        /** 18/12/2026: guardian of a customer under 18, typed with the new customer (all optional). */
        @jakarta.validation.constraints.Size(max = 150)
        private String guardianName;
        @jakarta.validation.constraints.Size(max = 30)
        private String guardianPhone;
        @jakarta.validation.constraints.Size(max = 20)
        private String guardianIdNumber;
        @jakarta.validation.constraints.Size(max = 30)
        private String guardianRelation;
        /** Nguồn khách (lead_sources.id). Bắt buộc — lead luôn có nguồn. */
        private String sourceId;
        private String sourceDetailId;
        /**
         * Contract import only, never from JSON: the phone already belongs to a customer with another name and the
         * sheet row is a different person sharing it (SYS-01 "người khác"); the text is the recorded reason.
         */
        @com.fasterxml.jackson.annotation.JsonIgnore
        private String lyDoNguoiKhac;
    }
    private String channel; // in_store, online
    private String notes;

    /**
     * Loại hợp đồng: {@code new} | {@code renew} | {@code upgrade} | {@code extension}.
     *
     * <p>Bỏ trống = {@code new}. {@code ck_contracts_1} nhận đúng bốn giá trị đó.
     *
     * <p>Trước đây {@code HopDongCommandService} ghi cứng {@code "new"} — kèm một chú thích nói
     * rằng khách đã có hồ sơ hội viên thì đây là hợp đồng tái tục, điều mà mã không làm. Kết
     * quả: HD-00001…00007 của lượt kiểm thử 25/09 đều là {@code new}, và cột
     * {@code contract_type} cùng phạm vi chương trình theo loại hợp đồng (D10) trở thành trang
     * trí (TYPE-05).
     */
    private String contractType;

    /**
     * Dòng hàng. Ít nhất một.
     *
     * <p>{@code @NotNull} một mình cho qua {@code items: []}, và một hợp đồng không dòng nào
     * vẫn được tạo: kiểm thử 23/09 dựng được HD-00004 tổng 0 đồng. Đó không phải hợp đồng —
     * đó là một số chứng từ bị tiêu mất kèm một bản ghi không ai giải thích được.
     *
     * <p>{@code @Valid} để các ràng buộc của {@code OrderItemRequest} (quantity ≥ 1,
     * discountRate trong [0,1]…) thật sự chạy; thiếu nó thì chúng bị bỏ qua hoàn toàn.
     */
    @NotNull
    @NotEmpty(message = "Hợp đồng phải có ít nhất một dòng hàng.")
    @Valid
    private List<OrderItemRequest> items;

    /* ───────────────── Nguồn giảm CẤP HỢP ĐỒNG ─────────────────
     *
     * Khác với discountRate/discountAmount của từng dòng: đây là khoản giảm áp lên CẢ hợp
     * đồng. D09 — Phase 1 chọn ĐÚNG MỘT nguồn.
     *
     * Bỏ trống = không có khoản giảm cấp hợp đồng (từng dòng vẫn có thể hạ đơn giá).
     *
     * SỬA 23/09 — chú thích cũ ở đây ghi "và là chỗ trần 30% được kiểm". SAI, và chính cách
     * hiểu đó sinh ra lỗ lách trần: trần 30% tính trên TỔNG khoản giảm, tức giảm cấp hợp đồng
     * CỘNG giảm ở từng dòng. Giảm dòng 50% từng tạo hợp đồng thành công vì `OrderService` bỏ
     * qua bộ tính khi nguồn cấp hợp đồng là `none`. Xem `OrderService.tinhGiamCapHopDong`.
     */

    /**
     * 30/10: sale bán của hợp đồng — tối đa 2 id nhân viên, chia đều doanh số. Lead có sale phụ trách
     * thì người đó phải nằm trong danh sách. Bỏ trống = sale phụ trách lead. Xem {@code SaleBanHopDong}.
     */
    private List<String> saleBanIds;

    /** {@code none} | {@code program} | {@code manual}. */
    private String discountSource;

    /** Bắt buộc khi {@code discountSource = "program"}. Chuỗi thập phân. */
    private String promotionId;

    /**
     * 31/10: NHIỀU chương trình khuyến mãi, theo thứ tự chọn (áp nối tiếp, trần 30% trên tổng). Có phần
     * tử thì thay cho {@code promotionId}; bỏ trống thì đọc {@code promotionId} như cũ.
     */
    private List<String> promotionIds;

    /** Bắt buộc khi {@code discountSource = "manual"}. Chuỗi thập phân. */
    private String manualAmount;

    /** Bắt buộc khi {@code discountSource = "manual"}. */
    private String manualReason;

    /**
     * Dấu vân tay nhận từ {@code POST /contracts/preview}.
     *
     * <p>Server tính lại từ đầu rồi so; khác nghĩa là preview đã cũ → {@code QUOTE_CHANGED}.
     * Bỏ trống thì vẫn tạo được (client chưa preview), nhưng khi đó không có gì bảo đảm con
     * số người dùng nhìn thấy là con số được ghi.
     */
    private String quoteDigest;
    /**
     * Set only by the contract import (sheet "DOANH SỐ"), never from JSON: the price is what the sheet says was
     * sold, so recording it needs no manual-discount permission (CS / Lễ tân import) and the company ceiling does
     * not apply (chủ repo 14/12). An over-limit request is approved by the import itself, with an audit line.
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Getter(AccessLevel.NONE)
    private Boolean importFromSheet;

    /*
     * A wrapper, not a primitive: Jackson 3 reads HTTP bodies through the all-args constructor, and a missing
     * primitive argument fails the whole body ("Request body is missing or malformed", 15/12/2026).
     */
    public boolean isImportFromSheet() {
        return Boolean.TRUE.equals(importFromSheet);
    }
}
