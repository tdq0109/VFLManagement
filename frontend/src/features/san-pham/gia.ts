import { toIsoDate } from '@/lib/format';
import type { ThamSo } from '@/lib/i18n';
import type { IsoDate, Vnd } from '@/lib/api/types';
import {
  THUE_SUAT_MAC_DINH,
  type DongBangGia,
  type GiaTheoKhuyenMai,
  type KhuyenMai,
  type KhuyenMaiStatus,
  type QuaTangKem,
  type SanPham,
} from './types';

/**
 * Gói PT: mỗi buổi có hạn 4 ngày, nhân theo số buổi — cùng hằng số backend `HanDungGoi.NGAY_MOI_BUOI_PT`.
 * Phần của gói nằm trong thời hạn phiên bản giá (`thoiHanNgay = số buổi × 4`, backend tự ghi); buổi PT
 * tặng kèm của dòng hợp đồng cộng thêm `buổi tặng × 4` ngày.
 */
export const NGAY_MOI_BUOI_PT = 4;

/* Quy tắc giá — hàm thuần, không import React. Tách khỏi component vì đây là
   chỗ tiền chạy qua. Backend vẫn phải kiểm lại.

   CẢ HỆ BÁN MỘT GIÁ: giá niêm yết. Khuyến mãi và voucher vẫn giảm trên giá ấy,
   nhưng không còn ngưỡng nào để so hay để cảnh báo.

   MỌI PHÉP TÍNH CHẠY TRÊN GIÁ CHƯA VAT, đúng như bảng giá chuẩn: khuyến mãi
   giảm trên số chưa thuế, rồi cộng VAT ở bước cuối cùng khi hiện cho khách.
   Làm ngược lại (giảm trên giá đã thuế) là lệch vài chục nghìn mỗi hợp đồng và
   không đối chiếu được với sổ doanh số.

   Các hàm kiểm tra trả khoá i18n chứ không trả câu tiếng Việt; null vẫn giữ
   nghĩa "không có lỗi". */

/** Kiểm tra giá trị khuyến mãi hợp lệ theo loại giảm. Trả khoá i18n hoặc
    null. */
export function kiemTraGiaTriGiam(loaiGiam: KhuyenMai['loaiGiam'], giaTri: number): string | null {
  if (loaiGiam === 'tang-kem') return null;
  if (giaTri <= 0) return 'sanPham.loi.giamPhaiLonHon0';
  if (loaiGiam === 'phan-tram' && giaTri > 100) return 'sanPham.loi.phanTramQua100';
  return null;
}

/** Giá sau khi áp khuyến mãi. Không bao giờ âm. */
export function giaSauGiam(giaGoc: number, khuyenMai: Pick<KhuyenMai, 'loaiGiam' | 'giaTri'>): number {
  if (khuyenMai.loaiGiam === 'tang-kem') return giaGoc;
  const giam =
    khuyenMai.loaiGiam === 'phan-tram'
      ? Math.round((giaGoc * khuyenMai.giaTri) / 100)
      : khuyenMai.giaTri;
  return Math.max(0, giaGoc - giam);
}

/** Chương trình có quà tặng kèm nào không. */
export function coQuaTang(km: QuaTangKem): boolean {
  return (km.tangThang ?? 0) > 0 || (km.tangNgay ?? 0) > 0 || (km.tangBuoi ?? 0) > 0 || !!km.quaTang?.trim();
}

/** "Chỉ tặng kèm" phải tặng ít nhất một thứ. Trả khoá i18n hoặc null. */
export function kiemTraQuaTang(km: Pick<KhuyenMai, 'loaiGiam'> & QuaTangKem): string | null {
  if ((km.tangThang ?? 0) < 0 || (km.tangThang ?? 0) > 60) return 'khuyenMai.loi.tangThang';
  if ((km.tangBuoi ?? 0) < 0 || (km.tangBuoi ?? 0) > 200) return 'khuyenMai.loi.tangBuoi';
  if ((km.tangNgay ?? 0) < 0 || (km.tangNgay ?? 0) > 366) return 'khuyenMai.loi.tangNgay';
  if (km.loaiGiam === 'tang-kem' && !coQuaTang(km)) return 'khuyenMai.loi.chuaChonQua';
  return null;
}

/** Tóm tắt quà để hiện trên bảng / ô chọn: "tặng 1 tháng, 2 buổi PT, 1 áo VFL". Chuỗi rỗng = không quà.
    `t` truyền vào để hàm vẫn thuần. */
export function moTaQuaTang(km: QuaTangKem, t: (k: string, v?: ThamSo) => string): string {
  const phan: string[] = [];
  if ((km.tangThang ?? 0) > 0) phan.push(t('khuyenMai.qua.thang', { n: km.tangThang! }));
  if ((km.tangNgay ?? 0) > 0) phan.push(t('khuyenMai.qua.ngay', { n: km.tangNgay! }));
  if ((km.tangBuoi ?? 0) > 0) phan.push(t('khuyenMai.qua.buoi', { n: km.tangBuoi! }));
  if (km.quaTang?.trim()) phan.push(km.quaTang.trim());
  return phan.length === 0 ? '' : t('khuyenMai.qua.tang', { ds: phan.join(', ') });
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

/* ---------------------------------------------------------------------------
   Khuyến mãi và bảng giá
   --------------------------------------------------------------------------- */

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
  return khuyenMaiDangChay(ds, homNay)
    .filter((km) => apDungCho(km, sanPham.id))
    .map((km) => {
      const gia = giaSauGiam(sanPham.giaNiemYet, km);
      return { khuyenMai: km, giaSauGiam: gia, giamBaoNhieu: sanPham.giaNiemYet - gia };
    })
    .sort((a, b) => a.giaSauGiam - b.giaSauGiam);
}

/** Một dòng bảng giá: sản phẩm cùng giá ra theo từng khuyến mãi đang áp. */
export function dongBangGia(
  sanPham: SanPham,
  ds: KhuyenMai[],
  homNay: Date = new Date(),
): DongBangGia {
  return { sanPham, ap: giaTheoKhuyenMai(sanPham, ds, homNay) };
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

/** Một dòng đã tính đủ thứ màn cần vẽ. Bảng, lưới thẻ và bảng giá đọc chung
    kiểu này. */
export type DongSanPhamMan = DongBangGia;

/** Ghép danh sách sản phẩm với khuyến mãi thành các dòng để vẽ. */
export function dungDongMan(
  sanPhams: SanPham[],
  khuyenMai: KhuyenMai[],
  homNay: Date = new Date(),
): DongSanPhamMan[] {
  return sanPhams.map((sp) => dongBangGia(sp, khuyenMai, homNay));
}
