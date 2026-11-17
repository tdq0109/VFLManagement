'use client';

import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useT } from '@/components/shell/NgonNguProvider';
import { HoSoKhuonMatTab, NhatKyKhuonMat } from '@/features/thiet-bi-khuon-mat';
import { cn } from '@/lib/utils';
import { CheckInScreen } from './CheckInScreen';

/* Màn Check-in của HỘI VIÊN (chốt 17/11/2026): máy khuôn mặt phục vụ cả hội viên lẫn nhân viên, nên phần
   của hội viên nằm ở đây — lễ tân (CHECKIN_PERFORM) dùng được cả ba tab:
     Tại quầy           tìm / quét QR / webcam, ghi lượt vào cửa (màn cũ)
     Đăng ký khuôn mặt  hồ sơ khuôn mặt của hội viên, gửi xuống máy dành cho hội viên
     Nhật ký vào cửa    sự kiện máy của hội viên (vào được, bị từ chối, lỗi)
   Phần nhân viên ở Nhân viên › Chấm công; khai báo máy ở Cài đặt › Máy khuôn mặt.
   Tab đang mở nằm trên URL (?tab=) — gửi đường dẫn / F5 không mất. */

const TABS = ['quay', 'dang-ky-mat', 'nhat-ky'] as const;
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
      <div role="tablist" aria-label={t('checkIn.tab.nhan')} className="flex gap-1 overflow-x-auto border-b border-line">
        {TABS.map((x) => (
          <button
            key={x}
            type="button"
            role="tab"
            aria-selected={tab === x}
            onClick={() => chon(x)}
            className={cn(
              '-mb-px shrink-0 border-b-2 px-3 py-2.5 text-sm font-semibold transition-colors max-xl:min-h-10',
              tab === x ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
            )}
          >
            {t(`checkIn.tab.${x}`)}
          </button>
        ))}
      </div>
      <div role="tabpanel">
        {tab === 'quay' ? <CheckInScreen /> : null}
        {tab === 'dang-ky-mat' ? <HoSoKhuonMatTab doiTuong="hoi-vien" /> : null}
        {tab === 'nhat-ky' ? <NhatKyKhuonMat loai="khach" /> : null}
      </div>
    </div>
  );
}
