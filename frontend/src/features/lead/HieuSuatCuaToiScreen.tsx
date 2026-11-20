'use client';

import { Button } from '@/components/ui';
import { useMemo, useState, type ReactNode } from 'react';
import Link from 'next/link';
import { ArrowRight } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import {
  BUOC_PHEU_CA_NHAN,
  buocYeuNhat,
  chenhDiem,
  conThieu,
  kyHienTai,
  kyTruocCua,
  phanTram,
  phanTramChiTieu,
  tiLe,
  trieu,
  type BuocPheuCaNhan,
} from './hieuSuat';
import { useHieuSuatCuaToi, usePheuLead } from './hooks/useLead';
import type { ChiSoHieuSuat, DoanhSoTuan } from './types';
import { HREF_MAN_LAM_VIEC, KHONG_CO_NHAN_VIEN, TONG_VIEC, VIEC_HOM_NAY, soViec } from './viecSale';

/* Hiệu suất của tôi — trang đầu của Sale/PT (/lead/cua-toi).

   ┌ Tiến độ chỉ tiêu (vòng %, doanh số đã thu / chỉ tiêu, còn thiếu bao nhiêu)
   │   └ Việc hôm nay giúp đạt chỉ tiêu → Mở màn làm việc
   ├ 4 chỉ số so với trung bình đội (phản hồi, book hẹn, lên CLB, chốt)
   └ Phễu của tôi (vạch xám = TB đội) · Doanh số theo tuần

   Không có số của từng đồng nghiệp — chỉ trung bình đội và thứ hạng. Sale và
   PT dùng chung màn và bộ chỉ số. Số liệu: GET /lead/hieu-suat/cua-toi (backend
   thật, xem hieuSuatApi). Việc hôm nay: GET /lead/pheu với
   saleId = chính mình, cùng nguồn với Màn làm việc. */

const SO_THANG_CHON = 6;

export function HieuSuatCuaToiScreen() {
  const t = useT();
  const user = useSession();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const [ky, setKy] = useState(() => kyHienTai());

  const cacKy = useMemo(() => {
    const ds = [kyHienTai()];
    while (ds.length < SO_THANG_CHON) ds.push(kyTruocCua(ds[ds.length - 1] as string));
    return ds;
  }, []);

  const q = useHieuSuatCuaToi({ ky, locationId });
  /* Lead gắn theo id NHÂN VIÊN (leads.assigned_sale_id), còn user.id là id tài
     khoản — lấy id nhân viên từ chính số hiệu suất backend trả về. */
  const pheu = usePheuLead({ saleId: q.data?.cuaToi.nguoiBanId ?? user.employeeId ?? KHONG_CO_NHAN_VIEN, locationId });

  const d = q.data;
  const toiCs = d?.cuaToi;
  const doi = d?.trungBinhDoi;
  const pct = toiCs ? phanTramChiTieu(toiCs) : null;
  const thieu = toiCs ? conThieu(toiCs) : null;
  const hoTen = (user.fullName ?? user.login).trim();
  const tenGoi = hoTen.split(/\s+/).pop() ?? hoTen;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <p className="text-sm text-muted">
            {d ? t('lead.cuaToi.chao', { ten: tenGoi, so: d.soNgayConLai, thang: Number(ky.slice(5)) }) : ' '}
          </p>
          <h1 className="text-2xl font-bold text-ink">{t('lead.cuaToi.tieuDe')}</h1>
        </div>
        <div className="flex items-end gap-2">
          {d?.duLieuMau ? (
            <span
              title={t('lead.hieuSuat.duLieuMauGoiY')}
              className="mb-2 rounded-full bg-pill-warn-bg px-2 py-0.5 text-2xs font-semibold text-pill-warn-fg"
            >
              {t('lead.hieuSuat.duLieuMau')}
            </span>
          ) : null}
          <label className="flex flex-col gap-0.5 text-xs text-muted">
            {t('lead.hieuSuat.ky')}
            <select className="field h-10 w-44 text-sm" value={ky} onChange={(e) => setKy(e.target.value)}>
              {cacKy.map((k) => (
                <option key={k} value={k}>
                  {t('lead.cuaToi.thang', { thang: Number(k.slice(5)), nam: k.slice(0, 4) })}
                </option>
              ))}
            </select>
          </label>
        </div>
      </div>

      {q.isError ? (
        <div className="flex items-center gap-3 rounded-card bg-pill-bad-bg px-4 py-3 text-sm text-pill-bad-fg">
          {t('lead.hieuSuat.loi')}
          <Button variant="link" onClick={() => void q.refetch()} className="text-pill-bad-fg underline">
            {t('lead.hieuSuat.thuLai')}
          </Button>
        </div>
      ) : null}

      <section className="grid gap-4 lg:grid-cols-3">
        <div className="flex flex-col gap-6 rounded-card bg-brand-ink p-6 text-white shadow-card sm:flex-row sm:items-center lg:col-span-2">
          <VongChiTieu pct={pct} nhan={t('lead.cuaToi.chiTieu')} />
          <div className="min-w-0 flex-1 space-y-2">
            <p className="text-sm text-white/75">{t('lead.hieuSuat.doanhSo')}</p>
            <p className="text-4xl font-bold leading-tight tabular-nums">
              {toiCs ? trieu(toiCs.doanhSoDaThu) : '…'}
              {toiCs?.chiTieu ? (
                <span className="ml-1 text-lg font-medium text-white/75">/ {trieu(toiCs.chiTieu)}</span>
              ) : null}
            </p>
            <p className="text-[15px]">
              {!toiCs
                ? ' '
                : !thieu
                  ? t('lead.hieuSuat.chuaCoChiTieu')
                  : thieu.tien === 0
                    ? t('lead.cuaToi.daDat')
                    : (
                        <>
                          {t('lead.cuaToi.conThieu1')} <b>{trieu(thieu.tien)}</b>
                          {thieu.hopDong > 0 ? (
                            <>
                              {t('lead.cuaToi.conThieu2')} <b>{t('lead.cuaToi.soHopDong', { so: thieu.hopDong })}</b>
                              {t('lead.cuaToi.conThieu3')}
                            </>
                          ) : (
                            '.'
                          )}
                        </>
                      )}
            </p>
            {toiCs ? (
              <div className="flex flex-wrap gap-2 pt-1 text-[13px]">
                <Chip>{t('lead.cuaToi.soHopDong', { so: toiCs.soHopDong })}</Chip>
                <Chip>
                  {t('lead.hieuSuat.giaTriTb', {
                    so: trieu(toiCs.soHopDong ? toiCs.doanhSoDaThu / toiCs.soHopDong : null),
                  })}
                </Chip>
                {d?.hang ? <Chip>{t('lead.cuaToi.hang', { viTri: d.hang.viTri, tong: d.hang.tongSo })}</Chip> : null}
              </div>
            ) : null}
          </div>
        </div>

        <div className="flex flex-col rounded-card border border-line bg-surface p-5 shadow-card">
          <h2 className="text-base font-semibold text-ink">{t('lead.cuaToi.viecHomNay')}</h2>
          <ul className="mt-2 flex-1 divide-y divide-line">
            {VIEC_HOM_NAY.map((v) => {
              const so = soViec(pheu.data, v);
              return (
                <li key={v}>
                  <Link
                    href={`${HREF_MAN_LAM_VIEC}?viec=${v}`}
                    className="flex items-center justify-between gap-3 py-3 text-sm text-ink hover:text-brand"
                  >
                    <span>{t(`lead.viec.${v}`)}</span>
                    <b
                      className={cn(
                        'tabular-nums',
                        so ? { bad: 'text-bad', warn: 'text-warn', ink: 'text-ink' }[TONG_VIEC[v]] : 'text-muted',
                      )}
                    >
                      {so ?? '…'}
                    </b>
                  </Link>
                </li>
              );
            })}
          </ul>
          <Link
            href={HREF_MAN_LAM_VIEC}
            className="mt-3 inline-flex h-11 items-center justify-center gap-2 rounded-control bg-brand font-semibold text-white hover:bg-brand-ink"
          >
            {t('lead.cuaToi.moManLamViec')}
            <ArrowRight className="h-4 w-4" aria-hidden />
          </Link>
        </div>
      </section>

      <section aria-label={t('lead.cuaToi.soVoiDoi')} className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <OSoSanh
          nhan={t('lead.hieuSuat.phanHoi')}
          giaTri={toiCs?.phanHoiTbPhut != null ? t('lead.hieuSuat.phut', { so: toiCs.phanHoiTbPhut }) : '—'}
          tb={doi?.phanHoiTbPhut != null ? t('lead.hieuSuat.phut', { so: doi.phanHoiTbPhut }) : '—'}
          chenh={
            toiCs?.phanHoiTbPhut != null && doi?.phanHoiTbPhut != null
              ? {
                  tot: toiCs.phanHoiTbPhut <= doi.phanHoiTbPhut,
                  nhan: t(toiCs.phanHoiTbPhut <= doi.phanHoiTbPhut ? 'lead.hieuSuat.nhanHon' : 'lead.hieuSuat.chamHon', {
                    so: Math.abs(toiCs.phanHoiTbPhut - doi.phanHoiTbPhut),
                  }),
                }
              : null
          }
          dangTai={!d}
        />
        <OTiLe nhan={t('lead.cuaToi.tiLeBook')} toi={toiCs} doi={doi} tu="daBookHen" mau="leadNhan" />
        <OTiLe nhan={t('lead.cuaToi.tiLeLenClb')} toi={toiCs} doi={doi} tu="daLenClb" mau="daBookHen" />
        <OTiLe nhan={t('lead.hieuSuat.tiLeChot')} toi={toiCs} doi={doi} tu="chot" mau="leadNhan" soLe={1} />
      </section>

      <section className="grid gap-4 lg:grid-cols-2">
        <PheuCuaToi toi={toiCs} doi={doi} />
        <DoanhSoTheoTuan tuan={d?.theoTuan} />
      </section>
    </div>
  );
}

function Chip({ children }: { children: ReactNode }) {
  return <span className="rounded-full bg-white/15 px-3 py-1">{children}</span>;
}

function VongChiTieu({ pct, nhan }: { pct: number | null; nhan: string }) {
  const r = 62;
  const chuVi = 2 * Math.PI * r;
  const phan = Math.min(1, Math.max(0, pct ?? 0));
  return (
    <svg width="148" height="148" viewBox="0 0 148 148" role="img" aria-label={`${phanTram(pct)} ${nhan}`} className="shrink-0">
      <circle cx="74" cy="74" r={r} fill="none" stroke="rgba(255,255,255,.18)" strokeWidth="14" />
      <circle
        cx="74"
        cy="74"
        r={r}
        fill="none"
        stroke="#fff"
        strokeWidth="14"
        strokeLinecap="round"
        strokeDasharray={`${phan * chuVi} ${chuVi}`}
        transform="rotate(-90 74 74)"
      />
      <text x="74" y="74" textAnchor="middle" fill="#fff" fontSize="30" fontWeight="700">
        {phanTram(pct)}
      </text>
      <text x="74" y="96" textAnchor="middle" fill="rgba(255,255,255,.75)" fontSize="13">
        {nhan}
      </text>
    </svg>
  );
}

function OSoSanh({
  nhan,
  giaTri,
  tb,
  chenh,
  dangTai,
}: {
  nhan: string;
  giaTri: string;
  tb: string;
  chenh: { tot: boolean; nhan: string } | null;
  dangTai: boolean;
}) {
  const t = useT();
  return (
    <div className={cn('flex flex-col gap-1 rounded-card border border-line bg-surface p-4 shadow-card', dangTai && 'animate-pulse')}>
      <span className="text-sm text-muted">{nhan}</span>
      <span className="text-2xl font-bold tabular-nums text-ink">{dangTai ? '…' : giaTri}</span>
      {chenh ? (
        <span className={cn('text-sm font-semibold', chenh.tot ? 'text-ok' : 'text-warn')}>{chenh.nhan}</span>
      ) : (
        <span className="text-sm">&nbsp;</span>
      )}
      <span className="text-sm text-muted">{t('lead.cuaToi.tbDoi', { so: tb })}</span>
    </div>
  );
}

function OTiLe({
  nhan,
  toi,
  doi,
  tu,
  mau,
  soLe = 0,
}: {
  nhan: string;
  toi?: ChiSoHieuSuat;
  doi?: ChiSoHieuSuat;
  tu: BuocPheuCaNhan;
  mau: BuocPheuCaNhan;
  soLe?: number;
}) {
  const t = useT();
  const a = toi ? tiLe(toi[tu], toi[mau]) : null;
  const b = doi ? tiLe(doi[tu], doi[mau]) : null;
  const c = chenhDiem(a, b);
  const so = c === null ? '' : Math.abs(c).toLocaleString('vi-VN', { maximumFractionDigits: 1 });
  return (
    <OSoSanh
      nhan={nhan}
      giaTri={phanTram(a, soLe)}
      tb={phanTram(b, soLe)}
      chenh={c === null ? null : { tot: c >= 0, nhan: t(c >= 0 ? 'lead.cuaToi.caoHon' : 'lead.cuaToi.thapHon', { so }) }}
      dangTai={!toi}
    />
  );
}

function PheuCuaToi({ toi, doi }: { toi?: ChiSoHieuSuat; doi?: ChiSoHieuSuat }) {
  const t = useT();
  const yeu = toi && doi ? buocYeuNhat(toi, doi) : null;
  const goc = toi?.leadNhan ?? 0;
  const gocDoi = doi?.leadNhan ?? 0;

  return (
    <div className="flex flex-col gap-3 rounded-card border border-line bg-surface p-5 shadow-card">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="text-base font-semibold text-ink">{t('lead.cuaToi.pheu')}</h2>
        <span className="text-xs text-muted">{t('lead.cuaToi.vachXam')}</span>
      </div>
      <ul className="space-y-2.5">
        {BUOC_PHEU_CA_NHAN.map((b, i) => {
          const so = toi?.[b] ?? 0;
          const truoc = i > 0 ? toi?.[BUOC_PHEU_CA_NHAN[i - 1] as BuocPheuCaNhan] : undefined;
          const rong = goc > 0 ? (so / goc) * 100 : 0;
          const moc = gocDoi > 0 && doi ? (doi[b] / gocDoi) * 100 : null;
          const laYeu = yeu?.buoc === b;
          return (
            <li key={b} className="grid grid-cols-[110px_minmax(0,1fr)_36px_48px] items-center gap-2.5 text-sm">
              <span className={cn('truncate', laYeu ? 'font-semibold text-warn' : 'text-ink')}>{t(`lead.cuaToi.buoc.${b}`)}</span>
              <span className="relative h-5 rounded-md bg-bg">
                <span
                  className={cn('absolute inset-y-0 left-0 rounded-md', b === 'chot' ? 'bg-ok' : 'bg-brand')}
                  style={{ width: `${rong}%` }}
                />
                {moc !== null ? (
                  <span className="absolute -inset-y-1 w-[3px] rounded bg-muted" style={{ left: `calc(${moc}% - 1px)` }} aria-hidden />
                ) : null}
              </span>
              <span className="text-right font-semibold tabular-nums text-ink">{toi ? so : '…'}</span>
              <span className={cn('text-right text-xs font-semibold tabular-nums', laYeu ? 'text-warn' : 'text-muted')}>
                {i === 0 || truoc === undefined ? '—' : phanTram(tiLe(so, truoc))}
              </span>
            </li>
          );
        })}
      </ul>
      {toi && doi ? (
        <p className="border-t border-line pt-3 text-sm text-muted">
          {yeu
            ? t('lead.cuaToi.goiYYeu', {
                buoc: t(`lead.cuaToi.buoc.${yeu.buoc}`),
                so: Math.abs(yeu.chenh).toLocaleString('vi-VN', { maximumFractionDigits: 1 }),
              })
            : t('lead.cuaToi.goiYTot')}
        </p>
      ) : null}
    </div>
  );
}

function DoanhSoTheoTuan({ tuan }: { tuan?: DoanhSoTuan[] }) {
  const t = useT();
  const max = Math.max(1, ...(tuan ?? []).map((w) => w.doanhSo));
  const coDangDienRa = tuan?.some((w) => w.dangDienRa);
  return (
    <div className="flex flex-col gap-3 rounded-card border border-line bg-surface p-5 shadow-card">
      <h2 className="text-base font-semibold text-ink">{t('lead.cuaToi.theoTuan')}</h2>
      <div className="flex h-52 items-end gap-6 border-b border-line px-2">
        {(tuan ?? []).map((w) => (
          <div key={w.tuan} className="flex h-full flex-1 flex-col items-center justify-end gap-1.5">
            <span className="text-sm font-semibold tabular-nums text-ink">{trieu(w.doanhSo)}</span>
            <span
              className={cn('w-full max-w-[72px] rounded-t-md', w.dangDienRa ? 'bg-brand/40' : 'bg-brand')}
              style={{ height: `${Math.max(2, (w.doanhSo / max) * 150)}px` }}
              title={`${w.tuNgay} → ${w.denNgay}`}
            />
          </div>
        ))}
      </div>
      <div className="flex gap-6 px-2">
        {(tuan ?? []).map((w) => (
          <span key={w.tuan} className="flex-1 text-center text-sm text-muted">
            {t('lead.cuaToi.tuan', { so: w.tuan })}
            {w.dangDienRa ? '*' : ''}
          </span>
        ))}
      </div>
      {coDangDienRa ? <p className="text-xs text-muted">{t('lead.cuaToi.tuanDangDienRa')}</p> : null}
    </div>
  );
}
