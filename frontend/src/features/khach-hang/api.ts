import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  DuyetDoiTenInput,
  GanGiamHoInput,
  GhiDongYInput,
  GoiCuaKhachHang,
  HoSoSrs,
  KhachHang,
  KhachHangInput,
  KhachHangListParams,
  KhachTimThay,
  NgungDungInput,
  YeuCauDoiTen,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Khách hàng.

   Backend bọc mọi phản hồi trong ApiResponse<T> và phân trang theo kiểu Spring
   (content/page/size/totalElements), nên lớp này bóc vỏ và đổi tên trường một
   lần, để phần còn lại của FE chỉ thấy kiểu của mình. */

const BASE = '/v1/customers';

interface ApiEnvelope<T> {
  success: boolean;
  message?: string;
  data: T;
}

interface SpringPageWire<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

interface CustomerWire {
  id: number | string;
  customerCode: string;
  fullName: string;
  phone: string | null;
  email: string | null;
  dateOfBirth: string | null;
  gender: string | null;
  address: string | null;
  emergencyContactName?: string | null;
  emergencyContactPhone?: string | null;
  cccdCuoi4?: string | null;
  ngayCapCccd?: string | null;
  notes: string | null;
  sourceName: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  ngungDung?: boolean | null;
  ketQuaDoiTen?: string | null;
  duplicateWarnings?: {
    customerId: number | string;
    customerCode: string;
    fullName: string;
    phone: string | null;
    matchField: string;
  }[];
}

interface MembershipWire {
  id: number | string;
  membershipNo: string | null;
  productName: string | null;
  status: string | null;
  validFrom: string | null;
  validUntil: string | null;
}

function unwrap<T>(wire: ApiEnvelope<T>): T {
  if (!wire.success) throw new Error(wire.message || 'API response was not successful');
  return wire.data;
}

function mapKhachHang(w: CustomerWire): KhachHang {
  return {
    id: String(w.id),
    maKhachHang: w.customerCode,
    hoTen: w.fullName,
    soDienThoai: w.phone,
    email: w.email,
    gioiTinh: w.gender,
    ngaySinh: w.dateOfBirth,
    diaChi: w.address,
    lienHeKhanCap: w.emergencyContactName ?? null,
    sdtKhanCap: w.emergencyContactPhone ?? null,
    cccdCuoi4: w.cccdCuoi4 ?? null,
    ngayCapCccd: w.ngayCapCccd ?? null,
    ghiChu: w.notes,
    nguon: w.sourceName,
    createdAt: w.createdAt,
    updatedAt: w.updatedAt,
    ngungDung: Boolean(w.ngungDung),
    ketQuaDoiTen: w.ketQuaDoiTen ?? null,
    canhBaoTrung: (w.duplicateWarnings ?? []).map((d) => ({
      customerId: String(d.customerId),
      maKhachHang: d.customerCode,
      hoTen: d.fullName,
      soDienThoai: d.phone,
      truongTrung: d.matchField,
    })),
  };
}

function mapPage<TWire, T>(wire: SpringPageWire<TWire>, map: (x: TWire) => T): Paged<T> {
  return {
    items: wire.content.map(map),
    // Spring đánh số trang từ 0, FE từ 1.
    page: wire.page + 1,
    pageSize: wire.size,
    total: wire.totalElements,
    totalPages: wire.totalPages,
  };
}

export const khachHangApi = {
  list(params: KhachHangListParams): Promise<Paged<KhachHang>> {
    return api
      .get<ApiEnvelope<SpringPageWire<CustomerWire>>>(BASE, {
        query: {
          // Backend nhận `q`; bỏ hẳn khi rỗng để không gửi chuỗi trắng.
          q: params.search?.trim() || undefined,
          clbId: params.clbId,
          hoiVien: params.hoiVien,
          nguonId: params.nguonId,
          sdt: params.sdt,
          taoTu: params.taoTu,
          taoDen: params.taoDen,
          page: params.page - 1,
          size: params.pageSize,
        },
      })
      .then(unwrap)
      .then((page) => mapPage(page, mapKhachHang));
  },

  detail(id: string): Promise<KhachHang> {
    return api.get<ApiEnvelope<CustomerWire>>(`${BASE}/${id}`).then(unwrap).then(mapKhachHang);
  },

  create(input: KhachHangInput): Promise<KhachHang> {
    return api
      .post<ApiEnvelope<CustomerWire>>(BASE, {
        ...toWire(input),
        nguoiKhac: input.nguoiKhac || undefined,
        lyDoNguoiKhac: input.nguoiKhac ? input.lyDoNguoiKhac?.trim() || undefined : undefined,
        /* Backend BẮT BUỘC CLB tiếp nhận: khách không gắn CLB nào nằm ngoài phạm vi của mọi
           người. Bản trước không gửi trường này nên mọi lần tạo đều bị từ chối. */
        branchId: input.locationId ? Number(input.locationId) : undefined,
      })
      .then(unwrap)
      .then(mapKhachHang);
  },

  /** PATCH, không phải PUT: backend nhận cập nhật từng phần. */
  update(id: string, input: KhachHangInput): Promise<KhachHang> {
    return api
      .patch<ApiEnvelope<CustomerWire>>(`${BASE}/${id}`, {
        ...toWire(input),
        emergencyContactName: input.lienHeKhanCap,
        emergencyContactPhone: input.sdtKhanCap,
        cccd: input.cccd || undefined,
        ngayCapCccd: input.ngayCapCccd,
        lyDo: input.lyDo?.trim() || undefined,
      })
      .then(unwrap)
      .then(mapKhachHang);
  },

  /* ---------- SRS v1.0: các endpoint mới trả JSON thẳng, không bọc ApiResponse ---------- */

  /** SYS-01: hồ sơ đang dùng cùng SĐT (khách ngoài phạm vi bị che). */
  trungSdt(sdt: string, boQuaId?: string): Promise<KhachTimThay[]> {
    return api.get(`${BASE}/trung-sdt`, { query: { sdt, boQuaId } });
  },

  /** SYS-10: tra cứu toàn công ty theo tên / SĐT / mã. */
  traCuu(q: string): Promise<KhachTimThay[]> {
    return api.get(`${BASE}/tra-cuu`, { query: { q } });
  },

  hoSoSrs(id: string): Promise<HoSoSrs> {
    return api.get(`${BASE}/${id}/ho-so-srs`);
  },

  ghiDongY(id: string, input: GhiDongYInput): Promise<HoSoSrs> {
    return api.post(`${BASE}/${id}/dong-y`, input);
  },

  ganGiamHo(id: string, input: GanGiamHoInput): Promise<HoSoSrs> {
    return api.put(`${BASE}/${id}/giam-ho`, input);
  },

  ngungDung(id: string, input: NgungDungInput): Promise<HoSoSrs> {
    return api.post(`${BASE}/${id}/ngung-dung`, input);
  },

  yeuCauDoiTen(): Promise<YeuCauDoiTen[]> {
    return api.get(`${BASE}/yeu-cau-doi-ten`);
  },

  duyetDoiTen(yeuCauId: string, input: DuyetDoiTenInput): Promise<YeuCauDoiTen> {
    return api.post(`${BASE}/yeu-cau-doi-ten/${yeuCauId}/duyet`, input);
  },

  /** Gói khách hàng đang giữ: đã mua, hoặc được ghi tên trong gói người khác mua. */
  goi(customerId: string): Promise<GoiCuaKhachHang[]> {
    return api
      .get<ApiEnvelope<SpringPageWire<MembershipWire>>>('/v1/membership-plans', {
        query: { customerId, page: 0, size: 50 },
      })
      .then(unwrap)
      .then((page) =>
        page.content.map((m) => ({
          id: String(m.id),
          maGoi: m.membershipNo,
          tenGoi: m.productName,
          trangThai: m.status,
          hieuLucTu: m.validFrom,
          hieuLucDen: m.validUntil,
        })),
      );
  },
};

function toWire(input: KhachHangInput) {
  return {
    fullName: input.hoTen,
    phone: input.soDienThoai,
    email: input.email || undefined,
    gender: input.gioiTinh || undefined,
    dateOfBirth: input.ngaySinh || undefined,
    address: input.diaChi || undefined,
    notes: input.ghiChu || undefined,
  };
}
