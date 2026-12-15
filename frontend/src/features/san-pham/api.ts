import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  ActivationThresholdInput,
  ActivationThresholdResult,
  FreeServiceUsesInput,
  FreeServiceUsesView,
  KhuyenMai,
  KhuyenMaiInput,
  PhienBanGia,
  SanPham,
  SanPhamInput,
  SanPhamListParams,
  SanPhamStatus,
  TongQuanSanPham,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Sản phẩm. */

/* Đường dẫn khớp controller có thật ở backend Spring, không phải tên do tài
   liệu đề xuất:

     SanPhamController    @RequestMapping("/api/v1/san-pham")
     KhuyenMaiController  @RequestMapping("/api/v1/khuyen-mai")

   /api/v1/catalog/* (CatalogController) chỉ còn được màn Hội viên dùng để chọn phiên bản
   khi tái tục; nó KHÔNG có /tong-quan, /gia-san hay /trang-thai mà màn này cần — nên
   không dùng chung. DOTNET_API_URL trỏ tới gốc /api, vì vậy đường dẫn
   ở đây mang sẵn /v1. */
const BASE = '/v1/san-pham';
const KM = '/v1/khuyen-mai';

/* Bộ lọc nhiều giá trị đi lên dưới dạng danh sách ngăn bởi dấu phẩy
   (`?loai=mbs,pt`), chứ không lặp lại tham số. Mảng RỖNG phải thành `undefined`
   — gửi `loai=` rỗng thì backend đọc thành "lọc theo loại tên rỗng" và trả về
   danh sách trống, một lỗi im lặng rất khó thấy trên giao diện. */
function nhieuGiaTri(ds?: readonly string[]): string | undefined {
  return ds && ds.length > 0 ? ds.join(',') : undefined;
}

export const sanPhamApi = {
  /**
   * Gói vướng DURATION_DEFINED: điền hạn dùng (tháng) cho phiên bản giá CHƯA khai thời hạn mà gói đã mua.
   * Sửa tại chỗ phiên bản lỗi đó (không sinh phiên bản mới) để mọi gói đang chờ của nó kích hoạt lại được.
   */
  boSungThoiHan(goiId: string, soThang: number): Promise<{ phienBanId: string; sanPham: string | null; soThang: number; soGoiCho: number }> {
    return api.post(`${BASE}/bo-sung-thoi-han`, { goiId, soThang });
  },

  list(params: SanPhamListParams): Promise<Paged<SanPham>> {
    return api.get<Paged<SanPham>>(BASE, {
      query: {
        page: params.page,
        pageSize: params.pageSize,
        search: params.search,
        loai: nhieuGiaTri(params.loai),
        trangThai: nhieuGiaTri(params.trangThai),
        loaiHinh: nhieuGiaTri(params.loaiHinh),
        nhomPt: nhieuGiaTri(params.nhomPt),
        locationId: params.locationId,
        locationIds: nhieuGiaTri(params.locationIds),
        sort: params.sort,
        chiBanDuoc: params.chiBanDuoc || undefined,
      },
    });
  },

  /* Tổng quan và thống kê đếm trên TOÀN danh mục, không phải trang đang xem —
     nên phải là endpoint riêng chứ không suy ra từ trang. */
  tongQuan(params: { locationId?: string; search?: string; soNgay?: number }): Promise<TongQuanSanPham> {
    return api.get<TongQuanSanPham>(`${BASE}/tong-quan`, {
      query: {
        locationId: params.locationId,
        search: params.search,
        soNgay: params.soNgay,
      },
    });
  },

  detail(id: string): Promise<SanPham> {
    return api.get<SanPham>(`${BASE}/${id}`);
  },

  /** Free transfer / upgrade / freeze uses of a membership or PT product. */
  freeServiceUses(id: string): Promise<FreeServiceUsesView> {
    return api.get<FreeServiceUsesView>(`${BASE}/${id}/free-service-uses`);
  },

  setFreeServiceUses(id: string, input: FreeServiceUsesInput): Promise<FreeServiceUsesView> {
    return api.put<FreeServiceUsesView>(`${BASE}/${id}/free-service-uses`, input);
  },

  create(input: SanPhamInput): Promise<SanPham> {
    return api.post<SanPham>(BASE, input);
  },

  update(id: string, input: SanPhamInput): Promise<SanPham> {
    return api.put<SanPham>(`${BASE}/${id}`, input);
  },

  /** S-15: set the activation threshold of many products at once; products that cannot take it are skipped. */
  setActivationThreshold(input: ActivationThresholdInput): Promise<ActivationThresholdResult> {
    return api.put<ActivationThresholdResult>(`${BASE}/activation-threshold`, input);
  },
  doiTrangThai(id: string, trangThai: SanPhamStatus): Promise<SanPham> {
    return api.patch<SanPham>(`${BASE}/${id}/trang-thai`, { trangThai });
  },

  /** PRD-02: lịch sử phiên bản giá, mới nhất trước. */
  phienBan(id: string): Promise<PhienBanGia[]> {
    return api.get<PhienBanGia[]>(`${BASE}/${id}/phien-ban`);
  },

  /** Bỏ phiên bản Nháp (giá đã lên lịch). 409 nếu không còn là Nháp. */
  xoaPhienBanNhap(id: string, versionId: string): Promise<SanPham> {
    return api.delete<SanPham>(`${BASE}/${id}/phien-ban/${versionId}`);
  },

  // Khuyến mãi

  listKhuyenMai(): Promise<KhuyenMai[]> {
    return api.get<KhuyenMai[]>(KM);
  },

  createKhuyenMai(input: KhuyenMaiInput): Promise<KhuyenMai> {
    return api.post<KhuyenMai>(KM, input);
  },

  updateKhuyenMai(id: string, input: KhuyenMaiInput): Promise<KhuyenMai> {
    return api.put<KhuyenMai>(`${KM}/${id}`, input);
  },

  doiKichHoatKhuyenMai(id: string, kichHoat: boolean): Promise<KhuyenMai> {
    return api.patch<KhuyenMai>(`${KM}/${id}/kich-hoat`, { kichHoat });
  },
};
