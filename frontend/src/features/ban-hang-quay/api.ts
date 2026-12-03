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
  MonthSummary,
  NgayLamViecQuay,
  TrangThaiYeuCauHuy,
  YeuCauHuy,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Bán vé ngày tại quầy. Backend:
   PosController (/api/v1/pos) — ca thu ngân PAY-15, huỷ phiếu có duyệt PAY-13. */

const BASE = '/v1/pos';

export const banHangQuayApi = {
  /** Ca đang mở của két chính tại CLB này — kể cả ca của người khác (cuaToi = false).
      null nếu chưa mở ca. */
  caDangMo(locationId: string): Promise<CaThuNgan | null> {
    /* `?? null`: React Query không nhận undefined làm dữ liệu — thân rỗng phải thành null. */
    return api
      .get<CaThuNgan | null>(`${BASE}/active-session`, { query: { locationId } })
      .then((ca) => ca ?? null);
  },

  moCa(input: MoCaInput): Promise<CaThuNgan> {
    return api.post<CaThuNgan>(`${BASE}/sessions`, input);
  },

  dongCa(caId: string, input: DongCaInput): Promise<CaThuNgan> {
    return api.post<CaThuNgan>(`${BASE}/sessions/${caId}/close`, input);
  },

  /** PAY-15: đối soát ca đã chốt — người khác người thu (backend trả SELF_RECONCILE_NOT_ALLOWED). */
  doiSoatCa(caId: string, ghiChu?: string): Promise<CaThuNgan> {
    return api.post<CaThuNgan>(`${BASE}/sessions/${caId}/reconcile`, { ghiChu: ghiChu || null });
  },

  /** Hàng bán được tại quầy — vé ngày và phụ kiện đang mở bán. */
  hangQuay(locationId: string): Promise<HangQuay[]> {
    return api.get<HangQuay[]>(`${BASE}/items`, { query: { locationId } });
  },

  banHang(caId: string, input: BanHangInput): Promise<GiaoDich> {
    return api.post<GiaoDich>(`${BASE}/sessions/${caId}/transactions`, input);
  },

  /** GỬI YÊU CẦU huỷ — giao dịch chỉ huỷ khi người khác duyệt (PAY-13). */
  huyGiaoDich(caId: string, giaoDichId: string, lyDo: string): Promise<YeuCauHuy> {
    return api.patch<YeuCauHuy>(`${BASE}/sessions/${caId}/transactions/${giaoDichId}/void`, { reason: lyDo });
  },

  /** Yêu cầu huỷ theo CLB / trạng thái. Người duyệt thấy cả CLB, người khác thấy yêu cầu của mình. */
  yeuCauHuy(locationId: string | undefined, trangThai: TrangThaiYeuCauHuy | 'tat-ca'): Promise<YeuCauHuy[]> {
    return api.get<YeuCauHuy[]>(`${BASE}/void-requests`, {
      query: { locationId: locationId ?? null, status: trangThai },
    });
  },

  duyetHuy(id: string, ghiChu?: string): Promise<YeuCauHuy> {
    return api.post<YeuCauHuy>(`${BASE}/void-requests/${id}/approve`, { ghiChu: ghiChu ?? null });
  },

  tuChoiHuy(id: string, ghiChu: string): Promise<YeuCauHuy> {
    return api.post<YeuCauHuy>(`${BASE}/void-requests/${id}/reject`, { ghiChu });
  },

  rutHuy(id: string): Promise<YeuCauHuy> {
    return api.post<YeuCauHuy>(`${BASE}/void-requests/${id}/withdraw`, {});
  },

  /* Giám sát ca. Backend tự chặn theo quyền: không đủ quyền thì 403/404, không trả danh
     sách rỗng. Người chỉ có quyền làm ca thấy ca của chính mình. */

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

  /* Chuyển ca và chốt ngày. */

  /** Chuyển ca: chốt ca đang chạy rồi mở ngay ca kế tiếp CHO NGƯỜI BẤM, trong một giao
      dịch — người nhận ca bấm sau khi cùng người giao đếm két.

      Không có tham số tienDauCa — tiền đầu ca sau là tiền đếm của ca trước, do
      backend gán. */
  chuyenCa(caId: string, input: ChuyenCaInput): Promise<KetQuaChuyenCa> {
    return api.post<KetQuaChuyenCa>(`${BASE}/sessions/${caId}/handover`, input);
  },

  /** Một ngày làm việc của một CLB: mọi ca trong ngày + trạng thái chốt. Thu
      ngân gọi được cho CLB của mình, khác danhSachCa() vốn cần cấp leader. */
  ngayLamViec(ngay: string, locationId: string): Promise<NgayLamViecQuay> {
    return api.get<NgayLamViecQuay>(`${BASE}/workday`, { query: { date: ngay, locationId } });
  },

  /** Chốt ngày (quyền SHIFT_RECONCILE: kế toán / quản lý) — khoá ngày lại. */
  chotNgay(input: ChotNgayInput): Promise<ChotNgay> {
    return api.post<ChotNgay>(`${BASE}/close-day`, input);
  },

  /** V73: confirm a day closing saved by the system (SHIFT_RECONCILE); every session must be reconciled. */
  reviewDayClosing(closingId: string, note?: string): Promise<ChotNgay> {
    return api.post<ChotNgay>(`${BASE}/day-closings/${closingId}/review`, { note: note || null });
  },

  /** V73: monthly summary saved by the system; null until the 1st of the next month. */
  monthSummary(locationId: string, month: string): Promise<MonthSummary | null> {
    return api.get<MonthSummary | null>(`${BASE}/month-summary`, { query: { locationId, month } });
  },
};
