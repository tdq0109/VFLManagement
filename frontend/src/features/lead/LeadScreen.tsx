'use client';

import { useEffect, useMemo, useState } from 'react';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useTrangTheoPhamVi } from '@/lib/hooks/useTrangTheoPhamVi';
import { ChiaBaiModal } from './components/ChiaBaiModal';
import { ChiSoLeadCards } from './components/ChiSoLeadCards';
import { LeadDetailDrawer } from './components/LeadDetailDrawer';
import { LeadFilterBar } from './components/LeadFilterBar';
import { LeadMasterTable } from './components/LeadMasterTable';
import { LeadSubNav } from './components/LeadSubNav';
import { useBayGio } from './components/NhanLead';
import { ThemLeadDrawer } from './components/ThemLeadDrawer';
import { useDanhMucLead, useLeadList, usePheuLead } from './hooks/useLead';
import { ganNguoiDungMock } from './mockApi';
import type { BoLocLead, CheDoXem, LeadListParams, SapXepLead } from './types';

/* Màn Khách tiềm năng, dựng theo Lead Flow:

   ┌ Phễu 7 bước (LeadSubNav) — bấm để lọc theo bước
   ├ Cần xử lý (ChiSoLeadCards) — hẹn hôm nay, quá hạn, chưa giao, chưa có số, lệch
   ├ Công cụ (LeadFilterBar) — tìm, nguồn, sale, sắp xếp, Bảng/Kanban, + Lead
   ├ Danh sách (LeadMasterTable) — Bảng có chọn nhiều để chia bài, hoặc Kanban
   └ Chi tiết (LeadDetailDrawer) — tiến trình, bước tiếp theo, dòng thời gian

   CLB lấy từ thanh trên cùng. Đổi CLB thì về trang 1 (useTrangTheoPhamVi). */

const PAGE_SIZE = 20;
const KANBAN_SIZE = 300;

export function LeadScreen() {
  const user = useSession();
  const now = useBayGio();
  const { current: scope, options: locations } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;

  const [boLoc, setBoLoc] = useState<BoLocLead>({ search: '' });
  const [sapXep, setSapXep] = useState<SapXepLead>('henChamSocLuc');
  const [cheDoXem, setCheDoXem] = useState<CheDoXem>('bang');
  const { trang, doiTrang, veTrangDau } = useTrangTheoPhamVi(scope);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [activeId, setActiveId] = useState<string | null>(null);
  const [moThem, setMoThem] = useState(0);
  const [chiaBai, setChiaBai] = useState<{ ids: string[]; saleHienTai?: string; khoa: number } | null>(null);

  useEffect(() => {
    ganNguoiDungMock(user.fullName);
  }, [user.fullName]);

  const search = useDebouncedValue(boLoc.search.trim(), 300);

  const coBan = useMemo(
    () => ({
      search: search || undefined,
      maNguon: boLoc.maNguon,
      saleId: boLoc.saleId,
      locationId,
    }),
    [search, boLoc.maNguon, boLoc.saleId, locationId],
  );

  const params: LeadListParams = useMemo(
    () => ({
      ...coBan,
      buoc: boLoc.buoc,
      locNhanh: boLoc.locNhanh,
      sort: sapXep,
      page: cheDoXem === 'kanban' ? 1 : trang,
      pageSize: cheDoXem === 'kanban' ? KANBAN_SIZE : PAGE_SIZE,
    }),
    [coBan, boLoc.buoc, boLoc.locNhanh, sapXep, cheDoXem, trang],
  );

  const list = useLeadList(params);
  const pheu = usePheuLead(coBan);
  const danhMuc = useDanhMucLead(locationId);

  function doiBoLoc(next: BoLocLead) {
    setBoLoc(next);
    setSelectedIds([]);
    veTrangDau();
  }

  const dangLoc = Boolean(boLoc.search || boLoc.buoc || boLoc.maNguon || boLoc.saleId || boLoc.locNhanh);

  return (
    <div className="space-y-3">
      <LeadSubNav pheu={pheu.data} buoc={boLoc.buoc} onChonBuoc={(buoc) => doiBoLoc({ ...boLoc, buoc })} />

      <ChiSoLeadCards
        soLieu={pheu.data?.locNhanh}
        active={boLoc.locNhanh}
        onChon={(locNhanh) => doiBoLoc({ ...boLoc, locNhanh })}
      />

      <LeadFilterBar
        value={boLoc}
        onChange={doiBoLoc}
        danhMuc={danhMuc.data}
        sapXep={sapXep}
        onSapXep={(s) => {
          setSapXep(s);
          veTrangDau();
        }}
        cheDoXem={cheDoXem}
        onCheDoXem={(c) => {
          setCheDoXem(c);
          setSelectedIds([]);
        }}
        onThemLead={() => setMoThem((k) => k + 1)}
      />

      <LeadMasterTable
        cheDoXem={cheDoXem}
        leads={list.data?.items ?? []}
        total={list.data?.total ?? 0}
        page={trang}
        pageCount={list.data?.totalPages ?? 1}
        onPage={doiTrang}
        isLoading={list.isLoading}
        isError={list.isError}
        error={list.error}
        onRetry={() => void list.refetch()}
        dangLoc={dangLoc}
        now={now}
        hienClb={!locationId}
        activeId={activeId}
        selectedIds={selectedIds}
        onSelectedIds={setSelectedIds}
        onOpen={setActiveId}
        onGiaoSale={() => setChiaBai({ ids: selectedIds, khoa: Date.now() })}
      />

      <LeadDetailDrawer
        leadId={activeId}
        onClose={() => setActiveId(null)}
        danhMuc={danhMuc.data}
        onGiaoSale={(id, saleHienTai) => setChiaBai({ ids: [id], saleHienTai, khoa: Date.now() })}
        onMoLead={setActiveId}
      />

      {moThem > 0 ? (
        <ThemLeadDrawer
          key={moThem}
          open
          onClose={() => setMoThem(0)}
          danhMuc={danhMuc.data}
          locations={locations}
          locationMacDinh={locationId}
          onDaTao={setActiveId}
          onMoLead={(id) => {
            setMoThem(0);
            setActiveId(id);
          }}
        />
      ) : null}

      {chiaBai ? (
        <ChiaBaiModal
          key={chiaBai.khoa}
          open
          onOpenChange={(o) => {
            if (!o) setChiaBai(null);
          }}
          leadIds={chiaBai.ids}
          saleHienTai={chiaBai.saleHienTai}
          sale={danhMuc.data?.sale ?? []}
          onDone={() => setSelectedIds([])}
        />
      ) : null}
    </div>
  );
}
