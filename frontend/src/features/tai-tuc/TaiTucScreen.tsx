'use client';

import { RefreshCw } from 'lucide-react';
import { Button } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { hasMinRole } from '@/lib/auth/permissions';
import { BangGoiSapHetHan } from './BangGoiSapHetHan';
import { useGoiSapHetHan, useQuetTaiTuc } from './hooks';

/* RPT-07 — Gói sắp hết hạn & tái tục (REN-01…03, PTP-12; QĐ11).

   Danh sách gói Đang hiệu lực / Tạm khoá còn ≤ 30 ngày, và gói PT còn ≤ 3 buổi, chưa có gói nối
   tiếp. JOB-04 chạy 07:00 mỗi ngày: mốc 30 ngày tạo Lead loại "tái tục" giao Sale đã bán gói;
   mốc 15 / 7 ngày thêm việc nhắc trên chính Lead đó (AC-068, không tạo Lead mới).

   "Tái tục" là mua gói mới nối tiếp — khác "gia hạn" (kéo dài gói đang dùng, ở màn Hội viên).
   Sale xem gói của khách mình ở tab "Gói sắp hết hạn" trong Màn làm việc (01/11). */

export function TaiTucScreen() {
  const t = useT();
  const actor = useSession();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  const ds = useGoiSapHetHan(locationId);
  const quet = useQuetTaiTuc();

  /* Khớp @PreAuthorize của POST /tai-tuc/quet: Quản lý trở lên hoặc người giao Lead. */
  const duocQuet = hasMinRole(actor, 'manager') || coQuyenTaiClb(actor, 'LEAD_ASSIGN', locationId);

  return (
    <BangGoiSapHetHan
      ds={ds}
      congCu={
        duocQuet ? (
          <Button variant="ghost" disabled={quet.isPending} onClick={() => quet.mutate()}>
            <RefreshCw className="h-4 w-4" aria-hidden />
            {t('taiTuc.quetNgay')}
          </Button>
        ) : null
      }
    />
  );
}
