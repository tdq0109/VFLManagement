import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { taiKhoanApi } from '../api';
import type { TaiKhoanListParams } from '../types';

/* Đọc của nhóm Tài khoản.

   Không màn nào gọi `enabled: true` vô điều kiện: nếu người dùng không có
   ACCOUNT_VIEW thì màn còn chẳng vào được, và mọi lượt đọc ở đây sẽ là 403. Hook
   nhận `batBuoc` để bên gọi tắt hẳn thay vì nạp rồi hiện lỗi. */

export function useTaiKhoanList(params: TaiKhoanListParams, batBuoc = true) {
  return useQuery({
    queryKey: keys.taiKhoan.list(params),
    queryFn: () => taiKhoanApi.list(params),
    placeholderData: keepPreviousData,
    enabled: batBuoc,
  });
}

export function useTaiKhoanDetail(id: string | null) {
  return useQuery({
    queryKey: keys.taiKhoan.detail(id ?? ''),
    queryFn: () => taiKhoanApi.detail(id as string),
    enabled: id !== null,
  });
}

/** Vai trò của đơn vị để đổ vào ô chọn. Ít đổi nên giữ lâu trong cache. */
export function useVaiTroKhaDung(batBuoc = true) {
  return useQuery({
    queryKey: keys.taiKhoan.vaiTro,
    queryFn: () => taiKhoanApi.vaiTro(),
    staleTime: 5 * 60 * 1000,
    enabled: batBuoc,
  });
}

/** V55 — quyền riêng của một tài khoản. */
export function useQuyenRiengTaiKhoan(id: string) {
  return useQuery({
    queryKey: keys.taiKhoan.quyenRieng(id),
    queryFn: () => taiKhoanApi.quyenRieng(id),
  });
}
