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

   Bốn khái niệm giá, càng đừng lẫn:

   - `giaNiemYet` — giá treo bảng, CHƯA VAT. Mọi phép tính nội bộ chạy trên số
     này, đúng như bảng giá chuẩn.
   - `thueSuat` — 0.08 cho hàng chịu VAT 8%. Giá khách trả = niêm yết × (1+thuế),
     tính bằng `giaGomVat()` chứ không lưu, để không bao giờ lệch hai con số.
   - `giaSan` — MỨC BÁN THẤP NHẤT (chưa VAT). Nhìn con số này là biết bán thấp
     nhất bao nhiêu, không phải trừ thêm ràng buộc nào nữa.
   - `uuDaiToiDa` — CÙNG NGƯỠNG ẤY đọc bằng phần trăm: (niêm yết − sàn) / niêm
     yết. Quyết định 19/09: hai trường là một ngưỡng hai đơn vị, không phải hai
     ranh giới độc lập. Sửa ô nào backend cũng ghi đồng bộ cả hai, lấy tiền làm
     bản gốc vì phần trăm chỉ lưu được 4 chữ số thập phân.
   ============================================================================ */

/** Loại thẻ — cột "LOẠI THẺ" của sổ doanh số. */
export type LoaiSanPham = 'mbs' | 'pt' | 'ban-le';

export const LOAI_SAN_PHAM_KHOA: Record<LoaiSanPham, string> = {
  mbs: 'sanPham.loai.mbs',
  pt: 'sanPham.loai.pt',
  'ban-le': 'sanPham.loai.ban-le',
};

export const LOAI_SAN_PHAM_ORDER: LoaiSanPham[] = ['mbs', 'pt', 'ban-le'];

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

  /** Giá treo bảng, CHƯA VAT. */
  giaNiemYet: Vnd;
  /** Mức bán thấp nhất được phép, chưa VAT. 0 = chưa đặt. Xem khối đầu tệp:
      trường này và `uuDaiToiDa` là một ngưỡng, hai đơn vị. */
  giaSan: Vnd;
  /** 0.08 nghĩa là VAT 8%. Bỏ trống coi như 0 — hàng không chịu thuế. */
  thueSuat?: number;
  /** Ngưỡng ấy dưới dạng tỉ lệ, 0–1 (0.3 = giảm tối đa 30%, tức sàn = 70% niêm yết). */
  uuDaiToiDa?: number;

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

  /* PHẠM VI CLB LÀ MỘT DANH SÁCH, không phải một CLB.

     Bảng giá thật có gói bán ở một CLB và gói "3 CLB ở Eco" đắt hơn; mô hình cũ
     chỉ giữ được một id nên phải tách thành hai sản phẩm rời. Danh sách rỗng
     hoặc bỏ trống = bán ở mọi CLB. */
  locationIds?: string[];
  locationNames?: string[];

  trangThai: SanPhamStatus;
  ngayTao: IsoDate;
}

/* Bốn cảnh báo của danh mục — hàng việc của quản lý khi mở màn Sản phẩm.

   Tất cả đều nói về GIÁ và TRẠNG THÁI BÁN, không cái nào cần tới doanh số: màn
   này quản lý danh mục, còn bán được bao nhiêu là việc của màn Báo cáo & thống
   kê. Từng có thêm cảnh báo "chưa bán được" ở đây rồi bỏ, vì nó kéo cả một
   truy vấn doanh thu vào một màn không nói về doanh thu.

   Máy chủ đếm và lọc theo đúng bộ mã này (xem `canhBaoCua` trong
   tools/mock-dotnet.mjs), màn tô lại trên từng dòng bằng `canhBaoSanPham()` ở
   gia.ts. Hai nơi cùng luật, sửa một bên thì sửa nốt bên kia. */
export type CanhBaoSanPham = 'chua-gia-san' | 'bien-mong' | 'km-pha-san' | 'ngung-ban';

export const CANH_BAO_ORDER: CanhBaoSanPham[] = [
  'chua-gia-san',
  'km-pha-san',
  'bien-mong',
  'ngung-ban',
];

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
  nhomPt?: NhomPt[];
  /** CLB đang xem (thanh trên cùng) — sản phẩm không gắn CLB nào vẫn được trả. */
  locationId?: string;
  /** Lọc thêm theo nhiều CLB cụ thể trong phạm vi đang xem. */
  locationIds?: string[];
  canhBao?: CanhBaoSanPham;
  sort?: SapXepSanPham;
}

/** Bộ lọc người dùng đang chọn trên màn — phần chưa gồm CLB của thanh trên cùng
    và phân trang. */
export interface BoLocSanPham {
  search: string;
  loai: LoaiSanPham[];
  trangThai: SanPhamStatus[];
  loaiHinh: LoaiHinhTap[];
  locationIds: string[];
  canhBao?: CanhBaoSanPham;
}

export const BO_LOC_RONG: BoLocSanPham = {
  search: '',
  loai: [],
  trangThai: [],
  loaiHinh: [],
  locationIds: [],
};

/** Form thêm / sửa. Giá sàn không ở đây, có endpoint riêng vì cần quyền cao
    hơn. */
export interface SanPhamInput {
  ten: string;
  loai: LoaiSanPham;
  moTa?: string;
  giaNiemYet: Vnd;
  thueSuat?: number;
  uuDaiToiDa?: number;
  loaiHinh?: LoaiHinhTap;
  nhomPt?: NhomPt;
  soThang?: number;
  thoiHanNgay?: number;
  soBuoi?: number;
  soNguoi?: number;
  gioiHanMoiNguoi?: number;
  locationIds?: string[];
}

/** Đặt ngưỡng bán thấp nhất (PATCH /san-pham/:id/gia-san).

    Gửi tiền, gửi phần trăm, hay cả hai đều được — gửi cả hai thì TIỀN thắng.
    Bỏ trống hoặc `giaSan: 0` = xoá ngưỡng, quay về "chưa đặt giá sàn". */
export interface NguongGiaInput {
  giaSan?: Vnd;
  /** 0–1, không phải 0–100. */
  uuDaiToiDa?: number;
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
  canhBao: Record<CanhBaoSanPham, number>;
  soKhuyenMaiDangChay: number;
}

// Khuyến mãi

export type LoaiGiam = 'phan-tram' | 'so-tien';

export const LOAI_GIAM_KHOA: Record<LoaiGiam, string> = {
  'phan-tram': 'khuyenMai.loaiGiam.phan-tram',
  'so-tien': 'khuyenMai.loaiGiam.so-tien',
};

/* Thứ tự hiện trong ô chọn. Trước đây form lấy từ
   Object.keys(LOAI_GIAM_LABEL) — dựa vào thứ tự khoá của object là dựa vào thứ
   dễ đổi mà không ai để ý. */
export const LOAI_GIAM_ORDER: LoaiGiam[] = ['phan-tram', 'so-tien'];

export interface KhuyenMai {
  id: string;
  ma: string;
  ten: string;
  loaiGiam: LoaiGiam;
  /** Phần trăm (0–100) hoặc số tiền VND, tuỳ `loaiGiam`. */
  giaTri: number;
  tuNgay: IsoDate;
  denNgay: IsoDate;
  /** Rỗng / bỏ trống = áp dụng mọi sản phẩm. */
  sanPhamIds?: string[];
  kichHoat: boolean;
}

export interface KhuyenMaiInput {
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
  /** Giá sau giảm đã xuống dưới giá sàn — bán mức này là phá sàn. */
  duoiGiaSan: boolean;
  /** Giảm sâu hơn trần ưu đãi theo chính sách của gói. */
  quaUuDaiToiDa: boolean;
}

/** Một dòng của tab Bảng giá: sản phẩm + giá tốt nhất còn bán được. */
export interface DongBangGia {
  sanPham: SanPham;
  ap: GiaTheoKhuyenMai[];
  /** Giá thấp nhất trong các khuyến mãi KHÔNG phá sàn; không có thì là giá niêm yết. */
  giaTotNhat: Vnd;
}
