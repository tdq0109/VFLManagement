import { api } from '@/lib/api';
import type { DangKyHoSo, DoiTuongKhuonMat, HoSoKhuonMat, KetQuaGhep, LenhDangKy, LocSuKien, LuuThietBi, NguoiTrenMay, ThietBi, TrangSuKien, UngVienGhep } from './types';

/* Nơi duy nhất biết đường dẫn của màn Máy chấm công khuôn mặt.
     ThietBiKhuonMatController  @RequestMapping("/api/v1/thiet-bi-khuon-mat")
   Webhook của máy (/api/v1/tich-hop/...) không đi qua frontend. */

const BASE = '/v1/thiet-bi-khuon-mat';

/** Lọc danh sách hồ sơ. */
export interface LocHoSo {
  locationId?: string;
  q?: string;
  khachId?: string;
  nhanVienId?: string;
  doiTuong?: DoiTuongKhuonMat;
}

const rong = (s?: string) => (s && s.trim() ? s.trim() : undefined);

export const khuonMatApi = {
  /** `doiTuong: 'hoi-vien'` → chỉ máy cho hội viên vào cửa (lễ tân xem được). */
  dsThietBi(locationId?: string, doiTuong?: DoiTuongKhuonMat): Promise<ThietBi[]> {
    return api.get<ThietBi[]>(BASE, { query: { locationId, doiTuong } });
  },

  taoThietBi(input: LuuThietBi): Promise<ThietBi> {
    return api.post<ThietBi>(BASE, input);
  },

  suaThietBi(id: string, input: LuuThietBi): Promise<ThietBi> {
    return api.patch<ThietBi>(`${BASE}/${id}`, input);
  },

  suKien(loc: LocSuKien): Promise<TrangSuKien> {
    return api.get<TrangSuKien>(`${BASE}/su-kien`, {
      query: {
        locationId: loc.locationId,
        thietBiId: rong(loc.thietBiId),
        trangThai: rong(loc.trangThai),
        loaiNguoi: rong(loc.loaiNguoi),
        tuNgay: rong(loc.tuNgay),
        denNgay: rong(loc.denNgay),
        q: rong(loc.q),
        trang: loc.trang,
        kichThuoc: loc.kichThuoc,
      },
    });
  },

  nguoi(locationId?: string, chiChuaGhep = false): Promise<NguoiTrenMay[]> {
    return api.get<NguoiTrenMay[]>(`${BASE}/nguoi`, { query: { locationId, chiChuaGhep } });
  },

  ungVien(q: string, locationId?: string, doiTuong?: DoiTuongKhuonMat): Promise<UngVienGhep[]> {
    return api.get<UngVienGhep[]>(`${BASE}/ung-vien`, { query: { q, locationId, doiTuong } });
  },

  /** Ghép tay rồi backend xử lý lại sự kiện chưa ghép của người đó (chấm công / lượt vào). */
  ghep(thietBiId: string, input: { maNguoiTrenMay: string; khachId?: string; nhanVienId?: string }): Promise<KetQuaGhep> {
    return api.post<KetQuaGhep>(`${BASE}/${thietBiId}/nguoi`, input);
  },

  boGhep(thietBiId: string, maNguoiTrenMay: string): Promise<void> {
    return api.delete<void>(`${BASE}/${thietBiId}/nguoi/${encodeURIComponent(maNguoiTrenMay)}`);
  },

  /** `boQuaCu`: Quản lý đã xác minh một sự kiện vào cửa cũ (máy gửi bù) — vẫn ghi lượt. */
  xuLyLai(suKienId: string, boQuaCu: boolean): Promise<Record<string, number>> {
    return api.post<Record<string, number>>(`${BASE}/su-kien/${suKienId}/xu-ly-lai`, undefined, { query: { boQuaCu } });
  },

  /* V62 — hồ sơ khuôn mặt (ảnh + đồng ý). Lưu xong backend xếp lệnh cho từng máy được chọn; face-bridge trong
     LAN lấy lệnh và gửi xuống máy. Webcam quầy (POC) do màn gọi riêng qua /api/khuon-mat. */
  dsHoSo(loc: LocHoSo): Promise<HoSoKhuonMat[]> {
    return api.get<HoSoKhuonMat[]>(`${BASE}/ho-so`, {
      query: { locationId: loc.locationId, q: rong(loc.q), khachId: loc.khachId, nhanVienId: loc.nhanVienId, doiTuong: loc.doiTuong },
    });
  },

  luuHoSo(input: DangKyHoSo): Promise<HoSoKhuonMat> {
    return api.post<HoSoKhuonMat>(`${BASE}/ho-so`, input);
  },

  /** Rút đồng ý: backend xoá ảnh và gửi lệnh xoá xuống các máy đã có người này. */
  rutDongY(hoSoId: string): Promise<HoSoKhuonMat> {
    return api.delete<HoSoKhuonMat>(`${BASE}/ho-so/${hoSoId}`);
  },

  anhHoSo(hoSoId: string): Promise<Blob> {
    return api.getBlob(`${BASE}/ho-so/${hoSoId}/anh`);
  },

  /** Đẩy lên máy này mọi hồ sơ đã có trên máy khác cùng CLB (máy mới / máy vừa reset). */
  dayHoSo(thietBiId: string): Promise<{ soLenh: number }> {
    return api.post<{ soLenh: number }>(`${BASE}/${thietBiId}/day-ho-so`);
  },

  dsDangKy(locationId?: string): Promise<LenhDangKy[]> {
    return api.get<LenhDangKy[]>(`${BASE}/dang-ky-mat`, { query: { locationId } });
  },

  huyDangKy(lenhId: string): Promise<void> {
    return api.delete<void>(`${BASE}/dang-ky-mat/${lenhId}`);
  },
};
