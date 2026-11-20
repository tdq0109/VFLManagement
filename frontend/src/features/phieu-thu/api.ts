import { api } from '@/lib/api';
import type {
  BangThang,
  BoLocPhieu,
  HopDongConNo,
  LapPhieuInput,
  PhieuThu,
  SoBienNhan,
  SuaPhieuInput,
  DanhSachPhieu,
} from './types';

/* Nơi duy nhất biết đường dẫn của Phiếu thu + Đối soát tháng. Backend: PhieuThuController
   (/api/v1/phieu-thu, /api/v1/doi-soat-thang). JSON trần, id dạng chuỗi. */

export function khoaChongLap(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export const phieuThuApi = {
  danhSach(loc: BoLocPhieu): Promise<DanhSachPhieu> {
    return api.get<DanhSachPhieu>('/v1/phieu-thu', {
      query: {
        locationId: loc.locationId ?? null,
        tuNgay: loc.tuNgay ?? null,
        denNgay: loc.denNgay ?? null,
        phuongThuc: loc.phuongThuc ?? null,
        trangThai: loc.trangThai ?? null,
        q: loc.q ?? null,
        tuGio: loc.tuGio ?? null,
        denGio: loc.denGio ?? null,
        loaiThanhToan: loc.loaiThanhToan ?? null,
        nguoiThuId: loc.nguoiThuId ?? null,
        soTienTu: loc.soTienTu ?? null,
        soTienDen: loc.soTienDen ?? null,
        page: loc.page ?? null,
        pageSize: loc.pageSize ?? null,
      },
    });
  },
  xem(id: string): Promise<PhieuThu> {
    return api.get<PhieuThu>(`/v1/phieu-thu/${id}`);
  },
  hopDongConNo(locationId: string, q?: string): Promise<HopDongConNo[]> {
    return api.get<HopDongConNo[]>('/v1/phieu-thu/hop-dong-con-no', { query: { locationId, q: q ?? null } });
  },
  lap(input: LapPhieuInput): Promise<PhieuThu> {
    return api.post<PhieuThu>('/v1/phieu-thu', input, { headers: { 'Idempotency-Key': input.idempotencyKey } });
  },
  sua(id: string, input: SuaPhieuInput): Promise<PhieuThu> {
    return api.patch<PhieuThu>(`/v1/phieu-thu/${id}`, input);
  },
  huy(id: string, lyDo: string): Promise<PhieuThu> {
    return api.post<PhieuThu>(`/v1/phieu-thu/${id}/huy`, { lyDo });
  },
  /** Đếm lần in; lần 2 trở đi là bản sao và báo Quản lý CLB. */
  in(id: string): Promise<PhieuThu> {
    return api.post<PhieuThu>(`/v1/phieu-thu/${id}/in`, {});
  },
  pdf(id: string): Promise<Blob> {
    return api.getBlob(`/v1/phieu-thu/${id}/pdf`);
  },
  /** Số biên nhận kế tiếp của CLB; gửi `so` thì kiểm luôn mẫu + trùng. */
  soBienNhan(locationId: string, so?: string): Promise<SoBienNhan> {
    return api.get<SoBienNhan>('/v1/phieu-thu/so-bien-nhan', { query: { locationId, so: so || null } });
  },
  anhBill(id: string): Promise<Blob> {
    return api.getBlob(`/v1/phieu-thu/${id}/anh-bill`);
  },
  /** Đính kèm / thay ảnh bill sau khi đã lập phiếu. */
  datAnhBill(id: string, anhBill: string): Promise<PhieuThu> {
    return api.put<PhieuThu>(`/v1/phieu-thu/${id}/anh-bill`, { anhBill });
  },

  /* ── Đối soát tháng ── */
  bangThang(locationId: string, ky?: string): Promise<BangThang> {
    return api.get<BangThang>('/v1/doi-soat-thang', { query: { locationId, ky: ky ?? null } });
  },
  danhDau(locationId: string, khoanThuIds: string[], ketQua: 'khop' | 'lech' | 'bo', ghiChu?: string): Promise<BangThang> {
    return api.post<BangThang>('/v1/doi-soat-thang/danh-dau', { khoanThuIds, ketQua, ghiChu: ghiChu ?? null }, {
      query: { locationId },
    });
  },
  chotThang(locationId: string, ky: string, ghiChu?: string): Promise<BangThang> {
    return api.post<BangThang>('/v1/doi-soat-thang/chot', { locationId, ky, ghiChu: ghiChu ?? null });
  },
};
