import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { hieuSuatApi, hoSoLeadApi, leadApi, nguonApi, parqApi } from '../api';
import type { HieuSuatParams, LeadListParams } from '../types';
import { isValidPhone } from '../flow';

/* Các truy vấn đọc của màn Khách tiềm năng. Component không gọi leadApi trực tiếp.

   Danh sách và phễu tự tải lại mỗi 30 giây khi tab đang mở: khách mới do công cụ
   khác đổ vào customers được DB tự tạo lead, màn cần thấy mà không phải F5. */

const TU_LAM_MOI_MS = 30_000;

export function useLeadList(params: LeadListParams) {
  return useQuery({
    queryKey: keys.lead.list(params),
    queryFn: () => leadApi.list(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Số lượng theo từng bước — cùng bộ lọc với danh sách, trừ bước và lọc nhanh
    (để phễu luôn thấy đủ các bước khi đang đứng ở một bước). */
export function usePheuLead(params: Omit<LeadListParams, 'page' | 'pageSize' | 'buoc' | 'locNhanh'>) {
  return useQuery({
    queryKey: keys.lead.pheu(params),
    queryFn: () => leadApi.pheu(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Hiệu suất bán hàng cho Quản lý trở lên. `enabled = false` với vai trò thấp
    hơn — màn không gọi, backend cũng trả 403. */
export function useHieuSuatLead(params: HieuSuatParams, enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.hieuSuat(params),
    queryFn: () => hieuSuatApi.tongHop(params),
    enabled,
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Hiệu suất của chính người đang đăng nhập (Sale/PT). */
export function useHieuSuatCuaToi(params: Omit<HieuSuatParams, 'vaiTro'>) {
  return useQuery({
    queryKey: keys.lead.hieuSuatCuaToi(params),
    queryFn: () => hieuSuatApi.cuaToi(params),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Lead tạo trong kỳ theo nguồn → nguồn chi tiết (Quản lý trở lên). */
export function useHieuSuatTheoNguon(params: Omit<HieuSuatParams, 'vaiTro'>, enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.hieuSuatTheoNguon(params),
    queryFn: () => hieuSuatApi.theoNguon(params),
    enabled,
    placeholderData: keepPreviousData,
  });
}

/** Danh mục nguồn để quản lý (cả nguồn đang ẩn). Chỉ tải khi ngăn quản lý đang mở. */
export function useDanhMucNguon(enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.nguon,
    queryFn: () => nguonApi.danhSach(),
    enabled,
  });
}

export function useDanhMucLead(locationId?: string) {
  return useQuery({
    queryKey: keys.lead.danhMuc(locationId),
    queryFn: () => leadApi.danhMuc(locationId),
    staleTime: 10 * 60_000,
  });
}

/** Chi tiết một lead. `id = null` thì không gọi. */
export function useLeadDetail(id: string | null) {
  return useQuery({
    queryKey: keys.lead.detail(id ?? ''),
    queryFn: () => leadApi.detail(id as string),
    enabled: id !== null,
  });
}

/** Việc cần làm của một lead. Chỉ tải khi tab Việc đang mở. */
export function useViecLead(id: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.viec(id),
    queryFn: () => hoSoLeadApi.viec(id),
    enabled,
  });
}

/** Việc đang mở giao cho chính người đăng nhập (màn Làm việc của Sale/PT). */
export function useViecCuaToi() {
  return useQuery({
    queryKey: keys.lead.viecCuaToi,
    queryFn: () => hoSoLeadApi.viecCuaToi(),
    placeholderData: keepPreviousData,
    refetchInterval: TU_LAM_MOI_MS,
  });
}

/** Lịch sử thay đổi hồ sơ của lead. Chỉ tải khi tab Lịch sử đang mở. */
export function useLichSuThayDoi(id: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.lichSu(id),
    queryFn: () => hoSoLeadApi.lichSu(id),
    enabled,
  });
}

/** Bảng giá để lập hợp đồng. Chỉ tải khi form soạn hợp đồng đang mở. */
export function useSanPhamBanDuoc(enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.sanPhamBan(),
    queryFn: () => leadApi.sanPhamBanDuoc(),
    enabled,
    staleTime: 10 * 60_000,
  });
}

export function useHopDongChoChot(id: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.lead.hopDongChoChot(id),
    queryFn: () => leadApi.hopDongChoChot(id),
    enabled,
  });
}

/** Dò khách cũ theo SĐT / PSID khi đang nhập form thêm lead. Chỉ gọi khi đã
    đủ dữ liệu để khớp (SĐT hợp lệ hoặc có PSID). */
/** Dò khách cũ. locationId + dichVuQuanTamId: chỉ trả lead mở trùng đúng CLB và loại nhu cầu (SRS 6.4). */
export function useTimKhach(q: {
  soDienThoai?: string;
  facebookPsid?: string;
  locationId?: string;
  dichVuQuanTamId?: string;
}) {
  const enabled = Boolean(
    (q.soDienThoai && isValidPhone(q.soDienThoai)) || (q.facebookPsid && q.facebookPsid.length >= 5),
  );
  return useQuery({
    queryKey: keys.lead.timKhach(q),
    queryFn: () => leadApi.timKhach(q),
    enabled,
    staleTime: 30_000,
  });
}

/** Full PAR-Q form (health answers and signature), loaded only when the dialog is open. */
export function useParq(leadId: string) {
  return useQuery({
    queryKey: keys.lead.parq(leadId),
    queryFn: () => parqApi.get(leadId),
  });
}
