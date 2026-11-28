'use client';

import { useState } from 'react';
import { BookOpenCheck, FileText, HandCoins, ShieldPlus, Wallet } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { thangNay } from '../../nhanSu';
import { BhxhTab } from '../bang-luong/BhxhTab';
import { HoaHongTab } from '../bang-luong/HoaHongTab';
import { LuongCoBanTab } from '../bang-luong/LuongCoBanTab';
import { LuongLopTab } from '../bang-luong/LuongLopTab';
import { PhieuLuongTab } from '../bang-luong/PhieuLuongTab';
import { ThanhCongCu, type DungCongCu } from '../bang-luong/chung';
import { Pill, ThanhTab, type MucTab } from '@/components/ui';

/* Khu Bảng lương (Quản lý CLB trở lên — khung màn đã chặn).

   Bản cũ xếp năm bảng lương dài nối nhau kèm đoạn giải thích dài. Ở đây mỗi
   bảng là một mục con; mọi mục dùng chung một thanh công cụ (Tháng · Tìm ·
   Xuất CSV) mà trạng thái nằm ở khu này, nên đổi mục vẫn giữ tháng và chuỗi
   tìm. Mỗi mục: dải số tổng → bảng → một dòng ghi chú cách tính.

   Phiếu lương chỉ hiện với người có PAYROLL_APPROVE (backend cũng chặn 403 và mục tự
   hiện câu báo khi bị từ chối). CLB lấy từ ô chọn CLB chung của khung ứng
   dụng; "Tất cả CLB" → không gửi locationId. */

type Muc = 'bhxh' | 'co-ban' | 'hoa-hong' | 'lop' | 'phieu';

export function BangLuongKhu() {
  const t = useT();
  const actor = useSession();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;

  const [muc, setMuc] = useState<Muc>('bhxh');
  const [thang, setThang] = useState(() => thangNay());
  const [tim, setTim] = useState('');

  const coPhieu = coQuyenBatKy(actor, 'PAYROLL_APPROVE');
  const ds: MucTab<Muc>[] = [
    { id: 'bhxh', label: t('nhanSu.luong.muc.bhxh'), icon: ShieldPlus },
    { id: 'co-ban', label: t('nhanSu.luong.muc.coBan'), icon: Wallet },
    { id: 'hoa-hong', label: t('nhanSu.luong.muc.hoaHong'), icon: HandCoins },
    { id: 'lop', label: t('nhanSu.luong.muc.lop'), icon: BookOpenCheck },
    ...(coPhieu ? [{ id: 'phieu' as const, label: t('nhanSu.luong.muc.phieu'), icon: FileText }] : []),
  ];
  const dang: Muc = muc === 'phieu' && !coPhieu ? 'bhxh' : muc;

  const congCu: DungCongCu = (p) => <ThanhCongCu thang={thang} onThang={setThang} tim={tim} onTim={setTim} {...p} />;

  return (
    <div className="space-y-4">
      {/* Số gợi ý, chưa theo luật lương mới (SRS Nhân sự, Đợt 2–3): ghi rõ để không ai trả lương theo nó. */}
      <p className="flex flex-wrap items-center gap-2 text-sm text-muted" role="note">
        <Pill tone="warn">{t('nhanSu.luong.soThamKhao')}</Pill>
        {t('nhanSu.luong.soThamKhaoGhiChu')}
      </p>
      <ThanhTab kieu="khoi" items={ds} value={dang} onChange={setMuc} aria-label={t('nhanSu.luong.mucNhan')} />
      <div role="tabpanel" aria-label={String(ds.find((m) => m.id === dang)?.label ?? '')}>
        {dang === 'bhxh' ? <BhxhTab locationId={locationId} tim={tim} congCu={congCu} /> : null}
        {dang === 'co-ban' ? <LuongCoBanTab thang={thang} locationId={locationId} tim={tim} congCu={congCu} /> : null}
        {dang === 'hoa-hong' ? <HoaHongTab thang={thang} locationId={locationId} tim={tim} congCu={congCu} /> : null}
        {dang === 'lop' ? <LuongLopTab thang={thang} locationId={locationId} tim={tim} congCu={congCu} /> : null}
        {dang === 'phieu' ? <PhieuLuongTab ky={thang} tim={tim} congCu={congCu} /> : null}
      </div>
    </div>
  );
}
