'use client';

import { useMemo, useState } from 'react';
import { useSearchParams } from 'next/navigation';
import Link from 'next/link';
import { ArrowLeft, CalendarClock, Dumbbell, Hourglass, List, PhoneOff, Sparkles, TimerOff, Users } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { BangGoiSapHetHan } from '@/features/tai-tuc';
import { useGoiSapHetHan } from '@/features/tai-tuc/hooks';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { cn } from '@/lib/utils';
import { LeadDetailDrawer } from './components/LeadDetailDrawer';
import { LeadFilterBar } from './components/LeadFilterBar';
import { LeadMasterTable } from './components/LeadMasterTable';
import { useBayGio } from './components/NhanLead';
import { ThemLeadDrawer } from './components/ThemLeadDrawer';
import { useDanhMucLead, useLeadList, usePheuLead } from './hooks/useLead';
import type { BoLocLead, CheDoXem, LeadListParams, SapXepLead } from './types';
import { HREF_HIEU_SUAT_CUA_TOI, KHONG_CO_NHAN_VIEN, TONG_VIEC, VIEC_SALE, boLocCuaViec, soViec, type ViecSale } from './viecSale';

/* Màn làm việc của Sale/PT (/lead/cua-toi/lam-viec) — nơi thao tác lead.

   ┌ Hàng việc: Hẹn hôm nay · Lead mới chưa liên hệ · Quá hạn · Chờ chốt ·
   │  Chưa có số · Tất cả — mỗi tab là một bộ lọc, kèm gợi ý nên làm gì
   ├ Công cụ — tìm, nguồn, sắp xếp, Bảng/Kanban, + Lead (không có ô chọn sale)
   ├ Danh sách lead của tôi — không chọn nhiều, không chia bài
   └ Chi tiết — đủ thao tác chuyển bước, không có nút giao / đổi sale

   Luôn khoá theo chính người đang đăng nhập (saleId = user.id). Thẻ "Việc hôm
   nay" ở màn Hiệu suất của tôi mở thẳng tab tương ứng qua ?viec=…

   GIẢ ĐỊNH: UserProfile.id trùng id sale trong danh mục lead — backend cần
   xác nhận (xem ghi chú trong project). */

/** Trạng thái trên URL (CHUAN_UI §5). Chuỗi rỗng ở viec / phan = theo đường dẫn đang mở. */
const LOC_VIEC = { search: '', maNguon: '', viec: '', phan: '', xem: 'bang' };
const KANBAN_SIZE = 300;

const ICON: Record<ViecSale, LucideIcon> = {
  'hen-hom-nay': CalendarClock,
  'lead-moi': Sparkles,
  'qua-han': TimerOff,
  'cho-chot': Dumbbell,
  'chua-co-so': PhoneOff,
  'tat-ca': List,
};

/** Thứ tự xử lý hợp lý nhất cho từng hàng việc. */
const SAP_XEP_THEO_VIEC: Record<ViecSale, SapXepLead> = {
  'hen-hom-nay': 'henChamSocLuc',
  'lead-moi': '-taoLuc',
  'qua-han': 'henChamSocLuc',
  'cho-chot': '-capNhatLuc',
  'chua-co-so': '-taoLuc',
  'tat-ca': 'henChamSocLuc',
};

/** Hai phần của Màn làm việc (01/11): lead của tôi, và gói sắp hết hạn của khách tôi phụ trách. */
type PhanLamViec = 'lead' | 'sap-het-han';

export function ViecCuaToiScreen({
  viecBanDau = 'tat-ca',
  phanBanDau = 'lead',
}: {
  viecBanDau?: ViecSale;
  phanBanDau?: PhanLamViec;
}) {
  const t = useT();
  const now = useBayGio();
  const user = useSession();
  /* Lead gắn theo id NHÂN VIÊN (leads.assigned_sale_id), không phải id tài khoản. */
  const toi = user.employeeId ?? KHONG_CO_NHAN_VIEN;
  const { current: scope, options: locations } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;

  /* Lễ tân không làm tái tục (31/10) — không có phần Gói sắp hết hạn. */
  const coSapHetHan = user.role !== 'reception';
  /* Tab việc quyết định sắp xếp mặc định → đọc nó trước khi gọi useTrangThaiUrl. */
  const viec = (useSearchParams().get('viec') || viecBanDau) as ViecSale;
  const ds = useTrangThaiUrl({ phamVi: scope, loc: LOC_VIEC, sapXep: SAP_XEP_THEO_VIEC[viec] });
  const phanChon = (ds.loc.phan || phanBanDau) as PhanLamViec;
  const phan: PhanLamViec = coSapHetHan ? phanChon : 'lead';
  /* Gói sắp hết hạn theo đúng CLB đang chọn trên thanh trên cùng — "Tất cả CLB" là xem gộp mọi CLB
     (Sale bán ở mọi CLB, 01/11). */
  const goiSapHet = useGoiSapHetHan(locationId, true, coSapHetHan);
  const [chuTim, setChuTim] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
  const boLoc: BoLocLead = { search: chuTim, maNguon: ds.loc.maNguon || undefined };
  const sapXep = ds.sapXep as SapXepLead;
  const cheDoXem: CheDoXem = ds.loc.xem === 'kanban' ? 'kanban' : 'bang';
  const trang = ds.trang;
  const setPhan = (p: PhanLamViec) => ds.doiLoc({ phan: p === phanBanDau ? '' : p });
  const [activeId, setActiveId] = useState<string | null>(null);
  const [moThem, setMoThem] = useState(0);

  /* Chữ tìm trên URL đã trễ 300ms và đã cắt khoảng trắng (useOTimUrl). */
  const search = ds.loc.search;

  const coBan = useMemo(
    () => ({ search: search || undefined, maNguon: boLoc.maNguon, saleId: toi, locationId }),
    [search, boLoc.maNguon, toi, locationId],
  );

  const params: LeadListParams = useMemo(
    () => ({
      ...coBan,
      ...boLocCuaViec(viec),
      sort: sapXep,
      page: cheDoXem === 'kanban' ? 1 : trang,
      pageSize: cheDoXem === 'kanban' ? KANBAN_SIZE : ds.kichThuoc,
    }),
    [coBan, viec, sapXep, cheDoXem, trang, ds.kichThuoc],
  );

  const list = useLeadList(params);
  // Đếm tab không phụ thuộc ô tìm kiếm — số trên tab là việc thật của ngày.
  const pheu = usePheuLead({ saleId: toi, locationId });
  const danhMuc = useDanhMucLead(locationId);

  /** Đổi tab việc: về sắp xếp mặc định của tab đó, cùng một lần ghi URL. */
  function chonViec(v: ViecSale) {
    ds.doiLoc({ viec: v === viecBanDau ? '' : v }, { sapXep: null });
  }

  function doiBoLoc(next: BoLocLead) {
    // Bước và lọc nhanh do tab quyết định; saleId luôn là chính mình.
    if (next.search !== chuTim) setChuTim(next.search);
    if ((next.maNguon ?? '') !== ds.loc.maNguon) ds.doiLoc({ maNguon: next.maNguon ?? '' });
  }

  const dangLoc = Boolean(boLoc.search || boLoc.maNguon || viec !== 'tat-ca');

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <div>
          {/* 31/10: Lễ tân không có màn Hiệu suất của tôi — không hiện lối quay về đó. */}
          {/* Màn Hiệu suất của tôi bị tắt cho vai trò này (V54) thì không hiện lối quay về đó. */}
          {!(user.anManHinh ?? []).includes(HREF_HIEU_SUAT_CUA_TOI) ? (
            <Link href={HREF_HIEU_SUAT_CUA_TOI} className="inline-flex items-center gap-1 text-sm text-muted hover:text-brand">
              <ArrowLeft className="h-3.5 w-3.5" aria-hidden />
              {t('lead.cuaToi.tieuDe')}
            </Link>
          ) : null}
          <h1 className="text-2xl font-bold text-ink">{t('lead.lamViec.tieuDe')}</h1>
        </div>
      </div>

      {coSapHetHan ? (
      <div role="tablist" aria-label={t('lead.lamViec.phan')} className="flex flex-wrap gap-1 border-b border-line">
        {(
          [
            { k: 'lead', icon: Users, nhan: t('lead.lamViec.phan.lead'), so: undefined },
            { k: 'sap-het-han', icon: Hourglass, nhan: t('lead.lamViec.phan.sapHetHan'), so: goiSapHet.data?.length },
          ] as const
        ).map(({ k, icon: Icon, nhan, so }) => (
          <button
            key={k}
            type="button"
            role="tab"
            aria-selected={phan === k}
            onClick={() => setPhan(k)}
            className={cn(
              '-mb-px inline-flex items-center gap-2 border-b-2 px-3 py-2 text-sm font-medium',
              phan === k ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
            )}
          >
            <Icon className="h-4 w-4" aria-hidden />
            {nhan}
            {so ? (
              <span className="rounded-full bg-pill-warn-bg px-1.5 text-xs font-semibold tabular-nums text-warn">{so}</span>
            ) : null}
          </button>
        ))}
      </div>
      ) : null}

      {phan === 'sap-het-han' ? (
        <BangGoiSapHetHan
          ds={goiSapHet}
          hienSale={false}
        />
      ) : (
      <>
      <div role="tablist" aria-label={t('lead.lamViec.hangViec')} className="grid grid-cols-2 gap-2 sm:grid-cols-3 xl:grid-cols-6">
        {VIEC_SALE.map((v) => {
          const Icon = ICON[v];
          const so = soViec(pheu.data, v);
          const chon = viec === v;
          const tong = TONG_VIEC[v];
          return (
            <button
              key={v}
              type="button"
              role="tab"
              aria-selected={chon}
              onClick={() => chonViec(v)}
              className={cn(
                'flex flex-col gap-1 rounded-card border bg-surface px-3 py-2.5 text-left transition-colors',
                chon ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/40',
              )}
            >
              <span className="flex items-center justify-between gap-2">
                <span
                  className={cn(
                    'inline-flex h-7 w-7 items-center justify-center rounded-control',
                    tong === 'bad' ? 'bg-pill-bad-bg text-bad' : tong === 'warn' ? 'bg-pill-warn-bg text-warn' : 'bg-brand-soft text-brand',
                  )}
                >
                  <Icon className="h-4 w-4" aria-hidden />
                </span>
                <span
                  className={cn(
                    'text-xl font-bold tabular-nums',
                    !so ? 'text-muted' : tong === 'bad' ? 'text-bad' : tong === 'warn' ? 'text-warn' : 'text-ink',
                  )}
                >
                  {so ?? '…'}
                </span>
              </span>
              <span className={cn('truncate text-sm font-semibold', chon ? 'text-brand-ink' : 'text-ink')}>{t(`lead.viec.${v}`)}</span>
              <span className="line-clamp-2 text-xs text-muted">{t(`lead.viec.${v}.goiY`)}</span>
            </button>
          );
        })}
      </div>

      <LeadFilterBar
        value={boLoc}
        onChange={doiBoLoc}
        danhMuc={danhMuc.data}
        sapXep={sapXep}
        onSapXep={(s) => ds.doiSapXep(s)}
        cheDoXem={cheDoXem}
        onCheDoXem={(c) => ds.doiLoc({ xem: c })}
        onThemLead={() => setMoThem((k) => k + 1)}
        anSale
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
        selectedIds={[]}
        onSelectedIds={() => undefined}
        onOpen={setActiveId}
      />
      </>
      )}

      <LeadDetailDrawer leadId={activeId} onClose={() => setActiveId(null)} danhMuc={danhMuc.data} onMoLead={setActiveId} />

      {moThem > 0 ? (
        <ThemLeadDrawer
          key={moThem}
          open
          onClose={() => setMoThem(0)}
          danhMuc={danhMuc.data}
          locations={locations}
          locationMacDinh={locationId}
          saleMacDinh={user.employeeId}
          onDaTao={setActiveId}
          onMoLead={(id) => {
            setMoThem(0);
            setActiveId(id);
          }}
        />
      ) : null}
    </div>
  );
}
