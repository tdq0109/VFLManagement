/* Cửa công khai của nhóm Hợp đồng. Tầng hàm thuần của nhóm khác thì nhập thẳng
   @/features/hop-dong/hop-dong, vì cửa này kéo theo màn hình .tsx. */
export { HopDongScreen } from './HopDongScreen';
export {
  HANH_DONG_KHOA,
  TRANG_THAI_HOP_DONG_KHOA,
  type DongHopDong,
  type HopDong,
  type ThanhToanHopDong,
  type TrangThaiHienThi,
  type TrangThaiHopDong,
} from './types';
export {
  conPhaiThu,
  daThuDu,
  tienDaThu,
  tinhTongHopDong,
  trangThaiHienThi,
  viSaoKhongChuyenDuoc,
} from './hop-dong';
export { hopDongApi } from './api';
export { NguonGiamPanel, type ChonNguonGiam } from './components/NguonGiamPanel';
export { BangGiaBackend, BangPhanBoDong } from './components/BangGiaBackend';
export { usePreviewGia, inputPreview } from './hooks/usePreviewGia';
export {
  chamTran,
  soTien,
  type DongPreviewInput,
  type DongPreviewKetQua,
  type LoaiHopDong,
  type NguonGiam,
  type PreviewGia,
  type PreviewGiaInput,
  type TienChuoi,
} from './giaHopDong';
