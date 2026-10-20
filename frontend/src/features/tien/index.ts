/* Cửa công khai của nhóm Tiền (đợt C: biên nhận, công nợ, thu thừa, hoàn tiền) — c_tien sở hữu.
   Các tên dưới đây là hợp đồng giao diện với c_hopdong / c_goi: không đổi tên, không xoá. */
export { CongNoHopDong, type CongNoHopDongProps } from './components/CongNoHopDong';
export { BienNhanNut, type BienNhanNutProps } from './components/BienNhanNut';
export { YeuCauHoanForm, type YeuCauHoanFormProps, type LyDoHoan } from './components/YeuCauHoanForm';
/* Thêm (c_tien): khu công nợ hồ sơ khách, màn hàng chờ hoàn, trang in biên nhận, kiểu dữ liệu. */
export { CongNoKhachHang, type CongNoKhachHangProps } from './components/CongNoKhachHang';
export { BienNhanTrang, type BienNhanTrangProps } from './components/BienNhanTrang';
export { HoanTienScreen } from './HoanTienScreen';
export { tienApi } from './api';
export type * from './types';
