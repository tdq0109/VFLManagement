'use client';

import { useMemo, useState } from 'react';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { Card, QueryState, ThanhTab } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { HREF_SAP_HET_HAN_CUA_TOI } from '@/features/tai-tuc/duongDan';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { BangSapHetHan } from './components/BangSapHetHan';
import { BieuDoCot } from './components/BieuDoCot';
import { ChiSoCard } from './components/ChiSoCard';
import { ChonKy } from './components/ChonKy';
import { OperationsTab } from './components/OperationsTab';
import { PheuLeadBieuDo } from './components/PheuLeadBieuDo';
import { SalesTab } from './components/SalesTab';
import { useRoleReportAccess } from './roleReport';
import { useTongQuan } from './hooks/useTongQuan';
import { diemTuTien, dienDayChuoiNgay, khoangKy, soNgay } from './tong-quan';
import type { Ky, MaKy, TongQuan } from './types';

/* Container của Tổng quan. Một lần gọi /v1/tong-quan trả mọi khối; khối nào
   null là người xem không có quyền báo cáo tương ứng (REPORT_FINANCE /
   REPORT_OPERATION / REPORT_SALES) ở CLB đang xem — ẩn hẳn, không vẽ số 0.
   Quyền do backend quyết theo từng CLB; màn không tự đoán theo vai trò.

   Tab Vận hành / Doanh số (sổ lỗi dòng 42/43) dùng chung kỳ và CLB đang chọn; tab nằm trên URL
   (?tab=operations | sales). Tab nào hiện do backend trả (/v1/role-reports/access): Sale chỉ có
   Doanh số, PT có Vận hành và Doanh số, quản lý / giám đốc có cả hai. */

type Tab = 'overview' | 'operations' | 'sales';

export function TongQuanScreen() {
  const t = useT();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const { current: locationScope, options: locationOptions } = useLocationScope();
  const locationId = locationScope === ALL_LOCATIONS ? undefined : locationScope;

  const [maKy, setMaKy] = useState<MaKy>('hom-nay');
  const [ky, setKy] = useState<Ky>(() => khoangKy('hom-nay'));
  const q = useTongQuan(ky, locationId);

  const access = useRoleReportAccess(locationId).data;
  const salesAllowed = access?.sales ?? false;
  const operationsAllowed = access?.operations ?? false;
  const tabs: Tab[] = [
    'overview',
    ...(operationsAllowed ? (['operations'] as const) : []),
    ...(salesAllowed ? (['sales'] as const) : []),
  ];
  const tabUrl = params.get('tab') as Tab | null;
  const tab: Tab = tabUrl && tabs.includes(tabUrl) ? tabUrl : 'overview';

  function chonTab(x: Tab) {
    const moi = new URLSearchParams(params.toString());
    if (x === 'overview') moi.delete('tab');
    else moi.set('tab', x);
    const qs = moi.toString();
    router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false });
  }

  function chonNhanh(ma: MaKy) {
    setMaKy(ma);
    setKy(khoangKy(ma));
  }

  function doiKy(next: Ky) {
    setMaKy('tuy-chon');
    setKy(next);
  }

  const phamVi =
    locationId === undefined
      ? t('tongQuan.phamViToanHeThong')
      : (locationOptions.find((l) => l.id === locationId)?.name ??
        t('tongQuan.phamViClbDangChon'));
  const khongCoQuyen = q.error instanceof ApiError && q.error.isForbidden;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <ChonKy ma={maKy} ky={ky} onChonNhanh={chonNhanh} onDoiKy={doiKy} />
        <p className="text-xs text-muted">
          {t('tongQuan.phamVi', { soNgay: soNgay(ky), phamVi })}
        </p>
      </div>

      {tabs.length > 1 ? (
        <ThanhTab
          aria-label={t('roleReport.tabs')}
          value={tab}
          onChange={chonTab}
          items={tabs.map((x) => ({ id: x, label: t(`roleReport.tab.${x}`) }))}
        />
      ) : null}

      {tab === 'operations' ? (
        <div role="tabpanel">
          <OperationsTab ky={ky} locationId={locationId} onOpenSales={() => chonTab('sales')} />
        </div>
      ) : tab === 'sales' ? (
        <div role="tabpanel">
          <SalesTab ky={ky} locationId={locationId} />
        </div>
      ) : khongCoQuyen ? (
        <Card className="text-center text-sm text-muted">{t('tongQuan.canQuyenBaoCao')}</Card>
      ) : (
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
        >
          {q.data ? <NoiDung data={q.data} ky={ky} /> : null}
        </QueryState>
      )}
    </div>
  );
}

function NoiDung({ data, ky }: { data: TongQuan; ky: Ky }) {
  const t = useT();
  const user = useSession();
  const { tien, congNo, hoiVien, vaoCua, pheuLead, sapHetHan } = data;

  /* Điền 0 cho ngày không phát sinh trước khi vẽ; biểu đồ không tự vá dữ liệu. */
  const diem = useMemo(() => dienDayChuoiNgay(diemTuTien(tien?.theoNgay ?? []), ky), [tien, ky]);

  return (
    <div className="space-y-4">
      {/* Hôm nay — việc người vận hành nhìn cuối ngày: tiền đã vào, ca đã đóng / chốt chưa. */}
      {tien || vaoCua ? (
        <Card className="space-y-3">
          <h2 className="text-sm font-bold text-ink">
            {t('tongQuan.homNay')} · {data.homNay}
          </h2>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            {tien ? (
              <>
                <O
                  nhan={t('tongQuan.tienThuHomNay')}
                  so={money(tien.homNay.thuan)}
                  phu={t('tongQuan.thuChi', { thu: money(tien.homNay.thu), chi: money(tien.homNay.chi) })}
                />
                <O
                  href="/ban-hang/giam-sat-ca"
                  nhan={t('tongQuan.caThuNgan')}
                  so={t('tongQuan.caMoDong', { dangMo: tien.caHomNay.dangMo, daDong: tien.caHomNay.daDong })}
                  phu={t('tongQuan.daChotNgay', {
                    soClbDaChot: tien.caHomNay.soClbDaChot,
                    soClb: tien.caHomNay.soClb,
                  })}
                />
              </>
            ) : null}
            {vaoCua ? <O nhan={t('tongQuan.luotVaoHomNay')} so={vaoCua.homNay} /> : null}
          </div>
        </Card>
      ) : null}

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-5">
        {tien ? (
          <ChiSoCard
            nhan={t('tongQuan.tienThuThuan')}
            giaTri={money(tien.ky.thuan)}
            nay={tien.ky.thuan}
            truoc={tien.kyTruoc.thuan}
            phu={t('tongQuan.thuChi', { thu: money(tien.ky.thu), chi: money(tien.ky.chi) })}
          />
        ) : null}
        {/* Công nợ là số CHỐT TẠI THỜI ĐIỂM XEM, không thuộc kỳ nào — không so kỳ trước. Tăng là xấu. */}
        {congNo ? (
          <ChiSoCard
            nhan={t('tongQuan.conPhaiThu')}
            giaTri={money(congNo.conPhaiThu)}
            tangLaTot={false}
            phu={t('tongQuan.congNoPhu', { soDon: congNo.soDon, choXacMinh: money(congNo.choXacMinh) })}
          />
        ) : null}
        {hoiVien ? (
          <ChiSoCard
            nhan={t('tongQuan.hoiVienDangHoatDong')}
            giaTri={hoiVien.dangHoatDong}
            phu={t('tongQuan.taiThoiDiemXem')}
          />
        ) : null}
        {vaoCua ? (
          <ChiSoCard
            nhan={t('tongQuan.luotVaoCua')}
            giaTri={vaoCua.ky}
            nay={vaoCua.ky}
            truoc={vaoCua.kyTruoc}
            phu={vaoCua.tuChoiKy > 0 ? t('tongQuan.tuChoi', { so: vaoCua.tuChoiKy }) : undefined}
          />
        ) : null}
        {pheuLead ? (
          <ChiSoCard
            nhan={t('tongQuan.leadMoi')}
            giaTri={pheuLead.taoTrongKy}
            nay={pheuLead.taoTrongKy}
            truoc={pheuLead.taoKyTruoc}
            phu={
              pheuLead.tyLeChuyenDoi === null
                ? undefined
                : t('tongQuan.tyLeChuyenDoi', {
                    tyLe: pheuLead.tyLeChuyenDoi.toFixed(1).replace('.', ','),
                    thanhCong: pheuLead.thanhCong,
                  })
            }
          />
        ) : null}
      </div>

      {tien ? (
        <Card className="space-y-3">
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <h2 className="text-sm font-bold text-ink">{t('tongQuan.tienTheoNgay')}</h2>
            <span className="text-xs text-muted">{t('tongQuan.cachTinhTien')}</span>
          </div>
          <BieuDoCot diem={diem} />
          {tien.theoPhuongThuc.length > 0 ? (
            <div className="flex flex-wrap gap-x-6 gap-y-1 border-t border-line pt-3 text-sm">
              {tien.theoPhuongThuc.map((p) => (
                <span key={p.phuongThuc}>
                  <span className="text-muted">{t(`tongQuan.pt.${p.phuongThuc}`)}: </span>
                  <span className="font-semibold tabular-nums text-ink">{money(p.thuan)}</span>
                </span>
              ))}
            </div>
          ) : null}
        </Card>
      ) : null}

      {pheuLead || sapHetHan ? (
        <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
          {pheuLead ? (
            <Card className="space-y-3">
              <h2 className="text-sm font-bold text-ink">{t('tongQuan.pheuLead')}</h2>
              <PheuLeadBieuDo data={pheuLead} />
            </Card>
          ) : null}
          {sapHetHan ? (
            <Card className="space-y-3">
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <h2 className="text-sm font-bold text-ink">{t('tongQuan.sapHetHan')}</h2>
                {/* Màn Gói sắp hết hạn bị tắt cho vai trò này (V54, vd Sale): mở tab trong Màn làm việc. */}
                <Link
                  href={(user.anManHinh ?? []).includes('/tai-tuc') ? HREF_SAP_HET_HAN_CUA_TOI : '/tai-tuc'}
                  className="text-xs font-semibold text-brand hover:underline"
                >
                  {t('tongQuan.xemTatCa')}
                </Link>
              </div>
              <p className="text-xs text-muted">
                {t('tongQuan.sapHetHanPhu', {
                  tong: sapHetHan.tong,
                  goiThoiHan: sapHetHan.goiThoiHan,
                  goiPt: sapHetHan.goiPt,
                })}
              </p>
              <BangSapHetHan rows={sapHetHan.danhSach} />
            </Card>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

/** Một ô số của khối "hôm nay"; có href thì dẫn thẳng tới màn xử lý. */
function O({
  href,
  nhan,
  so,
  phu,
}: {
  href?: string;
  /** Chữ ĐÃ DỊCH. */
  nhan: string;
  so: React.ReactNode;
  phu?: string;
}) {
  const noiDung = (
    <>
      <span className="block text-xs text-muted">{nhan}</span>
      <span className="block text-lg font-bold leading-tight tabular-nums text-ink">{so}</span>
      {phu ? <span className="block text-xs text-muted">{phu}</span> : null}
    </>
  );
  const lop = 'block rounded-control border border-line px-3 py-2.5';
  return href ? (
    <Link href={href} className={`${lop} transition-colors hover:bg-brand-tint`}>
      {noiDung}
    </Link>
  ) : (
    <div className={lop}>{noiDung}</div>
  );
}
