'use client';

import { useState } from 'react';
import { NhomChon } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { AttendanceLog, DeskPunch, ShiftMonitor } from '@/features/attendance';
import { HoSoKhuonMatTab } from '@/features/thiet-bi-khuon-mat';

/* Khu Chấm công của màn Nhân viên (chốt 17/11/2026): máy khuôn mặt phục vụ cả hội viên lẫn nhân viên —
   phần NHÂN VIÊN nằm ở đây: đăng ký khuôn mặt nhân viên (gửi xuống máy chấm công) cần FACE_PERSON_MAP hoặc
   FACE_DEVICE_MANAGE — backend kiểm lại theo CLB. Khai báo máy ở Cài đặt › Máy khuôn mặt (kèm nhật ký thô).
   Attendance log: per person per day only the first scan (in) and the last (out); ATTENDANCE_MANAGE or the
   face permissions.
   Shift monitor (UC-NS-27, S-16): needs ATTENDANCE_MANAGE; shown first when the user has it.
   Desk punch (UC-NS-08): punch an employee in / out by QR card or code; CHECKIN_PERFORM or ATTENDANCE_MANAGE.
   Employees punch themselves on their phone in "Của tôi" › Chấm công. */

type Phan = 'giam-sat' | 'tai-quay' | 'nhat-ky' | 'dang-ky-mat';

export function KhuChamCong() {
  const t = useT();
  const actor = useSession();
  const canMonitor = coQuyenBatKy(actor, 'ATTENDANCE_MANAGE');
  const canFace = ['FACE_PERSON_MAP', 'FACE_DEVICE_MANAGE'].some((q) => coQuyenBatKy(actor, q));
  const canDesk = canMonitor || coQuyenBatKy(actor, 'CHECKIN_PERFORM');
  const canLog = canMonitor || canFace;
  const options = [
    ...(canMonitor ? [{ value: 'giam-sat' as const, label: t('chamCong.tab.giam-sat') }] : []),
    ...(canDesk ? [{ value: 'tai-quay' as const, label: t('chamCong.tab.tai-quay') }] : []),
    ...(canLog ? [{ value: 'nhat-ky' as const, label: t('chamCong.tab.nhat-ky') }] : []),
    ...(canFace ? [{ value: 'dang-ky-mat' as const, label: t('chamCong.tab.dang-ky-mat') }] : []),
  ];
  const [phan, setPhan] = useState<Phan>(options[0]?.value ?? 'giam-sat');
  return (
    <div className="space-y-4">
      {options.length > 1 ? (
        <NhomChon aria-label={t('chamCong.nhan')} value={phan} onChange={setPhan} options={options} />
      ) : null}
      {phan === 'giam-sat' && canMonitor ? <ShiftMonitor /> : null}
      {phan === 'tai-quay' && canDesk ? <DeskPunch /> : null}
      {phan === 'nhat-ky' && canLog ? <AttendanceLog /> : null}
      {phan === 'dang-ky-mat' && canFace ? <HoSoKhuonMatTab doiTuong="nhan-vien" /> : null}
    </div>
  );
}
