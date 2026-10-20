'use client';

import { useT } from '@/components/shell/NgonNguProvider';
import { XepCaKhu } from '@/features/nhan-vien';
import { LichPtDau } from './chung';

/* Tab "Lịch làm của tôi" (SRS STF-03, tác nhân PT): nhân viên tự khai ca làm và lịch chặn của
   chính mình — Lịch HLV và việc đặt buổi PT đọc đúng dữ liệu này. Dùng lại lưới Xếp ca ở chế độ
   cá nhân (backend /api/v1/nhan-su/xep-ca/cua-toi chỉ cho thao tác trên chính mình). */
export function LichLamScreen() {
  const t = useT();
  return (
    <div className="space-y-4">
      <LichPtDau tieuDe={t('lichPt.lichLam.tieuDe')} moTa={t('lichPt.lichLam.moTa')} />
      <XepCaKhu cheDo="ca-nhan" />
    </div>
  );
}
