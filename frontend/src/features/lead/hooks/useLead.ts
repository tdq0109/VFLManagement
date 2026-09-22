import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { leadApi } from '../api';
import type { LeadListParams } from '../types';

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
    đủ dữ liệu để khớp (SĐT đủ 10 số hoặc có PSID). */
export function useTimKhach(q: { soDienThoai?: string; facebookPsid?: string }) {
  const enabled = Boolean(
    (q.soDienThoai && /^0\d{9}$/.test(q.soDienThoai)) || (q.facebookPsid && q.facebookPsid.length >= 5),
  );
  return useQuery({
    queryKey: keys.lead.timKhach(q),
    queryFn: () => leadApi.timKhach(q),
    enabled,
    staleTime: 30_000,
  });
}
