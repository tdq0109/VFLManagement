/** Mã tín hiệu đối soát — khớp hằng số trong `DoiSoatService`. */
export type MaTinHieu =
  | 'HOP_DONG_HOAN_TAT_GOI_CHUA_SONG'
  | 'PHIEU_THU_CHUA_PHAN_BO'
  | 'PHAN_BO_LECH'
  | 'GOI_SONG_THIEU_DU_LIEU'
  | 'GOI_HEN_QUA_HAN'
  | 'GOI_MAC_KICH_HOAT';

export interface TinHieu {
  ma: MaTinHieu;
  soLuong: number;
  /**
   * `true` = LỖI hệ thống; `false` = việc cần làm.
   *
   * Phân biệt này quyết định màu và quyết định `sach`. `GOI_MAC_KICH_HOAT` là danh sách gói
   * đang chờ ai đó khai quyền lợi hay cấu hình chính sách — xếp nó cùng hạng với "phân bổ
   * lệch" sẽ khiến bảng lúc nào cũng đỏ và không ai nhìn nữa.
   */
  nghiemTrong: boolean;
}

export interface BangDoiSoat {
  tinHieu: TinHieu[];
  /** Không tín hiệu LỖI nào khác 0. Việc-cần-làm không làm mất trạng thái sạch. */
  sach: boolean;
}

/**
 * Một dòng chẩn đoán.
 *
 * Bản đồ cột → giá trị, không phải một kiểu riêng cho mỗi tín hiệu: sáu view có sáu bộ cột
 * khác nhau, và sáu kiểu chỉ để hiển thị một bảng sẽ là sáu chỗ phải sửa mỗi lần backend thêm
 * một cột chẩn đoán. Backend đã chuyển mọi giá trị sang chuỗi.
 */
export type DongChiTiet = Record<string, string | null>;

export interface KetQuaKichHoatDenHan {
  daKichHoat: number;
  hong: number;
}
