import { useMutation } from '@tanstack/react-query';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { nhanVienApi } from '../api';

/* Hook riêng của khu Danh sách.

   Xem CCCD đầy đủ là một lệnh chứ không phải truy vấn: chỉ gọi khi người xem
   bấm "Xem" (backend ghi nhật ký mỗi lần), và số không nằm trong cache của
   TanStack Query — đóng hồ sơ là mất, mở lại phải bấm lại. */

export function useXemCccd() {
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (id: string) => nhanVienApi.cccd(id),
    onError: baoLoi,
  });
}
