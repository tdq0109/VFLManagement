'use client';

import { useState } from 'react';
import { NhomChon } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { HoSoKhuonMatTab, NhatKyKhuonMat } from '@/features/thiet-bi-khuon-mat';

/* Khu Chấm công của màn Nhân viên (chốt 17/11/2026): máy khuôn mặt phục vụ cả hội viên lẫn nhân viên —
   phần NHÂN VIÊN nằm ở đây: đăng ký khuôn mặt nhân viên (gửi xuống máy chấm công) và nhật ký chấm công
   (lần đầu trong ngày là giờ vào, lần sau là giờ ra). Cần FACE_PERSON_MAP hoặc FACE_DEVICE_MANAGE — backend
   kiểm lại theo CLB. Khai báo máy ở Cài đặt › Máy khuôn mặt. */

type Phan = 'nhat-ky' | 'dang-ky-mat';

export function KhuChamCong() {
  const t = useT();
  const [phan, setPhan] = useState<Phan>('nhat-ky');
  return (
    <div className="space-y-4">
      <NhomChon
        aria-label={t('chamCong.nhan')}
        value={phan}
        onChange={setPhan}
        options={[
          { value: 'nhat-ky', label: t('chamCong.tab.nhat-ky') },
          { value: 'dang-ky-mat', label: t('chamCong.tab.dang-ky-mat') },
        ]}
      />
      {phan === 'nhat-ky' ? <NhatKyKhuonMat loai="nhan-vien" /> : <HoSoKhuonMatTab doiTuong="nhan-vien" />}
    </div>
  );
}
