'use client';

import { useEffect, useMemo, useState } from 'react';
import { useRouter } from 'next/navigation';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { duocXemMoiLead } from '@/lib/auth/capabilities';
import { hasMinRole } from '@/lib/auth/permissions';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { ChiaBaiModal } from './components/ChiaBaiModal';
import { nguoiPhuTrachCua } from './flow';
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
import type { BoLocLead, BuocPheu, CheDoXem, LeadListParams, LocNhanh, SapXepLead, VaiTroBan } from './types';

/* Màn Khách tiềm năng, dựng theo Lead Flow:

   ┌ Phễu 7 bước (LeadSubNav) — bấm để lọc theo bước
   │  └ Quản lý trở lên: Hiệu suất bán hàng (HieuSuatBanHang) lồng trong cùng
   │    khung — KPI của đội + bảng từng Sale/PT; bấm một người = lọc theo sale
   ├ Cần xử lý (ChiSoLeadCards) — hẹn hôm nay, quá hạn, chưa giao, chưa có số, lệch
   ├ Công cụ (LeadFilterBar) — tìm, nguồn, sale, sắp xếp, Bảng/Kanban, + Lead
   ├ Danh sách (LeadMasterTable) — Bảng có chọn nhiều để chia bài, hoặc Kanban
   └ Chi tiết (LeadDetailDrawer) — tiến trình, bước tiếp theo, dòng thời gian

   CLB lấy từ thanh trên cùng. Bộ lọc, bước, sắp xếp, kiểu xem, trang và số dòng nằm trên
   URL (useTrangThaiUrl): F5, quay lại, gửi đường dẫn đều giữ nguyên; đổi CLB / lọc về
   trang 1 (CHUAN_UI.md §5). */

/** Đường dẫn màn làm việc của Sale/PT. */
export const HREF_VIEC_CUA_TOI = '/lead/cua-toi';

const KANBAN_SIZE = 300;

/** Bộ lọc trên URL và giá trị mặc định (chuỗi rỗng = không lọc). Hằng ngoài component. */
const LOC_LEAD = {
  search: '',
  buoc: '',
  maNguon: '',
  saleId: '',
  locNhanh: '',
  tuNgay: '',
  denNgay: '',
  xem: 'bang',
};
const SAP_XEP_MAC_DINH: SapXepLead = 'henChamSocLuc';

/** Chuỗi rỗng trên URL → undefined, như BoLocLead dùng. */
const coGiaTri = <T extends string>(v: string): T | undefined => (v ? (v as T) : undefined);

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

  const ds = useTrangThaiUrl({ phamVi: scope, loc: LOC_LEAD, sapXep: SAP_XEP_MAC_DINH });
  const [chuTim, setChuTim] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
  const boLoc: BoLocLead = useMemo(
    () => ({
      search: chuTim,
      buoc: coGiaTri<BuocPheu>(ds.loc.buoc),
      maNguon: coGiaTri(ds.loc.maNguon),
      saleId: coGiaTri(ds.loc.saleId),
      locNhanh: coGiaTri<LocNhanh>(ds.loc.locNhanh),
      tuNgay: coGiaTri(ds.loc.tuNgay),
      denNgay: coGiaTri(ds.loc.denNgay),
    }),
    [chuTim, ds.loc],
  );
  const sapXep = ds.sapXep as SapXepLead;
  const cheDoXem: CheDoXem = ds.loc.xem === 'kanban' ? 'kanban' : 'bang';
  const trang = ds.trang;
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [activeId, setActiveId] = useState<string | null>(null);
  const [moThem, setMoThem] = useState(0);
  const [chiaBai, setChiaBai] = useState<{ ids: string[]; saleHienTai?: string; khoa: number } | null>(null);

  const [kyHieuSuat, setKyHieuSuat] = useState(() => kyHienTai());
  const [vaiTroHieuSuat, setVaiTroHieuSuat] = useState<VaiTroBan | undefined>(undefined);

  /* Chữ tìm trên URL đã trễ 300ms và đã cắt khoảng trắng (useOTimUrl). */
  const search = ds.loc.search;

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
      pageSize: cheDoXem === 'kanban' ? KANBAN_SIZE : ds.kichThuoc,
    }),
    [coBan, boLoc.buoc, boLoc.locNhanh, sapXep, cheDoXem, trang, ds.kichThuoc],
  );

  const list = useLeadList(params);
  const pheu = usePheuLead(coBan);
  const danhMuc = useDanhMucLead(locationId);
  const hieuSuat = useHieuSuatLead({ ky: kyHieuSuat, locationId, vaiTro: vaiTroHieuSuat }, laQuanLy);

  /** Gõ tìm: giữ chữ tại chỗ, URL ghi sau 300ms. Đổi lọc khác: ghi URL ngay (về trang 1). */
  function doiBoLoc(next: BoLocLead) {
    setSelectedIds([]);
    if (next.search !== chuTim) setChuTim(next.search);
    const khac = (['buoc', 'maNguon', 'saleId', 'locNhanh', 'tuNgay', 'denNgay'] as const).filter(
      (k) => (next[k] ?? '') !== (boLoc[k] ?? ''),
    );
    if (khac.length > 0) ds.doiLoc(Object.fromEntries(khac.map((k) => [k, next[k] ?? ''])));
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
        onSapXep={(s) => ds.doiSapXep(s)}
        cheDoXem={cheDoXem}
        onCheDoXem={(c) => {
          ds.doiLoc({ xem: c });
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
        onPage={ds.doiTrang}
        kichThuoc={ds.kichThuoc}
        onKichThuoc={ds.doiKichThuoc}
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
          nguoiNhan={nguoiPhuTrachCua(danhMuc.data)}
          onDone={() => setSelectedIds([])}
        />
      ) : null}
    </div>
  );
}
