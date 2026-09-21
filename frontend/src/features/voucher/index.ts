/* Cửa công khai của nhóm Voucher. Màn Hợp đồng và POS sau này dùng lại
   `KiemMaBox` và `useSuDungVoucher` từ đây, không import sâu vào trong. */
export { VoucherTab } from './components/VoucherTab';
export { KiemMaBox } from './components/KiemMaBox';
export { voucherApi } from './api';
export {
  useDotVoucher,
  useKiemMa,
  useMaVoucher,
  usePhatHanhVoucher,
  useSuDungVoucher,
  useThuHoiVoucher,
} from './hooks';
export {
  LOAI_DOT_KHOA,
  LOAI_DOT_ORDER,
  LOAI_UU_DAI_KHOA,
  LOAI_UU_DAI_ORDER,
  TRANG_THAI_DOT_KHOA,
  TRANG_THAI_MA_KHOA,
  TRANG_THAI_MA_ORDER,
  type DotVoucher,
  type DotVoucherInput,
  type KetQuaKiemMa,
  type LoaiDotVoucher,
  type LoaiUuDai,
  type MaVoucher,
  type TrangThaiDot,
  type TrangThaiMa,
} from './types';
