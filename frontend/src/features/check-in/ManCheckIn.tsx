'use client';

import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { ThanhTab } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { DeskPunch } from '@/features/attendance';
import { HoSoKhuonMatTab, NhatKyKhuonMat } from '@/features/thiet-bi-khuon-mat';
import { CheckInScreen } from './CheckInScreen';

/* Màn Check-in của HỘI VIÊN (chốt 17/11/2026): máy khuôn mặt phục vụ cả hội viên lẫn nhân viên, nên phần
   của hội viên nằm ở đây — lễ tân (CHECKIN_PERFORM) dùng được cả ba tab:
     Tại quầy           tìm / quét QR / webcam, ghi lượt vào cửa (màn cũ)
     Đăng ký khuôn mặt  hồ sơ khuôn mặt của hội viên, gửi xuống máy dành cho hội viên
     Nhật ký vào cửa    sự kiện máy của hội viên (vào được, bị từ chối, lỗi)
     Staff attendance   the receptionist punches staff in / out by QR card or employee code (S-16, UC-NS-08)
   Phần nhân viên ở Nhân viên › Chấm công; khai báo máy ở Cài đặt › Máy khuôn mặt.
   Tab đang mở nằm trên URL (?tab=) — gửi đường dẫn / F5 không mất. */

const TABS = ['quay', 'dang-ky-mat', 'nhat-ky', 'cham-cong-nv'] as const;
type Tab = (typeof TABS)[number];

export function ManCheckIn() {
  const t = useT();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const tabUrl = params.get('tab');
  const tab: Tab = TABS.includes(tabUrl as Tab) ? (tabUrl as Tab) : 'quay';

  function chon(x: Tab) {
    const moi = new URLSearchParams(params.toString());
    if (x === 'quay') moi.delete('tab');
    else moi.set('tab', x);
    const qs = moi.toString();
    router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false });
  }

  return (
    <div className="space-y-4">
      <ThanhTab
        aria-label={t('checkIn.tab.nhan')}
        value={tab}
        onChange={chon}
        items={TABS.map((x) => ({ id: x, label: t(`checkIn.tab.${x}`) }))}
      />
      <div role="tabpanel">
        {tab === 'quay' ? <CheckInScreen /> : null}
        {tab === 'dang-ky-mat' ? <HoSoKhuonMatTab doiTuong="hoi-vien" /> : null}
        {tab === 'nhat-ky' ? <NhatKyKhuonMat loai="khach" /> : null}
        {tab === 'cham-cong-nv' ? <DeskPunch /> : null}
      </div>
    </div>
  );
}
