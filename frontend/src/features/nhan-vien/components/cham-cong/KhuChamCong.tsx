'use client';

import { useState } from 'react';
import { NhomChon } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { ShiftMonitor } from '@/features/attendance';
import { HoSoKhuonMatTab, NhatKyKhuonMat } from '@/features/thiet-bi-khuon-mat';

/* Khu Chấm công của màn Nhân viên (chốt 17/11/2026): máy khuôn mặt phục vụ cả hội viên lẫn nhân viên —
   phần NHÂN VIÊN nằm ở đây: đăng ký khuôn mặt nhân viên (gửi xuống máy chấm công) và nhật ký chấm công
   (lần đầu trong ngày là giờ vào, lần sau là giờ ra). Cần FACE_PERSON_MAP hoặc FACE_DEVICE_MANAGE — backend
   kiểm lại theo CLB. Khai báo máy ở Cài đặt › Máy khuôn mặt.
   Shift monitor (UC-NS-27, S-16): needs ATTENDANCE_MANAGE; shown first when the user has it. */

type Phan = 'giam-sat' | 'nhat-ky' | 'dang-ky-mat';

export function KhuChamCong() {
  const t = useT();
  const actor = useSession();
  const canMonitor = coQuyenBatKy(actor, 'ATTENDANCE_MANAGE');
  const canFace = ['FACE_PERSON_MAP', 'FACE_DEVICE_MANAGE'].some((q) => coQuyenBatKy(actor, q));
  const options = [
    ...(canMonitor ? [{ value: 'giam-sat' as const, label: t('chamCong.tab.giam-sat') }] : []),
    ...(canFace
      ? [
          { value: 'nhat-ky' as const, label: t('chamCong.tab.nhat-ky') },
          { value: 'dang-ky-mat' as const, label: t('chamCong.tab.dang-ky-mat') },
        ]
      : []),
  ];
  const [phan, setPhan] = useState<Phan>(options[0]?.value ?? 'giam-sat');
  return (
    <div className="space-y-4">
      {options.length > 1 ? (
        <NhomChon aria-label={t('chamCong.nhan')} value={phan} onChange={setPhan} options={options} />
      ) : null}
      {phan === 'giam-sat' && canMonitor ? <ShiftMonitor /> : null}
      {phan === 'nhat-ky' && canFace ? <NhatKyKhuonMat loai="nhan-vien" /> : null}
      {phan === 'dang-ky-mat' && canFace ? <HoSoKhuonMatTab doiTuong="nhan-vien" /> : null}
    </div>
  );
}
