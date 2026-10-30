'use client';

import { useId, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Button } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { sanPhamApi } from '@/features/san-pham/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { keys } from '@/lib/query/keys';

/**
 * Cách sửa ngay tại chỗ cho vướng DURATION_DEFINED (phản hồi 29/10: thẻ báo lỗi mà không có bước sửa):
 * điền hạn dùng (tháng) cho phiên bản giá chưa khai thời hạn mà gói đã mua, rồi thử kích hoạt lại luôn.
 * Áp dụng cho mọi gói đang chờ của cùng phiên bản. Chỉ người sửa được sản phẩm thấy ô nhập (backend kiểm
 * lại: Quản lý trở lên hoặc PRODUCT_MANAGE); người khác thấy lời nhắn nhờ người có quyền.
 *
 * Dùng ở hai chỗ: thẻ "Gói chưa kích hoạt được" của màn Hội viên và khối "Gói đã cấp" của chi tiết hợp
 * đồng (phản hồi 30/10: MEM-000003 vướng ở màn Hợp đồng mà màn đó không nói vì sao).
 */
export function BoSungThoiHan({
  goiId,
  dangThuLai,
  onXong,
}: {
  goiId: string;
  dangThuLai: boolean;
  onXong: () => void;
}) {
  const t = useT();
  const uid = useId();
  const user = useSession();
  const qc = useQueryClient();
  const onError = useBaoLoiGhi();
  const [soThang, setSoThang] = useState('');
  const duocSua =
    hasMinRole(user, 'manager')
    || (user.permissions ?? []).includes('PRODUCT_MANAGE')
    || Object.values(user.branchPermissions ?? {}).some((ds) => ds.includes('PRODUCT_MANAGE'));
  const luu = useMutation({
    mutationFn: (thang: number) => sanPhamApi.boSungThoiHan(goiId, thang),
    onSuccess: async () => {
      await qc.invalidateQueries({ queryKey: keys.sanPham.all });
      onXong();
    },
    onError,
  });
  const so = Number(soThang);
  const hopLe = Number.isInteger(so) && so >= 1 && so <= 120;

  if (!duocSua) {
    return <p className="pt-1 text-xs text-ink">{t('membership.boSungThoiHan.nhoNguoiCoQuyen')}</p>;
  }
  return (
    <div className="mt-2 space-y-1.5 rounded-control border border-line bg-surface p-2">
      <p className="text-xs text-ink">{t('membership.boSungThoiHan.moTa')}</p>
      <div className="flex flex-wrap items-end gap-2">
        <label className="space-y-1 text-xs" htmlFor={`${uid}-thang`}>
          <span className="font-medium text-ink">{t('sanPham.hanDungThang')}</span>
          <input
            id={`${uid}-thang`}
            type="number"
            min={1}
            max={120}
            inputMode="numeric"
            className="field w-28"
            value={soThang}
            onChange={(e) => setSoThang(e.target.value)}
          />
        </label>
        <Button
          size="sm"
          disabled={!hopLe || luu.isPending || dangThuLai}
          onClick={() => luu.mutate(so)}
        >
          {luu.isPending || dangThuLai ? t('state.dangLuu') : t('membership.boSungThoiHan.nut')}
        </Button>
      </div>
    </div>
  );
}
