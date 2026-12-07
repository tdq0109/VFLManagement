/* Hợp đồng dây của bộ tính giá hợp đồng — `POST /api/v1/contracts/preview` (TK03 của docs/hop-dong-hoi-vien/04-thiet-ke-ky-thuat.md).

   BACKEND LÀ NGUỒN TIỀN DUY NHẤT. Các kiểu ở đây mô tả cái backend TRẢ VỀ, không phải cái
   frontend tự tính. `tinhTongHopDong()` trong hop-dong.ts vẫn còn cho phần ước lượng tức thì
   khi người dùng đang gõ, nhưng con số đưa vào lệnh xác nhận phải là con số của preview này.

   Hai quy ước đã khóa, áp dụng cho mọi trường dưới đây:

     · ID bigint là CHUỖI thập phân, không phải number. Một id lớn hơn 2^53 đi qua Number của
       JavaScript sẽ mất chính xác, và mất im lặng. Không dùng `===` giữa id số và id chuỗi.
     · TIỀN là CHUỖI thập phân kèm `currency`. Không parseFloat để cộng trừ rồi hiển thị —
       số dấu phẩy động không cộng được tiền. Muốn hiển thị thì format từ chuỗi.

   Đối chiếu: crm/src/main/java/vn/vfl/crm/dto/sales/ContractPricingDtos.java
              crm/docs/contracts/membership-decisions.md §3, §4 */

/** Số tiền dạng chuỗi thập phân, ví dụ `"20000000.00"`. */
export type TienChuoi = string;

/**
 * Nguồn giảm CHÍNH của yêu cầu. Đợt C (PAY-02, QĐ2 họp 15/10): khuyến mại và giảm tay CỘNG DỒN —
 * `program` kèm được `manualAmount`, `manual` kèm được `promotionId`; `none` không kèm gì.
 */
export type NguonGiam = 'none' | 'program' | 'manual';

/**
 * Loại hợp đồng — quyết định chương trình nào áp được (D10), khớp `ck_contracts_1` của backend.
 *
 * Bản cũ thiếu `upgrade`, và form thì không có bộ chọn nào nên backend luôn lưu `new` (TYPE-05).
 */
export type LoaiHopDong = 'new' | 'renew' | 'upgrade' | 'extension';

/** Thứ tự hiển thị trên bộ chọn. `new` đứng đầu vì là trường hợp thường gặp nhất. */
export const LOAI_HOP_DONG: readonly LoaiHopDong[] = ['new', 'renew', 'upgrade', 'extension'];

export interface DongPreviewInput {
  /** ID phiên bản sản phẩm, chuỗi thập phân. */
  productVersionId: string;
  quantity: number;
  /** Bỏ trống = bán đúng giá niêm yết. Hạ giá ở đây VẪN tính vào trần 30%. */
  unitPriceGross?: TienChuoi;
}

export interface PreviewGiaInput {
  branchId: string;
  contractType?: LoaiHopDong;
  lines: readonly DongPreviewInput[];
  discountSource: NguonGiam;
  /** Bắt buộc khi discountSource = 'program'; tuỳ chọn với 'manual' (cộng dồn). Luôn = phần tử đầu của promotionIds. */
  promotionId?: string;
  /** 31/10: mọi chương trình đã chọn, theo thứ tự chọn — backend áp nối tiếp. */
  promotionIds?: readonly string[];
  /** Bắt buộc khi discountSource = 'manual'; tuỳ chọn với 'program' (cộng dồn). */
  manualAmount?: TienChuoi;
  /** Bắt buộc khi có manualAmount. */
  manualReason?: string;
  /** Hợp đồng đang sửa — để backend tính voucher đã tiêu cho đơn vào trần 30%. */
  hopDongId?: string;
}

/** Company discount limits, same for every role. Ratios 0..1 of the list-price total. */
export interface HanMucGiamTay {
  /** Total discount applied without approval. */
  tyLe: number;
  /** Hard ceiling of the total discount, even with approval. */
  tranTong: number;
}

export interface DongPreviewKetQua {
  lineNo: number;
  productVersionId: string;
  productName: string;
  quantity: number;
  listPriceGross: TienChuoi;
  unitPriceGross: TienChuoi;
  /** quantity × listPriceGross */
  lineBase: TienChuoi;
  /** Phần giảm do hạ đơn giá của chính dòng này. */
  lineDiscount: TienChuoi;
  /** Phần giảm cấp hợp đồng phân bổ xuống dòng này. */
  allocatedDiscount: TienChuoi;
  grossAmount: TienChuoi;
  taxRate: string;
  taxAmount: TienChuoi;
  netAmount: TienChuoi;
}

/** Một chương trình trong preview (31/10). */
export interface KhuyenMaiTinh {
  promotionId: string;
  promotionCode?: string;
  promotionName?: string;
  promotionKind?: string;
  promotionValue?: string;
  /** Phần còn lại của các dòng trong phạm vi lúc chương trình được áp. */
  eligibleBase?: TienChuoi;
  /** Số tiền chương trình này giảm. */
  discount: TienChuoi;
}

export interface PreviewGia {
  currency: string;

  /** Σ(số lượng × giá NIÊM YẾT), trước mọi khoản giảm. Căn cứ tính trần. */
  baseAmount: TienChuoi;
  /** Phần base thuộc phạm vi chương trình đang chọn. */
  eligibleBase: TienChuoi;

  discountSource: NguonGiam;
  promotionId?: string;
  promotionCode?: string;
  promotionName?: string;
  /** `percent` (0–100) hoặc `amount` (VND). Xem D-SPEC-03. */
  promotionKind?: string;
  promotionValue?: string;
  manualReason?: string;

  /** Phần giảm do hạ đơn giá từng dòng. */
  lineDiscount: TienChuoi;
  /** Phần giảm do chương trình hoặc nhập tay. */
  sourceDiscount: TienChuoi;
  /** lineDiscount + sourceDiscount — con số chịu trần. */
  discountAmount: TienChuoi;
  /** round(baseAmount × 0,30). Không quyền nào vượt được. */
  capAmount: TienChuoi;
  /** capAmount − discountAmount: còn giảm thêm được bao nhiêu. */
  remainingDiscountRoom: TienChuoi;
  effectiveRate: string;
  capRate: string;

  totalGross: TienChuoi;
  totalTax: TienChuoi;
  totalNet: TienChuoi;

  lines: readonly DongPreviewKetQua[];

  /** Gửi lại nguyên văn khi xác nhận. Khác giá trị BE tính lại → 409. */
  quoteDigest: string;

  /** Lý do một chương trình không áp được, hoặc ghi chú tính toán. */
  notes?: readonly string[];

  /** 31/10: từng chương trình đã áp, theo thứ tự áp (phần trăm trước) — số giảm của mỗi chương trình. */
  promotions?: readonly KhuyenMaiTinh[];

  /* ── Đợt C (PAY-02, ORD-01) — backend cũ không trả, nên đều tuỳ chọn ── */
  /** Phần giảm của chương trình khuyến mại. */
  giamKhuyenMai?: TienChuoi;
  /** Voucher đã tiêu cho đơn: KHÔNG trừ vào giá hợp đồng, chỉ chiếm trần 30%. */
  giamVoucher?: TienChuoi;
  /** Phần giảm tay. */
  giamTay?: TienChuoi;
  /** Giảm dòng + KM + voucher + giảm tay — con số so với capAmount. */
  tongChiuTran?: TienChuoi;
  hanMucNguoiLap?: HanMucGiamTay;
  /** Giảm tay / giá niêm yết. */
  tyLeGiamTay?: string;
  /** Giảm tay vượt hạn mức người lập → lưu sẽ lập yêu cầu duyệt, chưa chốt bán được. */
  canDuyet?: boolean;
  /** L1 = Quản lý CLB duyệt; L2 = Ban điều hành. */
  capDuyet?: 'L1' | 'L2';
}

/**
 * Đọc một số tiền dạng chuỗi ra number CHỈ để so sánh hoặc hiển thị.
 *
 * KHÔNG dùng kết quả này để cộng trừ rồi hiện lên màn hình: mọi phép tính tiền thuộc về
 * backend. Ở đây chỉ cần biết "có lớn hơn 0 không", "đã chạm trần chưa".
 */
export function soTien(chuoi: TienChuoi | undefined): number {
  if (!chuoi) return 0;
  const v = Number(chuoi);
  return Number.isFinite(v) ? v : 0;
}

/** Đã chạm hoặc vượt trần 30% chưa — dùng để cảnh báo sớm trong form. */
export function chamTran(preview: PreviewGia | undefined): boolean {
  if (!preview) return false;
  return soTien(preview.remainingDiscountRoom) <= 0;
}

/**
 * Chuyện gì đã xảy ra sau khi bấm "Xác nhận đã thanh toán".
 *
 * Rẽ nhánh theo giá trị này, KHÔNG theo việc tự ghép `daHoanTat` với `idempotentReplay`:
 * "thu chưa đủ" và "đã thu đủ nhưng gói chưa kích hoạt được" đều cho `daHoanTat = false`, nên
 * màn nào chỉ đọc cờ đó sẽ báo "còn phải thu 0 ₫" cho trường hợp thứ hai — đúng thứ đang xảy
 * ra trước thay đổi này.
 */
export type KetCucXacNhan =
  /** Tiền đã vào sổ nhưng chưa đủ; gói chưa cấp. */
  | 'PARTIAL'
  /** Đã thu đủ, gói đã cấp và đang sống ngay. */
  | 'ACTIVATED'
  /** Gói đã sống nhưng hiệu lực bắt đầu ở ngày sau — khách chưa vào cửa được hôm nay. */
  | 'SCHEDULED'
  /** Đã thu đủ, gói đã cấp, nhưng chưa kích hoạt được. Lý do ở `vuongMacKichHoat`. */
  | 'AWAITING_ACTIVATION'
  /** Lệnh đã chạy trước đó; không có gì mới được ghi. */
  | 'REPLAY'
  /** Đã thu đủ, hợp đồng Đã phát hành, gói đã cấp (chờ) — khách chưa ký (TC-18). Ký xong gói mới kích hoạt. */
  | 'AWAITING_SIGNATURE';

/**
 * Kết quả của nút "Xác nhận đã thanh toán".
 *
 * `daHoanTat = false` nghĩa là chưa xong, nhưng KHÔNG nói vì sao — xem `outcome`.
 */
export interface KetQuaXacNhanThanhToan {
  contractId: string;
  workflowStatus: string;
  tongHopDong: TienChuoi;
  daThu: TienChuoi;
  conPhaiThu: TienChuoi;
  /** Gói đã cấp; rỗng khi mới thu một phần. */
  membershipIds: readonly string[];
  memberId?: string;
  daHoanTat: boolean;
  /** true = lệnh đã chạy trước đó, đây là lần bấm lại. Không cấp gói lần hai. */
  idempotentReplay: boolean;
  /** Vì sao gói chưa kích hoạt được; rỗng khi mọi gói đã sống. */
  vuongMacKichHoat: readonly string[];
  /** Một giá trị thay cho việc ghép ba cờ trên. */
  outcome: KetCucXacNhan;
}
