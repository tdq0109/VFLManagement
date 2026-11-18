import { api } from '@/lib/api';
import type { HoSoVaoCua, KetQuaTim, KetQuaVaoCua, LocLuot, MaQrVaoCua, TrangLuot, TrangThaiMaQr } from './types';

/* Nơi duy nhất biết đường dẫn của màn check-in tại quầy.
     CheckInQuayController  @RequestMapping("/api/v1/check-in") */

const BASE = '/v1/check-in';

/** Khoá chống lặp cho một lần bấm: bấm lại cùng khoá thì backend trả đúng lượt đã tạo. */
export function khoaChongLap(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export const checkInApi = {
  /** CHK-01. `quet` = chuỗi đến từ camera / đầu đọc: không tìm theo tên, không ra ai thì ghi lượt từ chối. */
  tim(q: string, locationId: string, quet: boolean): Promise<KetQuaTim> {
    return api.get<KetQuaTim>(`${BASE}/tim`, { query: { q, locationId, quet } });
  },

  hoSo(khachId: string, locationId: string): Promise<HoSoVaoCua> {
    return api.get<HoSoVaoCua>(`${BASE}/khach/${khachId}`, { query: { locationId } });
  },

  /** Mã QR vào cửa: có mã còn dùng được không (không bao giờ trả chuỗi mã). */
  trangThaiMaQr(khachId: string, locationId: string): Promise<TrangThaiMaQr> {
    return api.get<TrangThaiMaQr>(`${BASE}/khach/${khachId}/ma-qr`, { query: { locationId } });
  },

  /** Cấp mã mới, thu hồi mã cũ. Chuỗi mã chỉ có trong response này. */
  capMaQr(khachId: string, locationId: string): Promise<MaQrVaoCua> {
    return api.post<MaQrVaoCua>(`${BASE}/khach/${khachId}/ma-qr`, undefined, { query: { locationId } });
  },

  thuHoiMaQr(khachId: string, locationId: string): Promise<void> {
    return api.delete<void>(`${BASE}/khach/${khachId}/ma-qr`, { query: { locationId } });
  },

  vaoCua(input: { khachId: string; locationId: string; quyen?: string; idempotencyKey: string }): Promise<KetQuaVaoCua> {
    return api.post<KetQuaVaoCua>(`${BASE}/vao-cua`, input);
  },

  /** CHK-07: lễ tân đề nghị, Quản lý CLB duyệt bằng tài khoản + mật khẩu của mình (gửi trong thân POST,
      không qua URL; phiên lễ tân không đổi). */
  ngoaiLe(input: {
    khachId: string;
    locationId: string;
    lyDo: string;
    luotTuChoiId?: string;
    quanLy: string;
    matKhau: string;
  }): Promise<KetQuaVaoCua> {
    return api.post<KetQuaVaoCua>(`${BASE}/ngoai-le`, input);
  },

  luot(locationId: string, chi: LocLuot, page = 1, pageSize = 20): Promise<TrangLuot> {
    return api.get<TrangLuot>(`${BASE}/luot`, {
      query: { locationId, chi: chi === 'tat-ca' ? undefined : chi, page, pageSize },
    });
  },
};
