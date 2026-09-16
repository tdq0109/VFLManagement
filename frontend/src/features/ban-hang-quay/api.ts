import { api } from '@/lib/api';
import type {
  BanHangInput,
  BoLocGiamSat,
  CaThuNgan,
  ChotNgay,
  ChotNgayInput,
  ChuyenCaInput,
  DongCaInput,
  GiaoDich,
  HangQuay,
  KetQuaChuyenCa,
  MoCaInput,
  NgayLamViecQuay,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Bán vé ngày tại quầy. */

const BASE = '/v1/pos';

export const banHangQuayApi = {
  /** Ca đang mở của chính người đăng nhập tại CLB này. null nếu chưa mở ca. */
  caDangMo(locationId: string): Promise<CaThuNgan | null> {
    return api.get<CaThuNgan | null>(`${BASE}/active-session`, { query: { locationId } });
  },

  moCa(input: MoCaInput): Promise<CaThuNgan> {
    return api.post<CaThuNgan>(`${BASE}/sessions`, input);
  },

  dongCa(caId: string, input: DongCaInput): Promise<CaThuNgan> {
    return api.post<CaThuNgan>(`${BASE}/sessions/${caId}/close`, input);
  },

  /** Hàng bán được tại quầy — vé ngày và phụ kiện đang mở bán. */
  hangQuay(locationId: string): Promise<HangQuay[]> {
    return api.get<HangQuay[]>(`${BASE}/items`, { query: { locationId } });
  },

  banHang(caId: string, input: BanHangInput): Promise<GiaoDich> {
    return api.post<GiaoDich>(`${BASE}/sessions/${caId}/transactions`, input);
  },

  huyGiaoDich(caId: string, giaoDichId: string, lyDo: string): Promise<GiaoDich> {
    return api.patch<GiaoDich>(`${BASE}/sessions/${caId}/transactions/${giaoDichId}/void`, { reason: lyDo });
  },

  /* Giám sát ca. Hai đường dẫn dưới đây là giả định, chưa chốt với đội .NET.
     Backend phải tự chặn theo quyền: không đủ cấp thì 404/403, đừng trả danh
     sách rỗng. */

  /** Mọi ca trong khoảng lọc, của mọi thu ngân, kể cả ca đã đóng — khác
      caDangMo() vốn chỉ trả ca của chính mình. Trả kèm giaoDich vì đối soát
      tính từ giao dịch chứ không tin số tổng backend gửi kèm. */
  danhSachCa(boLoc: BoLocGiamSat): Promise<CaThuNgan[]> {
    return api.get<CaThuNgan[]>(`${BASE}/sessions`, {
      query: {
        fromDate: boLoc.tuNgay ?? null,
        toDate: boLoc.denNgay ?? null,
        locationId: boLoc.locationId ?? null,
        cashierId: boLoc.thuNganId ?? null,
        status: boLoc.trangThai ?? null,
      },
    });
  },

  /** Một ca kèm toàn bộ giao dịch — để mở ra soi từng phiếu. */
  chiTietCa(caId: string): Promise<CaThuNgan> {
    return api.get<CaThuNgan>(`${BASE}/sessions/${caId}`);
  },

  /* Chuyển ca và chốt ngày — vẫn là giả định, chưa chốt với đội .NET. */

  /** Chuyển ca: chốt ca đang chạy rồi mở ngay ca kế tiếp, trong một giao dịch.

      Không có tham số tienDauCa — tiền đầu ca sau là tiền đếm của ca trước, do
      backend gán. Phải nguyên tử: đóng được mà mở hỏng là quầy đứng hình. */
  chuyenCa(caId: string, input: ChuyenCaInput): Promise<KetQuaChuyenCa> {
    return api.post<KetQuaChuyenCa>(`${BASE}/sessions/${caId}/handover`, input);
  },

  /** Một ngày làm việc của một CLB: mọi ca trong ngày + trạng thái chốt. Thu
      ngân gọi được cho CLB của mình, khác danhSachCa() vốn cần cấp leader. */
  ngayLamViec(ngay: string, locationId: string): Promise<NgayLamViecQuay> {
    return api.get<NgayLamViecQuay>(`${BASE}/workday`, { query: { date: ngay, locationId } });
  },

  /** Chốt ngày — khoá ngày lại sau khi nhân viên xác nhận bản tổng kết. */
  chotNgay(input: ChotNgayInput): Promise<ChotNgay> {
    return api.post<ChotNgay>(`${BASE}/close-day`, input);
  },
};
