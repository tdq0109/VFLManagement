'use client';

import { useEffect, useMemo, useState } from 'react';
import { useRouter } from 'next/navigation';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { duocXemMoiLead } from '@/lib/auth/capabilities';
import { hasMinRole } from '@/lib/auth/permissions';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useTrangTheoPhamVi } from '@/lib/hooks/useTrangTheoPhamVi';
import { ChiaBaiModal } from './components/ChiaBaiModal';
import { ChiSoLeadCards } from './components/ChiSoLeadCards';
import { HieuSuatBanHang } from './components/HieuSuatBanHang';
import { HieuSuatTheoNguon } from './components/HieuSuatTheoNguon';
import { LeadDetailDrawer } from './components/LeadDetailDrawer';
import { LeadFilterBar } from './components/LeadFilterBar';
import { LeadMasterTable } from './components/LeadMasterTable';
import { LeadSubNav } from './components/LeadSubNav';
import { useBayGio } from './components/NhanLead';
import { ThemLeadDrawer } from './components/ThemLeadDrawer';
import { kyHienTai } from './hieuSuat';
import { useDanhMucLead, useHieuSuatLead, useLeadList, usePheuLead } from './hooks/useLead';
import type { BoLocLead, CheDoXem, LeadListParams, SapXepLead, VaiTroBan } from './types';

/* Màn Khách tiềm năng, dựng theo Lead Flow:

   ┌ Phễu 7 bước (LeadSubNav) — bấm để lọc theo bước
   │  └ Quản lý trở lên: Hiệu suất bán hàng (HieuSuatBanHang) lồng trong cùng
   │    khung — KPI của đội + bảng từng Sale/PT; bấm một người = lọc theo sale
   ├ Cần xử lý (ChiSoLeadCards) — hẹn hôm nay, quá hạn, chưa giao, chưa có số, lệch
   ├ Công cụ (LeadFilterBar) — tìm, nguồn, sale, sắp xếp, Bảng/Kanban, + Lead
   ├ Danh sách (LeadMasterTable) — Bảng có chọn nhiều để chia bài, hoặc Kanban
   └ Chi tiết (LeadDetailDrawer) — tiến trình, bước tiếp theo, dòng thời gian

   CLB lấy từ thanh trên cùng. Đổi CLB thì về trang 1 (useTrangTheoPhamVi). */

/** Đường dẫn màn làm việc của Sale/PT. */
export const HREF_VIEC_CUA_TOI = '/lead/cua-toi';

const PAGE_SIZE = 20;
const KANBAN_SIZE = 300;

/** Màn Khách tiềm năng dành cho Quản lý trở lên. Vai trò thấp hơn được đưa
    sang màn Việc của tôi — menu đã ẩn mục này, đây là chặn khi gõ thẳng URL.
    Backend vẫn là nơi chặn thật. */
export function LeadScreen() {
  const user = useSession();
  /* V55: ngoài Quản lý, người có LEAD_VIEW_ALL ("xem mọi lead của tất cả sale") cũng vào được. */
  const xemDuoc = duocXemMoiLead(user);
  const router = useRouter();

  useEffect(() => {
    if (!xemDuoc) router.replace(HREF_VIEC_CUA_TOI);
  }, [xemDuoc, router]);

  return xemDuoc ? <LeadQuanLyScreen /> : null;
}

function LeadQuanLyScreen() {
  const now = useBayGio();
  const user = useSession();
  const laQuanLy = hasMinRole(user, 'manager');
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

  const [kyHieuSuat, setKyHieuSuat] = useState(() => kyHienTai());
  const [vaiTroHieuSuat, setVaiTroHieuSuat] = useState<VaiTroBan | undefined>(undefined);

  const search = useDebouncedValue(boLoc.search.trim(), 300);

  const coBan = useMemo(
    () => ({
      search: search || undefined,
      maNguon: boLoc.maNguon,
      saleId: boLoc.saleId,
      locationId,
      tuNgay: boLoc.tuNgay,
      denNgay: boLoc.denNgay,
    }),
    [search, boLoc.maNguon, boLoc.saleId, locationId, boLoc.tuNgay, boLoc.denNgay],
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
  const hieuSuat = useHieuSuatLead({ ky: kyHieuSuat, locationId, vaiTro: vaiTroHieuSuat }, laQuanLy);

  function doiBoLoc(next: BoLocLead) {
    setBoLoc(next);
    setSelectedIds([]);
    veTrangDau();
  }

  const dangLoc = Boolean(
    boLoc.search || boLoc.buoc || boLoc.maNguon || boLoc.saleId || boLoc.locNhanh || boLoc.tuNgay || boLoc.denNgay,
  );

  return (
    <div className="space-y-3">
      <LeadSubNav
        pheu={pheu.data}
        buoc={boLoc.buoc}
        onChonBuoc={(buoc) => doiBoLoc({ ...boLoc, buoc })}
        chuyenDoi={laQuanLy ? hieuSuat.data?.tongDoi : undefined}
      >
        {laQuanLy ? (
          <>
            <HieuSuatBanHang
              data={hieuSuat.data}
              isLoading={hieuSuat.isLoading}
              isError={hieuSuat.isError}
              onRetry={() => void hieuSuat.refetch()}
              ky={kyHieuSuat}
              onKy={setKyHieuSuat}
              vaiTro={vaiTroHieuSuat}
              onVaiTro={setVaiTroHieuSuat}
              nguoiBanDangChon={boLoc.saleId}
              onChonNguoiBan={(saleId) => doiBoLoc({ ...boLoc, saleId })}
              duocDatChiTieu={laQuanLy}
            />
            <HieuSuatTheoNguon ky={kyHieuSuat} locationId={locationId} />
          </>
        ) : null}
      </LeadSubNav>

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
        coKhoangNgay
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
