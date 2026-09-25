'use client';

import { useState } from 'react';
import { Globe } from 'lucide-react';
import { Drawer, Pill, QueryState } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { canManageStaff, roleKhoa } from '@/lib/auth/permissions';
import { initials } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useNhanVienDetail } from '../../hooks/useNhanVienDetail';
import type { BoPhan, NhanVien } from '../../types';
import { TrangThaiPill } from '../TrangThaiPill';
import { TabCongViec } from './TabCongViec';
import { TabHoSo } from './TabHoSo';
import { TabLuong } from './TabLuong';
import { TabNghiPhep } from './TabNghiPhep';

/* Ngăn hồ sơ một nhân viên (rộng). Đầu ngăn: ảnh chữ cái, tên, biệt danh, mã,
   chức vụ, trạng thái, CLB. Bốn tab gạch chân:
     Hồ sơ · Công việc & quyền · Lương & BH (chỉ khi xem được bảo mật) · Nghỉ phép
   Tab dựng lại theo id (key) nên mở người khác là về tab đầu, form sửa đóng,
   CCCD đã hiện thì ẩn lại.

   "Được sửa" = cấp cao hơn hẳn và có phạm vi CLB của người đó, không phải
   chính mình — khớp NhanVienService.update. Backend vẫn kiểm tra lại. */

type Tab = 'ho-so' | 'cong-viec' | 'luong' | 'nghi-phep';

interface Props {
  id: string | null;
  onClose: () => void;
  locations: Location[];
  boPhan: readonly BoPhan[];
}

export function HoSoDrawer({ id, onClose, locations, boPhan }: Props) {
  const t = useT();
  const q = useNhanVienDetail(id);
  const nv = q.data && q.data.id === id ? q.data : undefined;

  return (
    <Drawer
      open={id !== null}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      className="max-w-3xl"
      title={nv ? <DauHoSo nv={nv} /> : t('nhanVien.hoSo')}
      description={nv ? undefined : t('state.dangTai')}
    >
      <QueryState isLoading={!nv && q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {nv ? <NoiDung key={nv.id} nv={nv} locations={locations} boPhan={boPhan} /> : null}
      </QueryState>
    </Drawer>
  );
}

function DauHoSo({ nv }: { nv: NhanVien }) {
  const t = useT();
  return (
    <span className="flex items-center gap-3">
      <span
        aria-hidden
        className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-brand-soft text-sm font-bold text-brand-ink"
      >
        {initials(nv.hoTen)}
      </span>
      <span className="min-w-0">
        <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
          <span className="truncate">{nv.hoTen}</span>
          {nv.bietDanh ? <span className="text-sm font-normal text-muted">“{nv.bietDanh}”</span> : null}
        </span>
        <span className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs font-normal text-muted">
          <span className="tabular-nums">{nv.maNhanVien}</span>
          <Pill>{t(roleKhoa(nv.vaiTro))}</Pill>
          <TrangThaiPill status={nv.trangThai} />
          <span className="inline-flex items-center gap-1">
            {nv.allLocations ? <Globe className="h-3 w-3 text-brand-ink" aria-label={t('chung.toanHeThong')} /> : null}
            {nv.locationName ?? nv.locationId}
          </span>
        </span>
      </span>
    </span>
  );
}

function NoiDung({ nv, locations, boPhan }: { nv: NhanVien; locations: Location[]; boPhan: readonly BoPhan[] }) {
  const t = useT();
  const actor = useSession();
  const [tab, setTab] = useState<Tab>('ho-so');

  /* actor.id là id TÀI KHOẢN; so với taiKhoanId để biết "chính mình". */
  const laChinhMinh = nv.taiKhoanId !== undefined && nv.taiKhoanId === String(actor.id);
  const duocSua = !laChinhMinh && canManageStaff(actor, { role: nv.vaiTro, locationId: nv.locationId });

  const tabs: Tab[] = nv.xemDuocBaoMat ? ['ho-so', 'cong-viec', 'luong', 'nghi-phep'] : ['ho-so', 'cong-viec', 'nghi-phep'];
  const dang = tabs.includes(tab) ? tab : 'ho-so';

  return (
    <div className="space-y-4">
      <div role="tablist" aria-label={t('nhanVien.hoSo')} className="flex gap-1 overflow-x-auto border-b border-line">
        {tabs.map((k) => (
          <button
            key={k}
            id={`hs-tab-${k}`}
            type="button"
            role="tab"
            aria-selected={dang === k}
            aria-controls={`hs-panel-${k}`}
            onClick={() => setTab(k)}
            className={cn(
              '-mb-px shrink-0 border-b-2 px-3 py-2 text-sm font-semibold transition-colors',
              dang === k ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
            )}
          >
            {t(`nhanSu.ds.tab.${k}`)}
          </button>
        ))}
      </div>

      <div role="tabpanel" id={`hs-panel-${dang}`} aria-labelledby={`hs-tab-${dang}`}>
        {dang === 'ho-so' ? <TabHoSo nv={nv} duocSua={duocSua} locations={locations} boPhan={boPhan} /> : null}
        {dang === 'cong-viec' ? <TabCongViec nv={nv} actor={actor} duocSua={duocSua} locations={locations} /> : null}
        {dang === 'luong' ? <TabLuong nhanVienId={nv.id} /> : null}
        {dang === 'nghi-phep' ? <TabNghiPhep nhanVienId={nv.id} /> : null}
      </div>
    </div>
  );
}
