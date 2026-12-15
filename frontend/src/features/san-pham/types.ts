import type { IsoDate, Vnd } from '@/lib/api/types';

/* ============================================================================
   MÔ HÌNH SẢN PHẨM — bám bảng giá chuẩn đang dùng ở CLB.

   Ba trục phân loại, đừng lẫn:

   1. `loai` (LOẠI THẺ) — cách vận hành gọi tên: MBS (thẻ hội viên), PT (gói
      huấn luyện viên riêng), Bán lẻ (vé ngày, combo, trị liệu, buổi lẻ). Đây
      chính là cột "LOẠI THẺ" trong sổ doanh số.
   2. `loaiHinh` — chỉ áp cho MBS: Gym, Class, hoặc Gym & Class. CÙNG một kỳ hạn
      nhưng ba mức giá khác nhau, nên bảng giá tách thành ba mã (MBS03 / MBSC03
      / MBSG03). Giữ trường này để màn gom lại được thành một dòng khi cần.
   3. `nhomPt` — chỉ áp cho PT: 1 kèm 1, 1 kèm 2, Smart (30 phút), hoặc gói ưu
      đãi đặc biệt.

   CẢ HỆ BÁN MỘT GIÁ — giá niêm yết. Hai trường giá, đừng lẫn:

   - `giaNiemYet` — giá treo bảng, CHƯA VAT. Mọi phép tính nội bộ chạy trên số
     này, đúng như bảng giá chuẩn. Khuyến mãi và voucher giảm trên số này.
   - `thueSuat` — 0.08 cho hàng chịu VAT 8%. Giá khách trả = niêm yết × (1+thuế),
     tính bằng `giaGomVat()` chứ không lưu, để không bao giờ lệch hai con số.
   ============================================================================ */

/** Loại thẻ — cột "LOẠI THẺ" của sổ doanh số. */
export type LoaiSanPham = 'mbs' | 'pt' | 'ban-le' | 'phi-dich-vu' | 've-trai-nghiem';

export const LOAI_SAN_PHAM_KHOA: Record<LoaiSanPham, string> = {
  mbs: 'sanPham.loai.mbs',
  pt: 'sanPham.loai.pt',
  'ban-le': 'sanPham.loai.ban-le',
  'phi-dich-vu': 'sanPham.loai.phi-dich-vu',
  've-trai-nghiem': 'sanPham.loai.ve-trai-nghiem',
};

export const LOAI_SAN_PHAM_ORDER: LoaiSanPham[] = ['mbs', 'pt', 'ban-le', 'phi-dich-vu', 've-trai-nghiem'];

/* Phí dịch vụ (ORD-06) và vé trải nghiệm (CRM-08) KHÔNG đi qua hợp đồng và không
   sinh gói — form hợp đồng phải lọc hai loại này ra. */
/** ORD-06: sản phẩm Phí dịch vụ dùng cho loại yêu cầu nào (mỗi loại một sản phẩm đang bán). */
export type PhiDung = 'tam-khoa' | 'chuyen-nhuong' | 'gia-han' | 'nang-cap';
export const PHI_DUNG_ORDER: PhiDung[] = ['tam-khoa', 'chuyen-nhuong', 'gia-han', 'nang-cap'];

/** Free transfer / upgrade / freeze uses of a membership or PT product; null = company setting. */
export interface FreeServiceUsesInput {
  transfer: number | null;
  upgrade: number | null;
  freeze: number | null;
}

export interface FreeServiceUsesView {
  productId: string;
  /** False for products that are not a membership or PT package. */
  applies: boolean;
  own: FreeServiceUsesInput;
  company: { transfer: number; upgrade: number; freeze: number };
}

export const LOAI_KHONG_HOP_DONG: LoaiSanPham[] = ['phi-dich-vu', 've-trai-nghiem'];

/** Dịch vụ của vé trải nghiệm: MBS vào cửa; PT / lớp đặt buổi thử có lịch. */
export type DichVuVe = 'mbs' | 'pt' | 'class';
export const DICH_VU_VE_ORDER: DichVuVe[] = ['mbs', 'pt', 'class'];
export type CachTinhVe = 'theo-buoi' | 'theo-ngay';
export type TinhTuVe = 'ngay-cap' | 'lan-dau';

/** Cấu hình một loại vé trải nghiệm (RV-T21/T22). */
export interface CauHinhVe {
  dichVu: DichVuVe;
  cachTinh: CachTinhVe;
  soBuoi?: number;
  soNgay?: number;
  tinhTu?: TinhTuVe;
  /** Hạn dùng (ngày) kể từ ngày cấp — vé theo buổi, hoặc vé "từ lần dùng đầu" chưa dùng. */
  hanDung?: number;
}

/** PRD-02: Nháp (đã lên lịch) → Đang hiệu lực → Hết hiệu lực. */
export type TrangThaiPhienBan = 'nhap' | 'dang-hieu-luc' | 'het-hieu-luc';

export interface PhienBanNhap {
  id: string;
  soPhienBan: number;
  giaNiemYet: Vnd;
  thueSuat?: number;
  /** yyyy-MM-dd — giá này tự áp dụng từ 00:00 ngày đó. */
  hieuLucTu: IsoDate;
}

/** Một dòng lịch sử phiên bản giá. */
export interface PhienBanGia {
  id: string;
  soPhienBan: number;
  giaNiemYet: Vnd;
  thueSuat?: number;
  soThang?: number;
  thoiHanNgay?: number;
  hieuLucTu: string;
  hieuLucDen?: string;
  trangThai: TrangThaiPhienBan;
  /** > 0 thì phiên bản đã bán, không xoá được. */
  soDongDon: number;
  ve?: CauHinhVe;
}

/** Loại hình tập của thẻ hội viên. Chỉ có nghĩa với `loai === 'mbs'`. */
export type LoaiHinhTap = 'gym-class' | 'class' | 'gym';

export const LOAI_HINH_KHOA: Record<LoaiHinhTap, string> = {
  'gym-class': 'sanPham.loaiHinh.gym-class',
  class: 'sanPham.loaiHinh.class',
  gym: 'sanPham.loaiHinh.gym',
};

export const LOAI_HINH_ORDER: LoaiHinhTap[] = ['gym-class', 'class', 'gym'];

/** Nhóm gói PT. Chỉ có nghĩa với `loai === 'pt'`. */
export type NhomPt = 'pt-1-1' | 'pt-1-2' | 'pt-smart' | 'pt-uu-dai';

export const NHOM_PT_KHOA: Record<NhomPt, string> = {
  'pt-1-1': 'sanPham.nhomPt.pt-1-1',
  'pt-1-2': 'sanPham.nhomPt.pt-1-2',
  'pt-smart': 'sanPham.nhomPt.pt-smart',
  'pt-uu-dai': 'sanPham.nhomPt.pt-uu-dai',
};

export const NHOM_PT_ORDER: NhomPt[] = ['pt-1-1', 'pt-1-2', 'pt-smart', 'pt-uu-dai'];

/** Giá trị lọc theo nhóm PT: một nhóm cụ thể, hoặc `tat-ca` = mọi gói PT (kể cả gói chưa xếp nhóm). */
export type LocNhomPt = NhomPt | 'tat-ca';

export type SanPhamStatus = 'dang-ban' | 'ngung-ban';

/* "Ngừng bán" ở đây là trạng thái (pill trên bảng). Cái nút cùng chữ trên
   ngăn chi tiết là sanPham.ngungBanNut — một cái mô tả, một cái sai khiến, và
   bản tiếng Anh tách hẳn ra ("Discontinued" / "Stop selling"). Đừng gộp. */
export const SAN_PHAM_STATUS_KHOA: Record<SanPhamStatus, string> = {
  'dang-ban': 'sanPham.trangThai.dang-ban',
  'ngung-ban': 'sanPham.trangThai.ngung-ban',
};

export const SAN_PHAM_STATUS_ORDER: SanPhamStatus[] = ['dang-ban', 'ngung-ban'];

/** VAT mặc định của hàng hoá dịch vụ phòng tập tại thời điểm dựng màn. */
export const THUE_SUAT_MAC_DINH = 0.08;

export interface SanPham {
  id: string;
  /** Phiên bản giá đang hiệu lực, dùng làm productVersionId khi tính giá hợp đồng. */
  phienBanId: string;
  /**
   * Phiên bản giá kèm theo có ĐANG trong thời gian hiệu lực không.
   *
   * Danh mục cố ý trả version mới nhất kể cả đã đóng, để màn Sản phẩm hiện được
   * giá cuối cùng của hàng ngừng bán. Form hợp đồng thì phải lọc theo cờ này —
   * thiếu nó, sản phẩm hết hiệu lực vẫn nằm trong ô chọn và người dùng chỉ biết
   * mình chọn sai lúc bấm Lưu.
   *
   * Không bắt buộc: bản ghi cũ hoặc backend cũ không trả trường này, và khi đó
   * không được lọc mất hàng đang bán được.
   */
  phienBanConHieuLuc?: boolean;
  maSanPham: string;
  ten: string;
  loai: LoaiSanPham;
  moTa?: string;

  /** Giá treo bảng, CHƯA VAT — giá bán duy nhất của sản phẩm. */
  giaNiemYet: Vnd;
  /** 0.08 nghĩa là VAT 8%. Bỏ trống coi như 0 — hàng không chịu thuế. */
  thueSuat?: number;

  /** MBS: loại hình tập. */
  loaiHinh?: LoaiHinhTap;
  /** PT: nhóm gói. */
  nhomPt?: NhomPt;

  /** Kỳ hạn tính bằng tháng — cách bảng giá và hợp đồng nói về thẻ hội viên. */
  soThang?: number;
  /** Kỳ hạn tính bằng ngày, cho hàng bán lẻ và hạn dùng của gói PT. */
  thoiHanNgay?: number;
  /** Số buổi của gói PT / combo. */
  soBuoi?: number;
  /** Gói gia đình: số người dùng chung thẻ (FML2 = 2, FML3 = 3). */
  soNguoi?: number;
  /** Mỗi khách chỉ mua được bấy nhiêu lần (PT Start = 1). Bỏ trống = không hạn chế. */
  gioiHanMoiNguoi?: number;
  /** 03/11 — đặt cọc / trả góp: % tối thiểu phải thu để phát hành, ký, kích hoạt gói (100 = thu đủ). */
  thuToiThieuPhanTram?: number;
  /** S-15: minimum amount to collect before activation; when set it replaces thuToiThieuPhanTram. */
  activationMinAmount?: Vnd | null;

  /* PHẠM VI CLB LÀ MỘT DANH SÁCH, không phải một CLB.

     Bảng giá thật có gói bán ở một CLB và gói "3 CLB ở Eco" đắt hơn; mô hình cũ
     chỉ giữ được một id nên phải tách thành hai sản phẩm rời. Danh sách rỗng
     hoặc bỏ trống = bán ở mọi CLB. */
  locationIds?: string[];
  locationNames?: string[];

  trangThai: SanPhamStatus;
  ngayTao: IsoDate;

  /** PRD-01 "có cần hợp đồng". Backend cũ không trả thì coi như MBS / PT cần. */
  canHopDong?: boolean;
  /** Chỉ Phí dịch vụ: tự lập đơn phí khi duyệt yêu cầu loại này. */
  phiDung?: PhiDung;
  phienBanTrangThai?: TrangThaiPhienBan;
  /** Chỉ vé trải nghiệm. */
  ve?: CauHinhVe;
  /** Giá đã lên lịch, chưa tới ngày. */
  phienBanNhap?: PhienBanNhap;
}

/* '-' đứng đầu là giảm dần, giống quy ước `sort` ở lib/api/types.ts. */
export type SapXepSanPham = 'loai' | 'ten' | '-ten' | 'gia' | '-gia' | '-moi';

export const SAP_XEP_ORDER: SapXepSanPham[] = ['loai', 'ten', '-gia', 'gia', '-moi'];

export type CheDoXemSanPham = 'bang' | 'the';

/* CÁC BỘ LỌC NHIỀU GIÁ TRỊ đi thành MẢNG.

   Quản lý hay hỏi "gói 3 và 6 tháng còn bán ở West Bay và Lake không" — một ô
   chọn đơn không trả lời được câu đó. Mảng rỗng và `undefined` cùng nghĩa
   "không lọc"; `api.ts` nối bằng dấu phẩy khi gửi lên. */
export interface SanPhamListParams {
  page: number;
  pageSize: number;
  search?: string;
  loai?: LoaiSanPham[];
  trangThai?: SanPhamStatus[];
  loaiHinh?: LoaiHinhTap[];
  /** Cùng ô "Loại hình" với `loaiHinh`; backend ghép hai trục bằng HOẶC. */
  nhomPt?: LocNhomPt[];
  /** CLB đang xem (thanh trên cùng) — sản phẩm không gắn CLB nào vẫn được trả. */
  locationId?: string;
  /** Lọc thêm theo nhiều CLB cụ thể trong phạm vi đang xem. */
  locationIds?: string[];
  sort?: SapXepSanPham;
  /** Ô chọn gói khi lập hợp đồng: chỉ gói đã khai dùng được tại CLB `locationId`. */
  chiBanDuoc?: boolean;
}

/** Bộ lọc người dùng đang chọn trên màn — phần chưa gồm CLB của thanh trên cùng
    và phân trang. */
export interface BoLocSanPham {
  search: string;
  loai: LoaiSanPham[];
  trangThai: SanPhamStatus[];
  loaiHinh: LoaiHinhTap[];
  /** Phản hồi 30/10: ô "Loại hình" lọc được cả gói PT, không chỉ MBS. */
  nhomPt: LocNhomPt[];
  locationIds: string[];
}

export const BO_LOC_RONG: BoLocSanPham = {
  search: '',
  loai: [],
  trangThai: [],
  loaiHinh: [],
  nhomPt: [],
  locationIds: [],
};

/** Form thêm / sửa sản phẩm. */
export interface SanPhamInput {
  ten: string;
  loai: LoaiSanPham;
  moTa?: string;
  giaNiemYet: Vnd;
  thueSuat?: number;
  loaiHinh?: LoaiHinhTap;
  nhomPt?: NhomPt;
  soThang?: number;
  thoiHanNgay?: number;
  soBuoi?: number;
  soNguoi?: number;
  gioiHanMoiNguoi?: number;
  /** 03/11 — % thu tối thiểu để phát hành / kích hoạt (0–100). Bỏ trống = giữ nguyên (gói mới 100). */
  thuToiThieuPhanTram?: number;
  /** S-15: which threshold applies; empty = keep the product's current threshold. */
  activationMode?: ActivationMode;
  /** S-15: minimum amount (VND) when activationMode is 'amount'. */
  activationMinAmount?: Vnd | null;
  locationIds?: string[];
  canHopDong?: boolean;
  phiDung?: PhiDung;
  /** yyyy-MM-dd. Ngày sau hôm nay = giá mới thành phiên bản Nháp. */
  hieuLucTu?: string;
  veDichVu?: DichVuVe;
  veCachTinh?: CachTinhVe;
  veSoBuoi?: number;
  veSoNgay?: number;
  veTinhTu?: TinhTuVe;
  veHanDung?: number;
}

/* HAI KIỂU DƯỚI ĐÂY LÀ HỢP ĐỒNG API CỦA MÀN BÁO CÁO & THỐNG KÊ, không phải của
   màn Sản phẩm. Giữ ở đây vì endpoint nằm dưới tiền tố `/san-pham`, nhưng màn
   Sản phẩm không gọi: nó quản danh mục và giá, không trình bày doanh số. */

/** Doanh số một sản phẩm trong kỳ thống kê. */
export interface DoanhSoSanPham {
  sanPhamId: string;
  soLuong: number;
  doanhThu: Vnd;
  /** 'YYYY-MM-DDTHH:mm' lần bán gần nhất; bỏ trống là chưa bán được lần nào. */
  lanBanCuoi?: string;
}

/** Trả về của `GET /san-pham/thong-ke`. Gộp hợp đồng đã thu tiền và giao dịch
    quầy — hai mạch bán duy nhất của hệ. */
export interface ThongKeSanPham {
  soNgay: number;
  tuNgay: IsoDate;
  denNgay: IsoDate;
  items: DoanhSoSanPham[];
}

export interface TongQuanLoai {
  tong: number;
  dangBan: number;
}

/** Trả về của `GET /san-pham/tong-quan` — đếm trên TOÀN danh mục, không phải
    trang đang xem. Cùng vai trò với phễu của màn Lead. */
export interface TongQuanSanPham {
  tong: number;
  dangBan: number;
  theoLoai: Record<LoaiSanPham, TongQuanLoai>;
  soKhuyenMaiDangChay: number;
}

// Khuyến mãi

/** Hình thức khuyến mãi. `tang-kem` (V48, phản hồi 30/10) = chỉ tặng kèm, không giảm tiền. Hai kiểu
    giảm tiền cũng kèm được quà (tháng / buổi / vật phẩm). */
export type LoaiGiam = 'phan-tram' | 'so-tien' | 'tang-kem';

export const LOAI_GIAM_KHOA: Record<LoaiGiam, string> = {
  'phan-tram': 'khuyenMai.loaiGiam.phan-tram',
  'so-tien': 'khuyenMai.loaiGiam.so-tien',
  'tang-kem': 'khuyenMai.loaiGiam.tang-kem',
};

/* Thứ tự hiện trong ô chọn. Trước đây form lấy từ
   Object.keys(LOAI_GIAM_LABEL) — dựa vào thứ tự khoá của object là dựa vào thứ
   dễ đổi mà không ai để ý. */
export const LOAI_GIAM_ORDER: LoaiGiam[] = ['phan-tram', 'so-tien', 'tang-kem'];

/** Quà tặng kèm của một chương trình. 0 / trống = không tặng. Tháng cộng vào hạn dùng mỗi gói hội viên /
    PT trong phạm vi; buổi cộng vào gói PT; vật phẩm ghi một lần trên hợp đồng. */
export interface QuaTangKem {
  tangThang?: number;
  tangBuoi?: number;
  /** V80 — gift days. */
  tangNgay?: number;
  quaTang?: string;
}

export interface KhuyenMai extends QuaTangKem {
  id: string;
  ma: string;
  ten: string;
  loaiGiam: LoaiGiam;
  /** Phần trăm (0–100) hoặc số tiền VND, tuỳ `loaiGiam`; 0 khi `tang-kem`. */
  giaTri: number;
  tuNgay: IsoDate;
  denNgay: IsoDate;
  /** Rỗng / bỏ trống = áp dụng mọi sản phẩm. */
  sanPhamIds?: string[];
  kichHoat: boolean;
}

export interface KhuyenMaiInput extends QuaTangKem {
  ma: string;
  ten: string;
  loaiGiam: LoaiGiam;
  giaTri: number;
  tuNgay: string;
  denNgay: string;
  sanPhamIds?: string[];
  kichHoat: boolean;
}

/** Trạng thái hiển thị của khuyến mãi — suy ra từ ngày và cờ kích hoạt. */
export type KhuyenMaiStatus = 'dang-chay' | 'sap-toi' | 'het-han' | 'tam-dung';

/* "Tạm dừng" ở đây là trạng thái. Nút cùng chữ trên bảng là
   khuyenMai.tamDungNut ("Pause" chứ không phải "Paused"). Đừng gộp. */
export const KHUYEN_MAI_STATUS_KHOA: Record<KhuyenMaiStatus, string> = {
  'dang-chay': 'khuyenMai.trangThai.dang-chay',
  'sap-toi': 'khuyenMai.trangThai.sap-toi',
  'het-han': 'khuyenMai.trangThai.het-han',
  'tam-dung': 'khuyenMai.trangThai.tam-dung',
};

export const KHUYEN_MAI_STATUS_ORDER: KhuyenMaiStatus[] = [
  'dang-chay',
  'sap-toi',
  'tam-dung',
  'het-han',
];

/** Một khuyến mãi đang áp được lên một sản phẩm, kèm giá ra và phần giảm.
    Dùng ở ngăn chi tiết và tab Bảng giá. */
export interface GiaTheoKhuyenMai {
  khuyenMai: KhuyenMai;
  giaSauGiam: Vnd;
  giamBaoNhieu: Vnd;
}

/** Một dòng của tab Bảng giá: sản phẩm + giá ra theo từng khuyến mãi đang áp
    (rẻ trước). */
export interface DongBangGia {
  sanPham: SanPham;
  ap: GiaTheoKhuyenMai[];
}

/* S-15: activation threshold — a minimum amount (giá sàn) or a percentage of the line total. */
export type ActivationMode = 'amount' | 'percent';

/** PUT /san-pham/activation-threshold: the same threshold for many products. */
export interface ActivationThresholdInput {
  productIds: string[];
  mode: ActivationMode;
  amount?: Vnd;
  percent?: number;
}

export interface ActivationThresholdResult {
  updated: number;
  /** Products left unchanged, with the reason (e.g. the amount is above their price). */
  skipped: { productId: string; name: string | null; reason: string }[];
}
