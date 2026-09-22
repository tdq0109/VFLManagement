import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  KhuyenMai,
  KhuyenMaiInput,
  NguongGiaInput,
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

   /api/v1/catalog/* (CatalogController) là CRUD sản phẩm/phiên bản tối giản cho
   màn "Gói & sản phẩm", KHÔNG có /tong-quan, /gia-san hay /trang-thai mà màn này
   cần — nên không dùng chung. DOTNET_API_URL trỏ tới gốc /api, vì vậy đường dẫn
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
        canhBao: params.canhBao,
        sort: params.sort,
      },
    });
  },

  /* Tổng quan và thống kê đếm trên TOÀN danh mục, không phải trang đang xem —
     nên phải là endpoint riêng chứ không suy ra từ trang.

     `canhBao` cũng lọc ở máy chủ vì cùng lý do: lọc ở trình duyệt thì số trên
     thẻ và số dòng hiện ra chỉ khớp khi danh mục vừa đúng một trang. */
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

  create(input: SanPhamInput): Promise<SanPham> {
    return api.post<SanPham>(BASE, input);
  },

  update(id: string, input: SanPhamInput): Promise<SanPham> {
    return api.put<SanPham>(`${BASE}/${id}`, input);
  },

  /** Ngưỡng bán thấp nhất. Nhận tiền, phần trăm, hoặc cả hai — backend ghi đồng
      bộ hai đơn vị và kiểm tra lại quyền. Đường dẫn khớp
      SanPhamController#datGiaSan → PATCH /api/v1/san-pham/{id}/gia-san. */
  datGiaSan(id: string, input: NguongGiaInput): Promise<SanPham> {
    return api.patch<SanPham>(`${BASE}/${id}/gia-san`, input);
  },

  doiTrangThai(id: string, trangThai: SanPhamStatus): Promise<SanPham> {
    return api.patch<SanPham>(`${BASE}/${id}/trang-thai`, { trangThai });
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
