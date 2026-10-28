import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { doiSoatApi } from '../api';
import type { MaTinHieu } from '../types';

/* Đọc và ghi của nhóm Đối soát.

   `batBuoc` để màn tắt hẳn lượt đọc khi thiếu quyền, thay vì nạp rồi hiện 403. */

/**
 * Sáu con số.
 *
 * `staleTime` ngắn và `refetchOnWindowFocus`: đây là màn người vận hành mở ra để xem tình
 * trạng HIỆN TẠI, thường là ngay sau khi vừa sửa một thứ gì đó. Một con số cache mười phút ở
 * đây sẽ khiến họ tưởng việc sửa không có tác dụng.
 */
export function useBangDoiSoat(batBuoc = true) {
  return useQuery({
    queryKey: keys.doiSoat.bang,
    queryFn: () => doiSoatApi.bang(),
    staleTime: 30 * 1000,
    refetchOnWindowFocus: true,
    enabled: batBuoc,
  });
}

/** Danh sách bản ghi lệch. Chỉ nạp khi người dùng mở đúng tín hiệu đó ra. */
export function useChiTietDoiSoat(ma: MaTinHieu | null) {
  return useQuery({
    queryKey: keys.doiSoat.chiTiet(ma ?? ''),
    queryFn: () => doiSoatApi.chiTiet(ma as MaTinHieu),
    enabled: ma !== null,
  });
}

/**
 * Chạy tay lượt kích hoạt gói đã hẹn.
 *
 * Thông báo nêu CẢ số hỏng, không chỉ số thành công: một lượt chạy có gói hỏng mà báo "đã kích
 * hoạt 3 gói" sẽ khiến người vận hành đóng màn và tưởng đã xong.
 */
export function useKichHoatDenHan() {
  const qc = useQueryClient();
  const t = useT();
  const onError = useBaoLoiGhi();

  return useMotLuot(
    useMutation({
      mutationFn: () => doiSoatApi.kichHoatDenHan(),
      onSuccess: async (ra) => {
        await Promise.all([
          qc.invalidateQueries({ queryKey: keys.doiSoat.all }),
          qc.invalidateQueries({ queryKey: keys.hoiVien.all }),
        ]);
        if (ra.hong > 0) {
          toast(
            t('doiSoat.kichHoat.coHong', { xong: ra.daKichHoat, hong: ra.hong }),
            'bad',
            10000,
          );
        } else if (ra.daKichHoat > 0) {
          toast.ok(t('doiSoat.kichHoat.xong', { xong: ra.daKichHoat }));
        } else {
          toast.info(t('doiSoat.kichHoat.khongCoGi'));
        }
      },
      onError,
    }),
  );
}
