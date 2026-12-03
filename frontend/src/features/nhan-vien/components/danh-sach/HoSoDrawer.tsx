'use client';

import { useState } from 'react';
import { Globe } from 'lucide-react';
import { Drawer, Pill, QueryState, ThanhTab, VungNhap } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { canManageStaff, roleKhoa } from '@/lib/auth/permissions';
import { onlyDirectReports } from '@/lib/auth/capabilities';
import { initials } from '@/lib/format';
import { useNhanVienDetail } from '../../hooks/useNhanVienDetail';
import type { BoPhan, NhanVien } from '../../types';
import { TrangThaiPill } from '../TrangThaiPill';
import { TabCongViec } from './TabCongViec';
import { TabHoSo } from './TabHoSo';
import { TabLuong } from './TabLuong';
import { PositionsPanel } from '@/features/hr-profile';
import { TabNghiPhep } from './TabNghiPhep';
import { ProSkillPanel } from '../pro-skill/ProSkillDrawer';

/* Ngăn hồ sơ một nhân viên (rộng). Đầu ngăn: ảnh chữ cái, tên, biệt danh, mã,
   chức vụ, trạng thái, CLB. Bốn tab gạch chân:
     Hồ sơ · Công việc & quyền · Vị trí & quản lý (S-04) · Hồ sơ HLV (S-26) · Lương & BH (chỉ khi xem được
     bảo mật) · Nghỉ phép
   Tab dựng lại theo id (key) nên mở người khác là về tab đầu, form sửa đóng,
   CCCD đã hiện thì ẩn lại.

   "Được sửa" = cấp cao hơn hẳn và có phạm vi CLB của người đó, không phải
   chính mình — khớp NhanVienService.update. Backend vẫn kiểm tra lại. */

type Tab = 'ho-so' | 'cong-viec' | 'vi-tri' | 'hlv' | 'luong' | 'nghi-phep';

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
      size="xl"
      title={nv ? <DauHoSo nv={nv} /> : t('nhanVien.hoSo')}
      description={nv ? undefined : t('state.dangTai')}
    >
      <VungNhap>
      <QueryState isLoading={!nv && q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {nv ? <NoiDung key={nv.id} nv={nv} locations={locations} boPhan={boPhan} /> : null}
      </QueryState>
      </VungNhap>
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

  /* Direct manager without HR_VIEW: positions, coach profile and pay need HR_VIEW / PAYROLL_VIEW. */
  const tabs: Tab[] = onlyDirectReports(actor)
    ? ['ho-so', 'cong-viec', 'nghi-phep']
    : nv.xemDuocBaoMat
      ? ['ho-so', 'cong-viec', 'vi-tri', 'hlv', 'luong', 'nghi-phep']
      : ['ho-so', 'cong-viec', 'vi-tri', 'hlv', 'nghi-phep'];
  const dang = tabs.includes(tab) ? tab : 'ho-so';

  return (
    <div className="space-y-4">
      <ThanhTab
        aria-label={t('nhanVien.hoSo')}
        value={dang}
        onChange={setTab}
        items={tabs.map((k) => ({ id: k, label: t(`nhanSu.ds.tab.${k}`) }))}
      />

      <div role="tabpanel" aria-label={t(`nhanSu.ds.tab.${dang}`)}>
        {dang === 'ho-so' ? <TabHoSo nv={nv} duocSua={duocSua} locations={locations} boPhan={boPhan} /> : null}
        {dang === 'cong-viec' ? <TabCongViec nv={nv} actor={actor} duocSua={duocSua} locations={locations} /> : null}
        {dang === 'vi-tri' ? <PositionsPanel employeeId={nv.id} locations={locations} /> : null}
        {dang === 'hlv' ? <ProSkillPanel nhanVienId={nv.id} /> : null}
        {dang === 'luong' ? <TabLuong nhanVienId={nv.id} /> : null}
        {dang === 'nghi-phep' ? <TabNghiPhep nhanVienId={nv.id} /> : null}
      </div>
    </div>
  );
}
