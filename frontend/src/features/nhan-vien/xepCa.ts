import { api } from '@/lib/api';

/* Xếp ca làm việc + giờ hoạt động CLB — khớp VLF_CRM_Backend/.../dto/nhanvien/XepCaViews.java
   (NhanSuController, /api/v1/nhan-su/xep-ca). Giờ dạng HH:mm theo giờ CLB; mốc thời gian ISO. */

export interface ClbCa {
  id: string;
  ten: string;
}

/** 1 = Thứ Hai … 7 = Chủ nhật. */
export interface GioMoCua {
  thu: number;
  nghi: boolean;
  mo?: string;
  dong?: string;
  quaDem: boolean;
}

export interface MauCa {
  id: string;
  ma: string;
  ten: string;
  batDau: string;
  ketThuc: string;
  quaDem: boolean;
  nghiGiuaCaPhut: number;
  soCaSapToi: number;
}

export interface NhanVienCa {
  id: string;
  maNhanVien?: string;
  hoTen: string;
  /** Mã vị trí ở CLB: PT, LE_TAN, SALE, CS, GIAO_VIEN… */
  viTri: string[];
  trangThai: string;
}

export interface CaLam {
  id: string;
  nhanVienId: string;
  locationId: string;
  locationTen: string;
  batDau: string;
  ketThuc: string;
  mauId?: string;
  mauTen?: string;
  nghiGiuaCaPhut: number;
  trangThai: 'scheduled' | 'completed';
  /** Số buổi PT của HLV nằm trong ca. */
  soBuoiPt: number;
  /** Nhân viên tự khai (Lịch làm của tôi) — chỉ người tự khai sửa / huỷ được ở chế độ cá nhân. */
  tuKhai: boolean;
}

/** Loại lịch chặn (employee_busy_blocks.block_kind). */
export const LOAI_CHAN = ['personal_busy', 'internal_work', 'planned_break'] as const;
export type LoaiChan = (typeof LOAI_CHAN)[number];

/** Lịch chặn: khoảng nhân viên bận trong ngày, Lịch PT không cho đặt buổi vào. */
export interface ChanGio {
  id: string;
  nhanVienId: string;
  locationId?: string;
  batDau: string;
  ketThuc: string;
  loai: LoaiChan;
  /** Không có khi riêng tư và người xem không phải chính nhân viên / người xếp ca. */
  lyDo?: string;
  rieng: boolean;
  tuKhai: boolean;
}

/** 'quan-ly' = Nhân sự → Xếp ca; 'ca-nhan' = Lịch PT → Lịch làm của tôi. */
export type CheDoXepCa = 'quan-ly' | 'ca-nhan';

export interface NghiCa {
  nhanVienId: string;
  batDau: string;
  ketThuc: string;
  loai: string;
  trangThai: 'approved' | 'requested';
}

export interface BangCa {
  clb: ClbCa;
  dsClb: ClbCa[];
  tuNgay: string;
  denNgay: string;
  /** Rỗng = CLB chưa khai giờ hoạt động. */
  gioMoCua: GioMoCua[];
  mau: MauCa[];
  nhanVien: NhanVienCa[];
  ca: CaLam[];
  nghi: NghiCa[];
  chan: ChanGio[];
  quyen: { xepCa: boolean; cauHinh: boolean; tuKhai: boolean };
  cheDo: CheDoXepCa;
  /** Nhân viên của người đang xem. */
  toi?: string;
}

export interface BangCaParams {
  cheDo: CheDoXepCa;
  locationId?: string;
  tuNgay: string;
  denNgay: string;
}

export interface TaoChanInput {
  locationId: string;
  /** Bỏ qua ở chế độ cá nhân. */
  nhanVienIds: string[];
  ngays: string[];
  batDau: string;
  ketThuc: string;
  loai: LoaiChan;
  lyDo: string;
  rieng: boolean;
}

export interface TaoCaInput {
  locationId: string;
  nhanVienIds: string[];
  ngays: string[];
  mauId?: string;
  batDau?: string;
  ketThuc?: string;
  quaDem?: boolean;
  nghiGiuaCaPhut?: number;
}

export interface KetQuaCa {
  daTao: number;
  boQua: { nhanVienId: string; ngay: string; lyDo: string }[];
}

export interface SuaCaInput {
  mauId?: string;
  batDau?: string;
  ketThuc?: string;
  quaDem?: boolean;
  nghiGiuaCaPhut?: number;
}

export interface LuuMauInput {
  locationId: string;
  ma: string;
  ten: string;
  batDau: string;
  ketThuc: string;
  quaDem: boolean;
  nghiGiuaCaPhut: number;
}

const BASE = '/v1/nhan-su/xep-ca';
/** Lệnh của chế độ cá nhân nằm dưới /cua-toi (backend chỉ cho thao tác trên chính mình). */
const goc = (cheDo: CheDoXepCa) => (cheDo === 'ca-nhan' ? `${BASE}/cua-toi` : BASE);

export const xepCaApi = {
  bang: (p: BangCaParams): Promise<BangCa> =>
    api.get(goc(p.cheDo), { query: { locationId: p.locationId, tuNgay: p.tuNgay, denNgay: p.denNgay } }),
  taoCa: (cheDo: CheDoXepCa, input: TaoCaInput): Promise<KetQuaCa> => api.post(`${goc(cheDo)}/ca`, input),
  suaCa: (cheDo: CheDoXepCa, id: string, input: SuaCaInput): Promise<CaLam> => api.put(`${goc(cheDo)}/ca/${id}`, input),
  huyCa: (cheDo: CheDoXepCa, id: string): Promise<void> => api.post(`${goc(cheDo)}/ca/${id}/huy`),
  taoChan: (cheDo: CheDoXepCa, input: TaoChanInput): Promise<KetQuaCa> => api.post(`${goc(cheDo)}/chan`, input),
  huyChan: (cheDo: CheDoXepCa, id: string): Promise<void> => api.post(`${goc(cheDo)}/chan/${id}/huy`),
  chepTuan: (input: { locationId: string; tuTuan: string; denTuan: string }): Promise<KetQuaCa> =>
    api.post(`${BASE}/chep-tuan`, input),
  taoMau: (input: LuuMauInput): Promise<MauCa> => api.post(`${BASE}/mau`, input),
  suaMau: (id: string, input: LuuMauInput): Promise<MauCa> => api.put(`${BASE}/mau/${id}`, input),
  luuGioMoCua: (input: { locationId: string; ngay: GioMoCua[] }): Promise<GioMoCua[]> =>
    api.put(`${BASE}/gio-mo-cua`, input),
};

/** Mã vị trí → nhóm lọc trên màn. */
export const NHOM_VI_TRI = ['PT', 'LE_TAN', 'SALE', 'CS', 'GIAO_VIEN'] as const;
