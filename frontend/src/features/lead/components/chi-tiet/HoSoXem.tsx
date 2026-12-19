'use client';

import { useState, type ReactNode } from 'react';
import { ChevronDown, Pencil } from 'lucide-react';
import { Button, Chip } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime, isUnderAge, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  NGUONG_DAT,
  NHOM_THU_GON,
  O_HO_SO,
  coGiaTri,
  khoaNhan,
  tinhDayDu,
  type Cong,
  type OHoSo,
} from '../../hoSoMoRong';
import { danhMucMucTieu, danhMucQuanTam } from '../../hoSoLead';
import type { DanhMucLead, LeadChiTiet } from '../../types';
import { NguonBadge } from '../NhanLead';

/* Tab Hồ sơ của chi tiết lead — CHỈ XEM, gọn để đọc lướt:

     Mức đầy đủ   hai thanh Báo giá / Tập thử + chip "còn thiếu" (bấm → mở
                  hộp thoại sửa, tới thẳng ô đó)
     Liên hệ · Nhu cầu · Nguồn — chỉ hiện ô ĐÃ có giá trị
     ▸ Cá nhân / ▸ Thói quen tập / ▸ Trước buổi tập thử — thu gọn, đầu nhóm
       ghi x/y; nhóm chưa có gì thì không hiện

   Sửa làm ở hộp thoại "Sửa hồ sơ" (HoSoKhach), không sửa tại chỗ. */

const CHIP_TOI_DA = 6;

interface Props {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  /** Mở hộp thoại sửa; `khoa` = ô cần tới. */
  onSua: (khoa?: string) => void;
}

export function HoSoXem({ lead, danhMuc, onSua }: Props) {
  const t = useT();
  const k = lead.khachHang;
  const hs = lead.hoSoMoRong ?? { giaTri: {}, khongApDung: {} };
  const dayDu = tinhDayDu(lead);

  const tenQt = new Map(danhMucQuanTam(danhMuc).muc.map((m) => [m.ma, m.ten]));
  const tenMt = new Map(danhMucMucTieu(danhMuc).map((m) => [m.ma, m.ten]));
  const quanTam = (lead.quanTam ?? (lead.dichVuQuanTamId ? [lead.dichVuQuanTamId] : [])).map(
    (m) => tenQt.get(m) ?? (m === lead.dichVuQuanTamId ? lead.dichVuQuanTamTen : undefined) ?? m,
  );
  const mucTieu = (lead.mucTieu ?? []).map((m) => tenMt.get(m) ?? m);

  /* Giá trị hiển thị của một ô hồ sơ mở rộng; null = chưa có. */
  function giaTriO(o: OHoSo): ReactNode {
    const v = hs.giaTri[o.khoa];
    if (o.kieu === 'consent') {
      return coGiaTri(v) ? (
        <span className="text-ok">
          {t('lead.hoSo.xem.daDongY')}
          {typeof v === 'string' && v.length >= 8 ? ` · ${fmtDate(v)}` : ''}
        </span>
      ) : null;
    }
    if (!coGiaTri(v)) {
      const na = hs.khongApDung[o.khoa];
      return na ? <span className="text-muted">{t('lead.hsmr.khongApDung', { lyDo: na })}</span> : null;
    }
    if (o.khoa === 'gioiTinh') return t(`lead.hsmr.gioiTinh.${String(v)}`);
    if (o.kieu === 'date') return fmtDate(String(v));
    return String(v);
  }

  const lienHe = gom([
    k.soDienThoai
      ? {
          nhan: t('lead.truong.sdt'),
          gia: (
            <a href={`tel:${k.soDienThoai}`} className="font-medium tabular-nums text-brand hover:underline">
              {k.soDienThoai}
            </a>
          ),
        }
      : null,
    k.email
      ? {
          nhan: t('chung.email'),
          gia: (
            <a href={`mailto:${k.email}`} className="break-all text-brand hover:underline">
              {k.email}
            </a>
          ),
        }
      : null,
    k.diaChi ? { nhan: t('chung.diaChi'), gia: <span className="break-words">{k.diaChi}</span> } : null,
    lead.cccdCuoi4 ? { nhan: t('chung.cccd'), gia: <span className="tabular-nums">••••{lead.cccdCuoi4}</span> } : null,
    lead.ngayCapCccd ? { nhan: t('chung.ngayCapCccd'), gia: <span className="tabular-nums">{fmtDate(lead.ngayCapCccd)}</span> } : null,
    k.facebookUrl
      ? {
          nhan: t('lead.truong.facebook'),
          gia: (
            <a
              href={k.facebookUrl.startsWith('http') ? k.facebookUrl : `https://${k.facebookUrl}`}
              target="_blank"
              rel="noreferrer"
              className="break-all text-brand hover:underline"
            >
              {k.facebookUrl.replace(/^https?:\/\/(www\.)?/, '')}
            </a>
          ),
        }
      : null,
    k.facebookPsid ? { nhan: t('lead.truong.psid'), gia: <span className="font-mono text-xs">{k.facebookPsid}</span> } : null,
  ]);

  const nhuCau = gom([
    quanTam.length ? { nhan: t('lead.hoSo.xem.quanTam'), gia: <CacThe ds={quanTam} />, rong: true } : null,
    mucTieu.length ? { nhan: t('lead.hoSo.xem.mucTieu'), gia: <CacThe ds={mucTieu} />, rong: true } : null,
    lead.locationTen ? { nhan: t('lead.truong.clb'), gia: lead.locationTen } : null,
    lead.nganSachThang ? { nhan: t('lead.hoSo.nganSach'), gia: money(lead.nganSachThang) } : null,
    ...O_HO_SO.filter((o) => o.nhom === 'nhuCau').map((o) => {
      const g = giaTriO(o);
      return g ? { nhan: t(`lead.hsmr.o.${o.khoa}`), gia: g } : null;
    }),
    lead.nhuCau ? { nhan: t('lead.truong.nhuCau'), gia: <span className="whitespace-pre-line">{lead.nhuCau}</span>, rong: true } : null,
  ]);

  const nguon = gom([
    lead.nguon
      ? {
          nhan: t('lead.truong.nguon'),
          gia: (
            <span className="inline-flex flex-wrap items-center gap-1.5">
              <NguonBadge nguon={lead.nguon} />
              {lead.nguonChiTiet ? <span>{lead.nguonChiTiet.ten}</span> : null}
            </span>
          ),
        }
      : null,
    { nhan: t('lead.truong.loaiCoHoi'), gia: t(`lead.coHoi.${lead.loaiCoHoi}`) },
    { nhan: t('lead.truong.taoLuc'), gia: fmtDateTime(lead.taoLuc) },
    k.ghiChu ? { nhan: t('lead.truong.ghiChuKhach'), gia: <span className="whitespace-pre-line">{k.ghiChu}</span>, rong: true } : null,
  ]);

  const nhomMoRong = NHOM_THU_GON.map((n) => {
    const ds = O_HO_SO.filter((o) => o.nhom === n);
    const dong = ds
      .map((o): DongXem | null => {
        const g = giaTriO(o);
        return g ? { nhan: t(`lead.hsmr.o.${o.khoa}`), gia: g, rong: o.kieu === 'textarea' } : null;
      })
      .filter(laDong);
    return { n, tong: ds.length, dong };
  });
  const moRongTrong = nhomMoRong.every((g) => g.dong.length === 0);
  /* 18/12/2026: guardian of a customer under 18 (stored with the extended profile). */
  const giamHo = gom(
    ['giamHoHoTen', 'giamHoQuanHe', 'giamHoSdt', 'giamHoCccd'].map((key) =>
      hs.giaTri[key] ? { nhan: t(`lead.hsmr.o.${key}`), gia: String(hs.giaTri[key]) } : null,
    ),
  );
  const thieuGiamHo = isUnderAge(hs.giaTri.ngaySinh ? String(hs.giaTri.ngaySinh) : null) && !hs.giaTri.giamHoHoTen;

  return (
    <div className="space-y-4">
      <div className="flex justify-end">
        <Button size="sm" variant="ghost" onClick={() => onSua()}>
          <Pencil className="h-3.5 w-3.5" aria-hidden />
          {t('lead.thaoTac.suaHoSo')}
        </Button>
      </div>
      <MucDayDu baoGia={dayDu.baoGia} dungThu={dayDu.dungThu} onChip={(khoa) => onSua(khoa)} />

      <Khoi tieuDe={t('lead.hoSo.nhom.lienHe')} dong={lienHe} />
      <Khoi tieuDe={t('lead.hoSo.nhom.nhuCau')} dong={nhuCau} />
      <Khoi tieuDe={t('lead.hoSo.nhom.nguon')} dong={nguon} />
      {thieuGiamHo ? (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-card border border-line bg-warn-bg px-3 py-2.5 text-sm text-warn-fg">
          <span>{t('lead.hoSo.xem.thieuGiamHo')}</span>
          <Button variant="link" className="min-h-0 gap-1 px-0 text-xs" onClick={() => onSua('ngaySinh')}>
            <Pencil className="h-3 w-3" aria-hidden />
            {t('lead.hoSo.xem.boSung')}
          </Button>
        </div>
      ) : null}
      <Khoi tieuDe={t('lead.hoSo.nhom.giamHo')} dong={giamHo} />

      {moRongTrong ? (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-card border border-dashed border-line px-3 py-2.5 text-sm text-muted">
          <span>{t('lead.hoSo.xem.moRongTrong')}</span>
          <Button variant="link" className="min-h-0 gap-1 px-0 text-xs"
            onClick={() => onSua('gioiTinh')}
          >
            <Pencil className="h-3 w-3" aria-hidden />
            {t('lead.hoSo.xem.boSung')}
          </Button>
        </div>
      ) : (
        nhomMoRong
          .filter((g) => g.dong.length > 0)
          .map((g) => <NhomThuGon key={g.n} tieuDe={t(`lead.hoSo.nhom.${g.n}`)} daCo={g.dong.length} tong={g.tong} dong={g.dong} />)
      )}
    </div>
  );
}

/* ---------------- mảnh hiển thị ---------------- */

interface DongXem {
  nhan: string;
  gia: ReactNode;
  /** Chiếm cả hàng (chữ dài, danh sách thẻ). */
  rong?: boolean;
}

const laDong = (d: DongXem | null): d is DongXem => d !== null;
const gom = (ds: (DongXem | null)[]): DongXem[] => ds.filter(laDong);

function LuoiDong({ dong }: { dong: DongXem[] }) {
  return (
    <dl className="grid gap-x-4 gap-y-2 sm:grid-cols-2">
      {dong.map((d) => (
        <div key={d.nhan} className={cn('min-w-0', d.rong && 'sm:col-span-2')}>
          <dt className="text-xs font-medium uppercase tracking-wide text-muted">{d.nhan}</dt>
          <dd className="mt-0.5 text-sm text-ink">{d.gia}</dd>
        </div>
      ))}
    </dl>
  );
}

function Khoi({ tieuDe, dong }: { tieuDe: string; dong: DongXem[] }) {
  if (dong.length === 0) return null;
  return (
    <section>
      <h4 className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{tieuDe}</h4>
      <LuoiDong dong={dong} />
    </section>
  );
}

function NhomThuGon({ tieuDe, daCo, tong, dong }: { tieuDe: string; daCo: number; tong: number; dong: DongXem[] }) {
  const t = useT();
  const [mo, setMo] = useState(false);
  return (
    <section className="rounded-card border border-line">
      <button
        type="button"
        className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left"
        aria-expanded={mo}
        onClick={() => setMo((v) => !v)}
      >
        <span className="text-sm font-semibold text-ink">{tieuDe}</span>
        <span className="flex items-center gap-2 text-xs text-muted">
          <span className={cn('tabular-nums', daCo === tong && 'text-ok')}>{t('lead.hoSo.daDien', { so: daCo, tong })}</span>
          <ChevronDown className={cn('h-4 w-4 transition-transform', mo && 'rotate-180')} aria-hidden />
        </span>
      </button>
      {mo ? (
        <div className="border-t border-line p-3">
          <LuoiDong dong={dong} />
        </div>
      ) : null}
    </section>
  );
}

function CacThe({ ds }: { ds: string[] }) {
  return (
    <span className="flex flex-wrap gap-1">
      {ds.map((x) => (
        <span key={x} className="rounded-full bg-brand-tint px-2 py-0.5 text-xs font-medium text-brand-ink">
          {x}
        </span>
      ))}
    </span>
  );
}

/** Hai thanh Báo giá / Tập thử + tối đa 6 chip ô còn thiếu cho mốc kế tiếp.
    Dùng ở cả tab Hồ sơ (bấm chip → mở sửa) lẫn form sửa (bấm chip → tới ô). */
export function MucDayDu({
  baoGia,
  dungThu,
  onChip,
}: {
  baoGia: Cong;
  dungThu: Cong;
  onChip: (khoa: string, coBan: boolean) => void;
}) {
  const t = useT();
  const moc = baoGia.dat ? dungThu : baoGia;
  const thieu = moc.dat ? [] : moc.thieu;
  return (
    <div className="space-y-2 rounded-card border border-line bg-bg/50 px-3 py-2.5">
      <div className="grid grid-cols-2 gap-3">
        <ThanhMoc nhan={t('lead.hoSo.mocBaoGia')} cong={baoGia} />
        <ThanhMoc nhan={t('lead.hoSo.mocTapThu')} cong={dungThu} />
      </div>
      {thieu.length ? (
        <div className="flex flex-wrap items-center gap-1 text-xs">
          <span className="text-muted">
            {t(baoGia.dat ? 'lead.hoSo.thieuTapThu' : 'lead.hoSo.thieuBaoGia', { nguong: NGUONG_DAT })}
          </span>
          {thieu.slice(0, CHIP_TOI_DA).map((m) => (
            <Chip key={m.khoa} className="border-dashed" onClick={() => onChip(m.khoa, m.coBan)}>
              + {t(khoaNhan(m.khoa))}
            </Chip>
          ))}
          {thieu.length > CHIP_TOI_DA ? (
            <span className="text-muted">{t('lead.hoSo.themN', { so: thieu.length - CHIP_TOI_DA })}</span>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

function ThanhMoc({ nhan, cong }: { nhan: string; cong: Cong }) {
  return (
    <div>
      <div className="mb-1 flex items-center justify-between text-xs">
        <span className={cn('font-semibold', cong.dat ? 'text-ok' : 'text-ink')}>{nhan}</span>
        <span className="tabular-nums text-muted">{cong.phanTram}%</span>
      </div>
      <div
        className="h-1.5 overflow-hidden rounded-full bg-line"
        role="progressbar"
        aria-label={nhan}
        aria-valuenow={cong.phanTram}
        aria-valuemin={0}
        aria-valuemax={100}
      >
        <div className={cn('h-full rounded-full', cong.dat ? 'bg-ok' : 'bg-warn')} style={{ width: `${cong.phanTram}%` }} />
      </div>
    </div>
  );
}
