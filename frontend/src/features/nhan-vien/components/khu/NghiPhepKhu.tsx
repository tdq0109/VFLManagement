'use client';

import { useState } from 'react';
import { ClipboardCheck, History, Scale } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { onlyDirectReports } from '@/lib/auth/capabilities';
import { useChoDuyet } from '../../hooks/useNhanSu';
import { ThanhTab, type MucTab } from '@/components/ui';
import { ChoDuyetMuc } from '../nghi-phep/ChoDuyetMuc';
import { CongBuMuc } from '../nghi-phep/CongBuMuc';
import { DonNghiMuc } from '../nghi-phep/DonNghiMuc';

/* Khu Nghỉ & OFF — ba mục con thay cho chồng thẻ dài của bản cũ:

     Chờ duyệt   đơn người xem quyết được (có số đếm đỏ)
     Đơn nghỉ    sổ mọi đơn, lọc + xuất CSV + huỷ
     Công bù     số dư từng người ↔ sổ chi tiết (cần HR_VIEW; quản lý trực tiếp chỉ có HR_TEAM_VIEW thì ẩn)

   Đăng ký OFF / đơn phép của chính mình nằm ở trang "Của tôi" (/me), không lặp lại ở đây.
   Mở khu: có đơn chờ mình duyệt thì vào Chờ duyệt, không thì vào Đơn nghỉ. Mục
   mặc định chốt một lần khi số đơn chờ đã tải xong — duyệt hết đơn không tự
   nhảy sang mục khác. CLB lấy từ ô chọn CLB chung (Tất cả = không lọc). */

type Muc = 'cho-duyet' | 'don-nghi' | 'cong-bu';

export function NghiPhepKhu() {
  const t = useT();
  const actor = useSession();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const choDuyet = useChoDuyet();
  const soCho = (choDuyet.data ?? []).filter((d) => d.duyetDuoc).length;

  const [chon, setChon] = useState<Muc | null>(null);
  if (chon === null && !choDuyet.isLoading) setChon(soCho > 0 ? 'cho-duyet' : 'don-nghi');
  const muc: Muc = chon ?? (soCho > 0 ? 'cho-duyet' : 'don-nghi');

  const ds: readonly MucTab<Muc>[] = [
    { id: 'cho-duyet', label: t('nhanSu.nghi.muc.cho-duyet'), icon: ClipboardCheck, dem: soCho },
    { id: 'don-nghi', label: t('nhanSu.nghi.muc.don-nghi'), icon: History },
    ...(onlyDirectReports(actor) ? [] : [{ id: 'cong-bu' as const, label: t('nhanSu.nghi.muc.cong-bu'), icon: Scale }]),
  ];

  return (
    <div className="space-y-4">
      <ThanhTab kieu="khoi" items={ds} value={muc} onChange={setChon} aria-label={t('nhanSu.nghi.muc.nhan')} />

      <div role="tabpanel" aria-label={t(`nhanSu.nghi.muc.${muc}`)}>
        {muc === 'cho-duyet' ? <ChoDuyetMuc /> : null}
        {muc === 'don-nghi' ? <DonNghiMuc locationId={locationId} /> : null}
        {muc === 'cong-bu' && ds.some((x) => x.id === 'cong-bu') ? <CongBuMuc locationId={locationId} /> : null}
      </div>
    </div>
  );
}
