import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  GoiCuaKhachHang,
  KhachHang,
  KhachHangInput,
  KhachHangListParams,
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
  notes: string | null;
  sourceName: string | null;
  createdAt: string | null;
  updatedAt: string | null;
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
    ghiChu: w.notes,
    nguon: w.sourceName,
    createdAt: w.createdAt,
    updatedAt: w.updatedAt,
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
      .patch<ApiEnvelope<CustomerWire>>(`${BASE}/${id}`, toWire(input))
      .then(unwrap)
      .then(mapKhachHang);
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
