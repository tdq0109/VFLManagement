'use client';

import { useState } from 'react';
import { CalendarPlus, ClipboardCheck, History, Scale } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { useChoDuyet } from '../../hooks/useNhanSu';
import { ThanhMuc, type MucThanh } from '../nhan-su/ThanhMuc';
import { ChoDuyetMuc } from '../nghi-phep/ChoDuyetMuc';
import { CongBuMuc } from '../nghi-phep/CongBuMuc';
import { DangKyOffThe } from '../nghi-phep/DangKyOffThe';
import { DonNghiMuc } from '../nghi-phep/DonNghiMuc';
import { DonPhepThe } from '../nghi-phep/DonPhepThe';

/* Khu Nghỉ & OFF — bốn mục con thay cho chồng thẻ dài của bản cũ:

     Chờ duyệt   đơn người xem quyết được (có số đếm đỏ)
     Đơn nghỉ    sổ mọi đơn, lọc + xuất CSV + huỷ
     Đăng ký     OFF tuần và đơn phép, hai thẻ cạnh nhau
     Công bù     số dư từng người ↔ sổ chi tiết

   Mở khu: có đơn chờ mình duyệt thì vào Chờ duyệt, không thì vào Đăng ký. Mục
   mặc định chốt một lần khi số đơn chờ đã tải xong — duyệt hết đơn không tự
   nhảy sang mục khác. CLB lấy từ ô chọn CLB chung (Tất cả = không lọc). */

type Muc = 'cho-duyet' | 'don-nghi' | 'dang-ky' | 'cong-bu';

export function NghiPhepKhu() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const choDuyet = useChoDuyet();
  const soCho = (choDuyet.data ?? []).filter((d) => d.duyetDuoc).length;

  const [chon, setChon] = useState<Muc | null>(null);
  if (chon === null && !choDuyet.isLoading) setChon(soCho > 0 ? 'cho-duyet' : 'dang-ky');
  const muc: Muc = chon ?? (soCho > 0 ? 'cho-duyet' : 'dang-ky');

  const ds: readonly MucThanh<Muc>[] = [
    { id: 'cho-duyet', nhan: t('nhanSu.nghi.muc.cho-duyet'), icon: ClipboardCheck, dem: soCho, canChuY: true },
    { id: 'don-nghi', nhan: t('nhanSu.nghi.muc.don-nghi'), icon: History },
    { id: 'dang-ky', nhan: t('nhanSu.nghi.muc.dang-ky'), icon: CalendarPlus },
    { id: 'cong-bu', nhan: t('nhanSu.nghi.muc.cong-bu'), icon: Scale },
  ];

  return (
    <div className="space-y-4">
      <ThanhMuc muc={ds} chon={muc} onChon={setChon} ariaLabel={t('nhanSu.nghi.muc.nhan')} />

      <div role="tabpanel" aria-label={t(`nhanSu.nghi.muc.${muc}`)}>
        {muc === 'cho-duyet' ? <ChoDuyetMuc /> : null}
        {muc === 'don-nghi' ? <DonNghiMuc locationId={locationId} /> : null}
        {muc === 'dang-ky' ? (
          <div className="grid items-stretch gap-3 lg:grid-cols-2">
            <DangKyOffThe locationId={locationId} />
            <DonPhepThe locationId={locationId} />
          </div>
        ) : null}
        {muc === 'cong-bu' ? <CongBuMuc locationId={locationId} /> : null}
      </div>
    </div>
  );
}
