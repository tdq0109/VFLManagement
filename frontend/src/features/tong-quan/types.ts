import type { IsoDate, Vnd } from '@/lib/api/types';
import type { GoiSapHetHan } from '@/features/tai-tuc/types';
import type { LeadStage } from '@/features/lead/types';

/* Kiểu + khoá i18n của Tổng quan; đọc nhãn bằng t(MA_KY_KHOA[m]).

   Tổng quan không có nghiệp vụ riêng, mọi con số là do backend cộng
   (TongQuanService, SRS RPT-01…05, RPT-07). Đừng tự cộng tiền từ danh sách
   hợp đồng ở màn này — hai nguồn số sẽ lệch nhau và không ai biết tin cái nào. */

/** Kỳ xem nhanh. `tuy-chon` = người dùng tự nhập hai đầu ngày. */
export type MaKy = 'hom-nay' | '7-ngay' | '30-ngay' | 'thang-nay' | 'tuy-chon';

export const MA_KY_KHOA: Record<MaKy, string> = {
  'hom-nay': 'tongQuan.ky.hom-nay',
  '7-ngay': 'tongQuan.ky.7-ngay',
  '30-ngay': 'tongQuan.ky.30-ngay',
  'thang-nay': 'tongQuan.ky.thang-nay',
  'tuy-chon': 'tongQuan.ky.tuy-chon',
};

/** Các kỳ hiện thành nút bấm nhanh; `tuy-chon` bật khi người dùng sửa ô ngày. */
export const MA_KY_ORDER: MaKy[] = ['hom-nay', '7-ngay', '30-ngay', 'thang-nay'];

/** Khoảng ngày đóng hai đầu, theo giờ địa phương. */
export interface Ky {
  tuNgay: IsoDate;
  denNgay: IsoDate;
}

/** Một cột của biểu đồ tiền theo ngày (đã quy về tiền thuần). */
export interface DiemDoanhThu {
  ngay: IsoDate;
  doanhThu: Vnd;
  soGiaoDich: number;
}

/* ── Hình dạng JSON của GET /v1/tong-quan (TongQuanViews.java) ── */

/** Thu = phiếu thu đã xác nhận; chi = phiếu chi (hoàn) đã chi; thuần = thu − chi. */
export interface SoTien {
  thu: Vnd;
  chi: Vnd;
  thuan: Vnd;
  soPhieuThu: number;
  soPhieuChi: number;
}

export interface DiemTien {
  ngay: IsoDate;
  thu: Vnd;
  chi: Vnd;
  thuan: Vnd;
  soPhieu: number;
}

export type PhuongThucTien = 'tien-mat' | 'chuyen-khoan' | 'the' | 'khac';

export interface TheoPhuongThuc {
  phuongThuc: PhuongThucTien;
  thu: Vnd;
  chi: Vnd;
  thuan: Vnd;
}

export interface CaHomNay {
  dangMo: number;
  daDong: number;
  soClbDaChot: number;
  soClb: number;
}

export interface TienTongQuan {
  homNay: SoTien;
  ky: SoTien;
  kyTruoc: SoTien;
  /** Thưa — chỉ ngày có phát sinh; dienDayChuoiNgay() lo phần điền 0. */
  theoNgay: DiemTien[];
  theoPhuongThuc: TheoPhuongThuc[];
  caHomNay: CaHomNay;
}

/** Chốt tại thời điểm xem, không thuộc kỳ nào. */
export interface CongNoTongQuan {
  conPhaiThu: Vnd;
  soDon: number;
  choXacMinh: Vnd;
}

export interface VaoCuaTongQuan {
  homNay: number;
  ky: number;
  kyTruoc: number;
  tuChoiKy: number;
  theoNgay: { ngay: IsoDate; so: number }[];
}

export interface PheuLead {
  taoTrongKy: number;
  taoKyTruoc: number;
  thanhCong: number;
  /** % — null khi kỳ không có lead. */
  tyLeChuyenDoi: number | null;
  /** Đủ 9 giai đoạn theo thứ tự SRS. */
  giaiDoan: { giaiDoan: LeadStage; soLead: number }[];
}

export interface SapHetHanTongQuan {
  tong: number;
  goiThoiHan: number;
  goiPt: number;
  /** Tối đa 10 gói gấp nhất. */
  danhSach: GoiSapHetHan[];
}

/** Mỗi khối là null khi người xem không có quyền báo cáo tương ứng (REPORT_FINANCE /
    REPORT_OPERATION / REPORT_SALES) ở CLB nào trong phạm vi — màn ẩn khối đó. */
export interface TongQuan {
  tuNgay: IsoDate;
  denNgay: IsoDate;
  /** "Hôm nay" theo giờ CLB đang xem. */
  homNay: IsoDate;
  locationId: string | null;
  tien: TienTongQuan | null;
  congNo: CongNoTongQuan | null;
  hoiVien: { dangHoatDong: number } | null;
  vaoCua: VaoCuaTongQuan | null;
  pheuLead: PheuLead | null;
  sapHetHan: SapHetHanTongQuan | null;
}

export interface TongQuanParams {
  tuNgay: string;
  denNgay: string;
  locationId?: string;
}
