import { api } from '@/lib/api';
import type {
  Buoi,
  BuoiInput,
  HuanLuyenVien,
  KhoangBuoi,
  LichTuanParams,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Đặt lịch. */

const BASE = '/v1/schedules';

export const datLichApi = {
  /** Lịch một tuần. `tuNgay` là thứ Hai. */
  lichTuan(params: LichTuanParams): Promise<Buoi[]> {
    return api.get<Buoi[]>(`${BASE}/weekly`, {
      query: {
        tuNgay: params.tuNgay,
        locationId: params.locationId,
        loai: params.loai,
        hlvId: params.hlvId,
      },
    });
  },

  /** Lịch của một HLV trong tuần, mọi CLB, để dò trùng lịch. Cố ý không có
      tham số locationId: HLV không thể đứng lớp ở hai CLB cùng lúc. */
  lichHlv(hlvId: string, tuNgay: string): Promise<KhoangBuoi[]> {
    return api.get<KhoangBuoi[]>(`${BASE}/coaches/${hlvId}`, { query: { tuNgay } });
  },

  danhSachHlv(locationId?: string): Promise<HuanLuyenVien[]> {
    return api.get<HuanLuyenVien[]>(`${BASE}/coaches`, { query: { locationId } });
  },

  detail(id: string): Promise<Buoi> {
    return api.get<Buoi>(`${BASE}/sessions/${id}`);
  },

  create(input: BuoiInput): Promise<Buoi> {
    return api.post<Buoi>(`${BASE}/sessions`, input);
  },

  update(id: string, input: BuoiInput): Promise<Buoi> {
    return api.put<Buoi>(`${BASE}/sessions/${id}`, input);
  },

  huyBuoi(id: string): Promise<Buoi> {
    return api.patch<Buoi>(`${BASE}/sessions/${id}/cancel`);
  },

  // Chỗ ngồi

  /** Giữ chỗ tạm (chưa chốt). Backend đặt hạn giữ. */
  giuCho(buoiId: string, hoiVienId: string): Promise<Buoi> {
    return api.post<Buoi>(`${BASE}/sessions/${buoiId}/hold`, { memberId: hoiVienId });
  },

  chotCho(buoiId: string, choId: string): Promise<Buoi> {
    return api.post<Buoi>(`${BASE}/sessions/${buoiId}/seats/${choId}/confirm`);
  },

  boCho(buoiId: string, choId: string): Promise<Buoi> {
    return api.delete<Buoi>(`${BASE}/sessions/${buoiId}/seats/${choId}`);
  },

  // Hàng chờ

  vaoHangCho(buoiId: string, hoiVienId: string): Promise<Buoi> {
    return api.post<Buoi>(`${BASE}/sessions/${buoiId}/waitlist`, { memberId: hoiVienId });
  },

  roiHangCho(buoiId: string, choDoiId: string): Promise<Buoi> {
    return api.delete<Buoi>(`${BASE}/sessions/${buoiId}/waitlist/${choDoiId}`);
  },
};
