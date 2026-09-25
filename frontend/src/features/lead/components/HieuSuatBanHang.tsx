'use client';

import { useId, useState, type ReactNode } from 'react';
import { Check, ChevronDown, ChevronUp, Pencil, TrendingUp, X } from 'lucide-react';
import { MoneyInput, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import {
  MUC_TIEU_PHAN_HOI_PHUT,
  NGUONG_QUA_HAN,
  SAP_XEP_HIEU_SUAT,
  chenhDiem,
  mucChiTieu,
  phanTram,
  phanTramChiTieu,
  sapXepNguoiBan,
  tiLe,
  trieu,
  type SapXepHieuSuat,
} from '../hieuSuat';
import { useDatChiTieu } from '../hooks/useBaoCaoMutations';
import type { HieuSuatLead, HieuSuatNguoiBan, VaiTroBan } from '../types';

/* Hiệu suất bán hàng — phần dưới của thanh Lead Flow, chỉ Quản lý trở lên thấy.

   Nằm chung khung với LeadSubNav chứ không thành màn riêng: quản lý nhìn phễu,
   số của từng người và danh sách lead trên cùng một bộ lọc. Bấm tên một người
   = lọc danh sách lead bên dưới theo người đó (dùng lại bộ lọc saleId có sẵn).

   Sale và PT dùng chung một bộ chỉ số. Định nghĩa chỉ số: hieuSuat.ts. */

interface Props {
  data?: HieuSuatLead;
  isLoading: boolean;
  isError: boolean;
  onRetry: () => void;
  ky: string;
  onKy: (ky: string) => void;
  vaiTro?: VaiTroBan;
  onVaiTro: (v: VaiTroBan | undefined) => void;
  /** saleId đang lọc ở danh sách lead. */
  nguoiBanDangChon?: string;
  onChonNguoiBan: (id: string | undefined) => void;
  /** Quản lý CLB trở lên đặt được chỉ tiêu tháng cho từng người. */
  duocDatChiTieu?: boolean;
}

const THANH: Record<ReturnType<typeof mucChiTieu>, string> = {
  ok: 'bg-ok',
  brand: 'bg-brand',
  bad: 'bg-bad',
  none: 'bg-line',
};

export function HieuSuatBanHang({
  data,
  isLoading,
  isError,
  onRetry,
  ky,
  onKy,
  vaiTro,
  onVaiTro,
  nguoiBanDangChon,
  onChonNguoiBan,
  duocDatChiTieu = false,
}: Props) {
  const t = useT();
  const uid = useId();
  const [moRong, setMoRong] = useState(true);
  const [sapXep, setSapXep] = useState<SapXepHieuSuat>('chiTieu');

  const doi = data?.tongDoi;
  const truoc = data?.tongDoiKyTruoc;
  const kyTruocNhan = data ? thangNhan(data.kyTruoc) : '';

  return (
    <section aria-labelledby={`${uid}-td`} className="border-t border-line">
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5">
        <div className="flex flex-wrap items-center gap-2">
          <TrendingUp className="h-4 w-4 text-brand" aria-hidden />
          <h2 id={`${uid}-td`} className="text-sm font-bold text-ink">
            {t('lead.hieuSuat.tieuDe')}
          </h2>
          {data ? (
            <span className="text-xs text-muted">{t('lead.hieuSuat.conNgay', { so: data.soNgayConLai })}</span>
          ) : null}
          {data?.duLieuMau ? (
            <span
              title={t('lead.hieuSuat.duLieuMauGoiY')}
              className="rounded-full bg-pill-warn-bg px-2 py-0.5 text-[11px] font-semibold text-pill-warn-fg"
            >
              {t('lead.hieuSuat.duLieuMau')}
            </span>
          ) : null}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {moRong ? (
            <>
              <label className="flex items-center gap-1.5 text-xs text-muted">
                {t('lead.hieuSuat.ky')}
                <input
                  type="month"
                  value={ky}
                  onChange={(e) => e.target.value && onKy(e.target.value)}
                  className="field h-8 w-36 py-1 text-xs"
                />
              </label>
              <div role="group" aria-label={t('lead.hieuSuat.vaiTro')} className="flex rounded-control border border-line bg-surface p-0.5">
                {([undefined, 'SALE', 'PT'] as const).map((v) => (
                  <button
                    key={v ?? 'all'}
                    type="button"
                    aria-pressed={vaiTro === v}
                    onClick={() => onVaiTro(v)}
                    className={cn(
                      'rounded-[8px] px-2.5 py-1 text-xs font-semibold transition-colors',
                      vaiTro === v ? 'bg-brand text-white' : 'text-muted hover:text-ink',
                    )}
                  >
                    {v === undefined ? t('lead.hieuSuat.tatCa') : v === 'SALE' ? t('lead.hieuSuat.sale') : t('lead.hieuSuat.pt')}
                  </button>
                ))}
              </div>
            </>
          ) : null}
          <button
            type="button"
            onClick={() => setMoRong((m) => !m)}
            aria-expanded={moRong}
            aria-controls={`${uid}-than`}
            className="inline-flex items-center gap-1 rounded-control px-2 py-1 text-xs font-semibold text-brand hover:bg-brand-soft"
          >
            {moRong ? <ChevronUp className="h-3.5 w-3.5" aria-hidden /> : <ChevronDown className="h-3.5 w-3.5" aria-hidden />}
            {moRong ? t('lead.hieuSuat.thuGon') : t('lead.hieuSuat.moRong')}
          </button>
        </div>
      </div>

      {moRong ? (
        <div id={`${uid}-than`} className="space-y-2 px-2 pb-2">
          {isError ? (
            <div className="flex items-center gap-3 rounded-control bg-pill-bad-bg px-3 py-2 text-xs text-pill-bad-fg">
              {t('lead.hieuSuat.loi')}
              <button type="button" onClick={onRetry} className="font-semibold underline">
                {t('lead.hieuSuat.thuLai')}
              </button>
            </div>
          ) : null}

          <div className={cn('grid grid-cols-2 gap-1 md:grid-cols-3 xl:grid-cols-5', isLoading && !data && 'animate-pulse')}>
            <O tieuDe={t('lead.hieuSuat.doanhSo')} so={doi ? trieu(doi.doanhSoDaThu) : '…'}>
              {doi && doi.chiTieu ? (
                <>
                  <ThanhTienDo pct={phanTramChiTieu(doi)} />
                  <span>
                    {t('lead.hieuSuat.chiTieuPct', { pct: phanTram(phanTramChiTieu(doi)), chiTieu: trieu(doi.chiTieu) })}
                  </span>
                </>
              ) : doi ? (
                <span>{t('lead.hieuSuat.chuaCoChiTieu')}</span>
              ) : null}
            </O>

            <O tieuDe={t('lead.hieuSuat.hopDong')} so={doi ? String(doi.chot) : '…'}>
              {doi && truoc ? (
                <Delta
                  tot={doi.chot >= truoc.chot}
                  nhan={`${doi.chot - truoc.chot >= 0 ? '▲' : '▼'} ${Math.abs(doi.chot - truoc.chot)} ${t('lead.hieuSuat.soVoiTruoc', { ky: kyTruocNhan })}`}
                />
              ) : null}
              {doi ? (
                <span>{t('lead.hieuSuat.giaTriTb', { so: trieu(doi.soHopDong ? doi.doanhSoDaThu / doi.soHopDong : null) })}</span>
              ) : null}
            </O>

            <O tieuDe={t('lead.hieuSuat.tiLeChot')} so={doi ? phanTram(tiLe(doi.chot, doi.leadNhan), 1) : '…'}>
              {doi && truoc ? <DeltaDiem nay={tiLe(doi.chot, doi.leadNhan)} truoc={tiLe(truoc.chot, truoc.leadNhan)} /> : null}
              {doi ? <span>{t('lead.hieuSuat.chotTren', { chot: doi.chot, lead: doi.leadNhan })}</span> : null}
            </O>

            <O
              tieuDe={t('lead.hieuSuat.phanHoi')}
              so={doi?.phanHoiTbPhut != null ? t('lead.hieuSuat.phut', { so: doi.phanHoiTbPhut }) : doi ? '—' : '…'}
              mauSo={doi?.phanHoiTbPhut != null && doi.phanHoiTbPhut > MUC_TIEU_PHAN_HOI_PHUT ? 'text-warn' : undefined}
            >
              {doi?.phanHoiTbPhut != null && truoc?.phanHoiTbPhut != null ? (
                <Delta
                  tot={doi.phanHoiTbPhut <= truoc.phanHoiTbPhut}
                  nhan={`${t(doi.phanHoiTbPhut <= truoc.phanHoiTbPhut ? 'lead.hieuSuat.nhanHon' : 'lead.hieuSuat.chamHon', { so: Math.abs(doi.phanHoiTbPhut - truoc.phanHoiTbPhut) })} ${t('lead.hieuSuat.soVoiTruoc', { ky: kyTruocNhan })}`}
                />
              ) : null}
              <span>{t('lead.hieuSuat.mucTieuPhanHoi', { so: MUC_TIEU_PHAN_HOI_PHUT })}</span>
            </O>

            <O
              tieuDe={t('lead.hieuSuat.quaHan')}
              so={doi ? String(doi.quaHanChamSoc) : '…'}
              mauSo={doi && doi.quaHanChamSoc > 0 ? 'text-bad' : undefined}
            >
              <span>{t('lead.hieuSuat.quaHanGoiY')}</span>
            </O>
          </div>

          {data ? (
            <BangNguoiBan
              data={data}
              duocDatChiTieu={duocDatChiTieu}
              sapXep={sapXep}
              onSapXep={setSapXep}
              dangChon={nguoiBanDangChon}
              onChon={onChonNguoiBan}
            />
          ) : null}
        </div>
      ) : null}
    </section>
  );
}

function BangNguoiBan({
  data,
  duocDatChiTieu,
  sapXep,
  onSapXep,
  dangChon,
  onChon,
}: {
  data: HieuSuatLead;
  duocDatChiTieu: boolean;
  sapXep: SapXepHieuSuat;
  onSapXep: (s: SapXepHieuSuat) => void;
  dangChon?: string;
  onChon: (id: string | undefined) => void;
}) {
  const t = useT();
  const ds = sapXepNguoiBan(data.nguoiBan, sapXep);

  return (
    <div className="rounded-control border border-line bg-surface">
      <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2">
        <span className="text-xs font-semibold text-ink">{t('lead.hieuSuat.nguoiBan')}</span>
        <label className="flex items-center gap-1.5 text-xs text-muted">
          {t('lead.hieuSuat.sapXep')}
          <select
            value={sapXep}
            onChange={(e) => onSapXep(e.target.value as SapXepHieuSuat)}
            className="field h-8 w-40 py-1 text-xs"
          >
            {SAP_XEP_HIEU_SUAT.map((s) => (
              <option key={s} value={s}>
                {t(`lead.hieuSuat.sapXep.${s}`)}
              </option>
            ))}
          </select>
        </label>
      </div>

      {ds.length === 0 ? (
        <p className="px-3 pb-3 text-xs text-muted">{t('lead.hieuSuat.trong')}</p>
      ) : (
        <Table className="text-xs">
          <thead>
            <tr className="bg-bg/60">
              <Th className="w-8">#</Th>
              <Th>{t('lead.hieuSuat.nguoiBan')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.lead')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.phanHoi')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.book')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.lenClb')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.chot')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.doanhSo')}</Th>
              <Th className="w-44">{t('lead.hieuSuat.cot.chiTieu')}</Th>
              <Th align="right">{t('lead.hieuSuat.cot.quaHan')}</Th>
            </tr>
          </thead>
          <tbody>
            {ds.map((n, i) => {
              const chon = dangChon === n.nguoiBanId;
              const pct = phanTramChiTieu(n);
              return (
                <tr key={n.nguoiBanId} className={cn(chon ? 'bg-brand-soft' : 'hover:bg-brand-tint')}>
                  <Td className="font-semibold text-muted">{i + 1}</Td>
                  <Td>
                    <button
                      type="button"
                      aria-pressed={chon}
                      title={chon ? t('lead.hieuSuat.dangLoc') : t('lead.hieuSuat.locTheo', { ten: n.hoTen })}
                      onClick={() => onChon(chon ? undefined : n.nguoiBanId)}
                      className="flex items-center gap-2 text-left"
                    >
                      <span className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-brand-soft text-[11px] font-bold text-brand-ink">
                        {chuDau(n.hoTen)}
                      </span>
                      <span className="min-w-0">
                        <span className={cn('block truncate font-semibold', chon ? 'text-brand-ink' : 'text-ink')}>{n.hoTen}</span>
                        <span
                          className={cn(
                            'inline-block rounded-full px-1.5 text-[10px] font-bold',
                            n.vaiTro === 'PT' ? 'bg-pill-alt-bg text-pill-alt-fg' : 'bg-pill-bg text-pill-fg',
                          )}
                        >
                          {n.vaiTro === 'PT' ? t('lead.hieuSuat.pt') : t('lead.hieuSuat.sale')}
                        </span>
                      </span>
                    </button>
                  </Td>
                  <Td align="right">{n.leadNhan}</Td>
                  <Td
                    align="right"
                    className={cn(n.phanHoiTbPhut != null && n.phanHoiTbPhut > MUC_TIEU_PHAN_HOI_PHUT && 'font-semibold text-warn')}
                  >
                    {n.phanHoiTbPhut != null ? t('lead.hieuSuat.phut', { so: n.phanHoiTbPhut }) : '—'}
                  </Td>
                  <Td align="right">{phanTram(tiLe(n.daBookHen, n.leadNhan))}</Td>
                  <Td align="right">{phanTram(tiLe(n.daLenClb, n.daBookHen))}</Td>
                  <Td align="right">
                    <b>{n.chot}</b> <span className="text-muted">· {phanTram(tiLe(n.chot, n.leadNhan))}</span>
                  </Td>
                  <Td align="right" className="font-semibold">
                    {trieu(n.doanhSoDaThu)}
                  </Td>
                  <Td>
                    <OChiTieu nguoi={n} ky={data.ky} pct={pct} duocSua={duocDatChiTieu} />
                  </Td>
                  <Td align="right" className={cn('font-semibold', n.quaHanChamSoc > NGUONG_QUA_HAN && 'text-bad')}>
                    {n.quaHanChamSoc}
                  </Td>
                </tr>
              );
            })}
          </tbody>
        </Table>
      )}
    </div>
  );
}

/** Ô % chỉ tiêu của một người; Quản lý bấm bút chì để đặt / sửa chỉ tiêu tháng
    ngay tại chỗ. Để trống hoặc 0 rồi lưu = xoá chỉ tiêu. */
function OChiTieu({
  nguoi,
  ky,
  pct,
  duocSua,
}: {
  nguoi: HieuSuatNguoiBan;
  ky: string;
  pct: number | null;
  duocSua: boolean;
}) {
  const t = useT();
  const [sua, setSua] = useState(false);
  const [giaTri, setGiaTri] = useState<number | null>(nguoi.chiTieu);
  const dat = useDatChiTieu();

  if (sua) {
    return (
      <form
        className="flex items-center gap-1"
        onSubmit={(e) => {
          e.preventDefault();
          dat.mutate(
            { nguoiBanId: nguoi.nguoiBanId, ky, chiTieu: giaTri ? giaTri : null },
            { onSuccess: () => setSua(false) },
          );
        }}
      >
        <MoneyInput
          value={giaTri}
          onValueChange={setGiaTri}
          aria-label={t('lead.chiTieu.nhap', { ten: nguoi.hoTen })}
          placeholder={t('lead.chiTieu.goiY')}
          className="h-7 w-28 py-0 text-xs"
          autoFocus
        />
        <button
          type="submit"
          disabled={dat.isPending}
          aria-label={t('action.luu')}
          className="rounded-control p-1 text-ok hover:bg-brand-tint disabled:opacity-50"
        >
          <Check className="h-3.5 w-3.5" aria-hidden />
        </button>
        <button
          type="button"
          onClick={() => setSua(false)}
          aria-label={t('action.huy')}
          className="rounded-control p-1 text-muted hover:bg-brand-tint"
        >
          <X className="h-3.5 w-3.5" aria-hidden />
        </button>
      </form>
    );
  }

  return (
    <span className="flex items-center gap-2" title={nguoi.chiTieu ? t('lead.chiTieu.la', { so: trieu(nguoi.chiTieu) }) : t('lead.hieuSuat.chuaCoChiTieu')}>
      <ThanhTienDo pct={pct} className="flex-1" />
      <span className="w-10 text-right font-semibold tabular-nums">{phanTram(pct)}</span>
      {duocSua ? (
        <button
          type="button"
          onClick={() => {
            setGiaTri(nguoi.chiTieu);
            setSua(true);
          }}
          aria-label={t('lead.chiTieu.dat', { ten: nguoi.hoTen })}
          className="rounded-control p-1 text-muted hover:bg-brand-tint hover:text-brand"
        >
          <Pencil className="h-3.5 w-3.5" aria-hidden />
        </button>
      ) : null}
    </span>
  );
}

function O({ tieuDe, so, mauSo, children }: { tieuDe: string; so: string; mauSo?: string; children?: ReactNode }) {
  return (
    <div className="flex min-w-0 flex-col gap-0.5 rounded-control bg-bg/60 px-2.5 py-2">
      <span className="truncate text-xs font-semibold text-muted">{tieuDe}</span>
      <span className={cn('text-2xl font-bold leading-7 tabular-nums text-ink', mauSo)}>{so}</span>
      <span className="flex flex-col gap-0.5 text-[11px] text-muted">{children}</span>
    </div>
  );
}

function ThanhTienDo({ pct, className }: { pct: number | null; className?: string }) {
  return (
    <span className={cn('block h-1.5 overflow-hidden rounded-full bg-brand-soft', className)} aria-hidden>
      <span
        className={cn('block h-full rounded-full', THANH[mucChiTieu(pct)])}
        style={{ width: `${Math.min(100, Math.round((pct ?? 0) * 100))}%` }}
      />
    </span>
  );
}

function Delta({ tot, nhan }: { tot: boolean; nhan: string }) {
  return <span className={cn('font-semibold', tot ? 'text-ok' : 'text-warn')}>{nhan}</span>;
}

function DeltaDiem({ nay, truoc }: { nay: number | null; truoc: number | null }) {
  const t = useT();
  const d = chenhDiem(nay, truoc);
  if (d === null) return null;
  const so = Math.abs(d).toLocaleString('vi-VN', { maximumFractionDigits: 1 });
  return <Delta tot={d >= 0} nhan={`${d >= 0 ? '▲' : '▼'} ${t('lead.hieuSuat.diem', { so })}`} />;
}

function chuDau(hoTen: string): string {
  const p = hoTen.trim().split(/\s+/);
  return ((p[0]?.[0] ?? '') + (p.length > 1 ? (p[p.length - 1]?.[0] ?? '') : '')).toUpperCase();
}

/** '2026-08' → '08/2026'. */
function thangNhan(ky: string): string {
  const [y, m] = ky.split('-');
  return `${m}/${y}`;
}
