import { toIsoDate } from '@/lib/format';
import type { IsoDate, Vnd } from '@/lib/api/types';
import {
  THUE_SUAT_MAC_DINH,
  type CanhBaoSanPham,
  type DongBangGia,
  type GiaTheoKhuyenMai,
  type KhuyenMai,
  type KhuyenMaiStatus,
  type SanPham,
} from './types';

/* Quy tắc giá — hàm thuần, không import React. Tách khỏi component vì đây là
   chỗ tiền chạy qua: sai một phép tính là bán dưới giá vốn hàng loạt. Backend
   vẫn phải kiểm lại.

   MỌI PHÉP TÍNH CHẠY TRÊN GIÁ CHƯA VAT, đúng như bảng giá chuẩn: khuyến mãi,
   giá sàn, ưu đãi tối đa đều so trên số chưa thuế, rồi cộng VAT ở bước cuối
   cùng khi hiện cho khách. Làm ngược lại (giảm trên giá đã thuế) là lệch vài
   chục nghìn mỗi hợp đồng và không đối chiếu được với sổ doanh số.

   Ba hàm kiểm tra trả khoá i18n chứ không trả câu tiếng Việt; null vẫn giữ
   nghĩa "không có lỗi". */

/** Giá sàn không được cao hơn giá niêm yết. Trả khoá i18n hoặc null. */
export function kiemTraGiaSan(giaNiemYet: number, giaSan: number): string | null {
  if (giaSan < 0) return 'sanPham.loi.giaSanAm';
  if (giaSan > giaNiemYet) {
    return 'sanPham.loi.giaSanCaoHon';
  }
  return null;
}

/** Kiểm tra giá trị khuyến mãi hợp lệ theo loại giảm. Trả khoá i18n hoặc
    null. */
export function kiemTraGiaTriGiam(loaiGiam: KhuyenMai['loaiGiam'], giaTri: number): string | null {
  if (giaTri <= 0) return 'sanPham.loi.giamPhaiLonHon0';
  if (loaiGiam === 'phan-tram' && giaTri > 100) return 'sanPham.loi.phanTramQua100';
  return null;
}

/** Giá sau khi áp khuyến mãi, chưa xét giá sàn. Không bao giờ âm. */
export function giaSauGiam(giaGoc: number, khuyenMai: Pick<KhuyenMai, 'loaiGiam' | 'giaTri'>): number {
  const giam =
    khuyenMai.loaiGiam === 'phan-tram'
      ? Math.round((giaGoc * khuyenMai.giaTri) / 100)
      : khuyenMai.giaTri;
  return Math.max(0, giaGoc - giam);
}

/** Khuyến mãi có kéo giá sản phẩm xuống dưới giá sàn không. */
export function viPhamGiaSan(
  sanPham: Pick<SanPham, 'giaNiemYet' | 'giaSan'>,
  khuyenMai: Pick<KhuyenMai, 'loaiGiam' | 'giaTri'>,
): boolean {
  return giaSauGiam(sanPham.giaNiemYet, khuyenMai) < sanPham.giaSan;
}

/** Trạng thái hiển thị của khuyến mãi tại ngày `homNay` (mặc định: hôm nay).
    So sánh theo chuỗi 'YYYY-MM-DD' nên không dính lệch múi giờ. */
export function trangThaiKhuyenMai(
  khuyenMai: Pick<KhuyenMai, 'tuNgay' | 'denNgay' | 'kichHoat'>,
  homNay: Date = new Date(),
): KhuyenMaiStatus {
  if (!khuyenMai.kichHoat) return 'tam-dung';
  const ngay = toIsoDate(homNay);
  if (ngay < khuyenMai.tuNgay) return 'sap-toi';
  if (ngay > khuyenMai.denNgay) return 'het-han';
  return 'dang-chay';
}

/** Khoảng ngày hợp lệ: từ ngày không được sau đến ngày. Trả khoá i18n hoặc
    null. */
export function kiemTraKhoangNgay(tuNgay: string, denNgay: string): string | null {
  if (!tuNgay || !denNgay) return null;
  return tuNgay > denNgay ? 'sanPham.loi.ngayNguoc' : null;
}

/* ---------------------------------------------------------------------------
   VAT và các giá dẫn xuất
   --------------------------------------------------------------------------- */

/** Thuế suất thực tế của một sản phẩm; bỏ trống coi như không chịu thuế. */
export function thueSuatCua(sanPham: Pick<SanPham, 'thueSuat'>): number {
  return sanPham.thueSuat ?? 0;
}

/** Tiền thuế của một mức giá chưa VAT. Làm tròn đồng, không giữ phần lẻ. */
export function tienThue(giaChuaVat: number, thueSuat: number): Vnd {
  return Math.round(giaChuaVat * thueSuat);
}

/** Giá khách trả: chưa VAT + thuế. Luôn TÍNH, không lưu — lưu cả hai là sớm
    muộn có một cặp lệch nhau mà không ai biết cái nào đúng. */
export function giaGomVat(giaChuaVat: number, thueSuat: number = THUE_SUAT_MAC_DINH): Vnd {
  return giaChuaVat + tienThue(giaChuaVat, thueSuat);
}

/** Giá đã gồm VAT của chính sản phẩm đó. */
export function giaBanCua(sanPham: Pick<SanPham, 'giaNiemYet' | 'thueSuat'>): Vnd {
  return giaGomVat(sanPham.giaNiemYet, thueSuatCua(sanPham));
}

/** Đơn giá một buổi (đã gồm VAT) — con số sale đọc cho khách khi so gói PT.
    `null` khi sản phẩm không tính theo buổi. */
export function donGiaMoiBuoi(sanPham: SanPham): Vnd | null {
  if (!sanPham.soBuoi || sanPham.soBuoi <= 0) return null;
  return Math.round(giaBanCua(sanPham) / sanPham.soBuoi);
}

/** Giá mỗi người của gói gia đình (đã gồm VAT). `null` khi gói một người. */
export function giaMoiNguoi(sanPham: SanPham): Vnd | null {
  if (!sanPham.soNguoi || sanPham.soNguoi <= 1) return null;
  return Math.round(giaBanCua(sanPham) / sanPham.soNguoi);
}

/** Mức thấp nhất chính sách thương mại cho phép (chưa VAT). `null` khi gói
    không đặt trần ưu đãi. */
export function giaSauUuDaiToiDa(sanPham: SanPham): Vnd | null {
  if (!sanPham.uuDaiToiDa || sanPham.uuDaiToiDa <= 0) return null;
  return Math.round(sanPham.giaNiemYet * (1 - sanPham.uuDaiToiDa));
}

/** Mức bán thấp nhất. Từ 19/09 chỉ còn một ngưỡng nên hàm này luôn trả về đúng
    `giaSan`; giữ phép max() làm lưới an toàn phòng khi dữ liệu cũ còn lệch hai
    cột. */
export function mucThapNhatDuocBan(sanPham: SanPham): Vnd | null {
  const theoChinhSach = giaSauUuDaiToiDa(sanPham);
  if (sanPham.giaSan > 0 && theoChinhSach !== null) return Math.max(sanPham.giaSan, theoChinhSach);
  if (sanPham.giaSan > 0) return sanPham.giaSan;
  return theoChinhSach;
}

/* ---------------------------------------------------------------------------
   Biên giá, cảnh báo và bảng giá
   --------------------------------------------------------------------------- */

/** Dưới mức này thì biên giữa giá niêm yết và giá sàn coi là mỏng: hạ giá thêm
    một nhịp là chạm sàn. Cùng ngưỡng với `BIEN_MONG` của máy chủ. */
export const BIEN_MONG = 0.15;

/** Khoảng từ giá niêm yết xuống giá sàn, 0–1. `null` khi chưa đặt giá sàn hoặc
    giá niêm yết bằng 0 — không có khoảng chứ không phải khoảng bằng 0.

    Từ 19/09 con số này KHÔNG còn hiện thành cột riêng: nó bằng đúng
    `uuDaiToiDa` (một ngưỡng hai đơn vị), nên bày cả hai là nói một điều hai
    lần. Giữ hàm vì cảnh báo "biên mỏng" và thanh dư địa vẫn cần nó. */
export function bienGia(sanPham: Pick<SanPham, 'giaNiemYet' | 'giaSan'>): number | null {
  if (!(sanPham.giaSan > 0) || !(sanPham.giaNiemYet > 0)) return null;
  return (sanPham.giaNiemYet - sanPham.giaSan) / sanPham.giaNiemYet;
}

/** Khuyến mãi này có áp lên sản phẩm kia không. Danh sách rỗng = áp mọi sản
    phẩm, đúng như ghi chú ở `KhuyenMai.sanPhamIds`. */
export function apDungCho(khuyenMai: Pick<KhuyenMai, 'sanPhamIds'>, sanPhamId: string): boolean {
  const ds = khuyenMai.sanPhamIds;
  return !ds || ds.length === 0 || ds.includes(sanPhamId);
}

/** Sản phẩm có bán ở CLB này không. Không gắn CLB nào = bán ở mọi CLB. */
export function banTaiClb(sanPham: Pick<SanPham, 'locationIds'>, locationId?: string): boolean {
  if (!locationId) return true;
  const ds = sanPham.locationIds;
  return !ds || ds.length === 0 || ds.includes(locationId);
}

/** Các khuyến mãi đang chạy tại ngày `homNay`. */
export function khuyenMaiDangChay(ds: KhuyenMai[], homNay: Date = new Date()): KhuyenMai[] {
  return ds.filter((km) => trangThaiKhuyenMai(km, homNay) === 'dang-chay');
}

/** Mọi khuyến mãi đang chạy áp lên một sản phẩm, kèm giá ra — rẻ trước. */
export function giaTheoKhuyenMai(
  sanPham: SanPham,
  ds: KhuyenMai[],
  homNay: Date = new Date(),
): GiaTheoKhuyenMai[] {
  const tranChinhSach = giaSauUuDaiToiDa(sanPham);
  return khuyenMaiDangChay(ds, homNay)
    .filter((km) => apDungCho(km, sanPham.id))
    .map((km) => {
      const gia = giaSauGiam(sanPham.giaNiemYet, km);
      return {
        khuyenMai: km,
        giaSauGiam: gia,
        giamBaoNhieu: sanPham.giaNiemYet - gia,
        duoiGiaSan: sanPham.giaSan > 0 && gia < sanPham.giaSan,
        quaUuDaiToiDa: tranChinhSach !== null && gia < tranChinhSach,
      };
    })
    .sort((a, b) => a.giaSauGiam - b.giaSauGiam);
}

/** Một dòng bảng giá: giá tốt nhất là mức thấp nhất KHÔNG phá sàn. Khuyến mãi
    phá sàn vẫn giữ trong `ap` để màn tô cảnh báo, nhưng không được chọn làm giá
    bán — đó chính là việc của giá sàn. */
export function dongBangGia(
  sanPham: SanPham,
  ds: KhuyenMai[],
  homNay: Date = new Date(),
): DongBangGia {
  const ap = giaTheoKhuyenMai(sanPham, ds, homNay);
  const hopLe = ap.filter((x) => !x.duoiGiaSan);
  return {
    sanPham,
    ap,
    giaTotNhat: hopLe.length > 0 ? hopLe[0].giaSauGiam : sanPham.giaNiemYet,
  };
}

/** Cảnh báo của một sản phẩm — cùng bộ luật với `canhBaoCua` ở
    tools/mock-dotnet.mjs (và backend thật sau này). Sửa một bên thì sửa nốt bên
    kia, nếu không số đếm trên thẻ lọc và pill trên dòng sẽ đá nhau.

    Chỉ xét GIÁ và TRẠNG THÁI, không xét doanh số: doanh số là việc của màn Báo
    cáo & thống kê. */
export function canhBaoSanPham(
  sanPham: SanPham,
  ds: KhuyenMai[],
  homNay: Date = new Date(),
): CanhBaoSanPham[] {
  /* Hàng ngừng bán không xét giá nữa — nhắc cũng không sửa gì. */
  if (sanPham.trangThai === 'ngung-ban') return ['ngung-ban'];

  const ra: CanhBaoSanPham[] = [];
  const bien = bienGia(sanPham);
  if (bien === null) ra.push('chua-gia-san');
  else if (bien < BIEN_MONG) ra.push('bien-mong');

  if (giaTheoKhuyenMai(sanPham, ds, homNay).some((x) => x.duoiGiaSan)) ra.push('km-pha-san');
  return ra;
}

/** Số ngày từ hôm nay tới hết `denNgay`; âm là đã qua, 0 là hết hạn hôm nay.

    So sánh theo mốc UTC dựng từ chuỗi 'YYYY-MM-DD' chứ không lấy hiệu hai
    `Date` giờ địa phương: ngày đổi giờ mùa hè lệch 23 hoặc 25 tiếng, chia cho
    86_400_000 là ra số lẻ rồi làm tròn sai một ngày. */
export function soNgayConLai(denNgay: IsoDate, homNay: Date = new Date()): number {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(denNgay);
  if (!m) return 0;
  const den = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  const nay = Date.UTC(homNay.getFullYear(), homNay.getMonth(), homNay.getDate());
  return Math.round((den - nay) / 86_400_000);
}

/** Các sản phẩm mà khuyến mãi này kéo xuống dưới giá sàn. */
export function sanPhamViPham(khuyenMai: KhuyenMai, sanPhams: SanPham[]): SanPham[] {
  return sanPhams.filter(
    (sp) => sp.giaSan > 0 && apDungCho(khuyenMai, sp.id) && viPhamGiaSan(sp, khuyenMai),
  );
}

/** Một dòng đã tính đủ mọi thứ màn cần vẽ: giá theo khuyến mãi, biên và cảnh
    báo. Bảng, lưới thẻ và bảng giá đọc chung kiểu này. */
export interface DongSanPhamMan extends DongBangGia {
  canhBao: CanhBaoSanPham[];
}

/** Ghép danh sách sản phẩm với khuyến mãi thành các dòng để vẽ. */
export function dungDongMan(
  sanPhams: SanPham[],
  khuyenMai: KhuyenMai[],
  homNay: Date = new Date(),
): DongSanPhamMan[] {
  return sanPhams.map((sp) => ({
    ...dongBangGia(sp, khuyenMai, homNay),
    canhBao: canhBaoSanPham(sp, khuyenMai, homNay),
  }));
}
