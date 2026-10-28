import { useState } from 'react';
import { CheckCircle2 } from 'lucide-react';
import { Button, FormField, Pill } from '@/components/ui';
import { ApiError } from '@/lib/api';
import { useDoiSoatCa } from '../hooks/useQuayMutations';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import type { DongDoiSoat } from '../giamSat';
import { soGiaoDich } from '../giamSat';
import { TRANG_THAI_CA_KHOA } from '../types';
import { ChuYPill } from './ChuYPill';
import { SoGiaoDichBang } from './SoGiaoDichBang';

/* Nội dung ngăn kéo "chi tiết một ca" — phiếu đối soát ĐỌC-CHỈ của người giám
   sát, kèm toàn bộ giao dịch của ca.

   Cố ý giống hệt bố cục `DoiSoatCa.tsx` mà thu ngân nhìn thấy lúc đóng ca: hai
   bên đối chiếu cùng một tờ giấy thì mới cãi nhau được bằng số. Khác một điểm
   duy nhất — ở đây không có ô nhập, không đóng được ca của người khác. */

interface Props {
  dong: DongDoiSoat;
}

function Hang({ nhan, giaTri, manh }: { nhan: string; giaTri: string; manh?: boolean }) {
  return (
    <div className="flex items-baseline justify-between gap-2 py-1.5 text-sm">
      <span className="text-muted">{nhan}</span>
      <span className={cn('tabular-nums', manh ? 'font-bold text-ink' : 'text-ink')}>
        {giaTri}
      </span>
    </div>
  );
}

export function ChiTietCa({ dong: d }: Props) {
  const t = useT();
  const ca = d.ca;
  const so = soGiaoDich([ca]);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <Pill tone={ca.trangThai === 'dang-mo' ? 'warn' : 'ok'}>
          {t(TRANG_THAI_CA_KHOA[ca.trangThai])}
        </Pill>
        {d.chuY.map((khoa) => (
          <ChuYPill key={khoa} khoa={khoa} />
        ))}
      </div>

      <div className="text-sm text-muted">
        {ca.thuNganTen} · {ca.locationName ?? '—'}
        <br />
        {fmtDateTime(ca.moLuc)}
        {' → '}
        {ca.dongLuc ? fmtDateTime(ca.dongLuc) : t('quay.giamSat.chuaDong')}
        {' · '}
        {t('quay.giamSat.keoDai', { gio: d.soGio.toFixed(1) })}
      </div>

      <div className="divide-y divide-line">
        <Hang nhan={t('quay.tienDauCa')} giaTri={money(d.tomTat.tienDauCa)} />
        <Hang nhan={t('quay.tienMatBanDuoc')} giaTri={money(d.tomTat.tienMat)} />
        <Hang nhan={t('quay.chuyenKhoanKhongVaoKet')} giaTri={money(d.tomTat.chuyenKhoan)} />
        <Hang nhan={t('quay.theKhongVaoKet')} giaTri={money(d.tomTat.the)} />
        <Hang nhan={t('quay.tongDoanhThu')} giaTri={money(d.tomTat.tongDoanhThu)} manh />
        <Hang
          nhan={t('quay.soGiaoDich')}
          giaTri={
            d.tomTat.soGiaoDichHuy > 0
              ? t('quay.soGiaoDichCoHuy', {
                  so: d.tomTat.soGiaoDich,
                  soHuy: d.tomTat.soGiaoDichHuy,
                })
              : String(d.tomTat.soGiaoDich)
          }
        />
      </div>


      {ca.tongChuyenKhoan !== undefined ? (
        <div className="rounded-control border border-line p-3">
          <p className="text-xs font-semibold text-muted">{t('quay.tongHopCa.tieuDe')}</p>
          <Hang nhan={t('quay.tongHopCa.tienMat')} giaTri={money(ca.tongTienMat ?? 0)} />
          <Hang nhan={t('quay.tongHopCa.chuyenKhoan')} giaTri={money(ca.tongChuyenKhoan ?? 0)} />
          <Hang nhan={t('quay.tongHopCa.the')} giaTri={money(ca.tongThe ?? 0)} />
          <Hang
            nhan={t('quay.tongHopCa.tong')}
            giaTri={money((ca.tongTienMat ?? 0) + (ca.tongChuyenKhoan ?? 0) + (ca.tongThe ?? 0))}
            manh
          />
          <p className="mt-1 text-[11px] text-muted">{t('quay.tongHopCa.goiY')}</p>
        </div>
      ) : null}

      <div className="space-y-1 rounded-control bg-brand-tint p-3">
        <Hang nhan={t('quay.tienMatPhaiCoTrongKet')} giaTri={money(d.tomTat.tienMatKyVong)} manh />
        <Hang
          nhan={t('quay.tienMatDemDuoc')}
          giaTri={d.tienDem === null ? t('quay.giamSat.chuaDem') : money(d.tienDem)}
        />
        {d.lech === null ? null : (
          <div
            className={cn(
              'mt-1 rounded-control px-3 py-2 text-sm font-semibold',
              d.cap === 'khop'
                ? 'bg-pill-ok-bg text-pill-ok-fg'
                : d.cap === 'nang'
                  ? 'bg-pill-bad-bg text-pill-bad-fg'
                  : 'bg-pill-warn-bg text-pill-warn-fg',
            )}
          >
            {d.lech === 0
              ? t('quay.khopKet')
              : t(d.lech > 0 ? 'quay.thua' : 'quay.thieu', {
                  soTien: money(Math.abs(d.lech)),
                })}
          </div>
        )}
      </div>

      <div>
        <div className="text-xs uppercase tracking-wide text-muted">{t('chung.ghiChu')}</div>
        {/* Ghi chú do thu ngân gõ — hiện nguyên văn. Trống mà ca lại lệch thì
            chính là dấu hiệu "lệch không ai giải thích" ở trên. */}
        <p className="mt-1 text-sm text-ink">
          {ca.ghiChuDongCa?.trim() || <span className="text-muted">—</span>}
        </p>
      </div>

      <DoiSoatKhoi dong={d} />

      <div>
        <h3 className="mb-2 text-sm font-bold text-ink">
          {t('quay.giamSat.soGiaoDichCuaCa', { so: so.length })}
        </h3>
        {so.length === 0 ? (
          <p className="text-sm text-muted">{t('quay.chuaCoGiaoDich')}</p>
        ) : (
          <div className="overflow-x-auto">
            <SoGiaoDichBang dong={so} anCotCa />
          </div>
        )}
      </div>
    </div>
  );
}

/* PAY-15 (AC-036): ca đã chốt → người thứ hai đối soát. Người thu không tự đối soát ca của mình —
   backend chặn (SELF_RECONCILE_NOT_ALLOWED), màn này ẩn nút cho đỡ bấm nhầm. Két lệch thì bắt buộc
   nhận xét. Chốt ngày đòi mọi ca đã đối soát. */
function DoiSoatKhoi({ dong: d }: Props) {
  const t = useT();
  const ca = d.ca;
  const doiSoat = useDoiSoatCa();
  const [ghiChu, setGhiChu] = useState('');
  if (ca.trangThai !== 'da-dong') return null;

  if (ca.doiSoatLuc) {
    return (
      <div className="rounded-control bg-pill-ok-bg px-3 py-2 text-sm text-pill-ok-fg">
        {t('quay.doiSoat.daDoiSoat', { nguoi: ca.nguoiDoiSoatTen ?? '—', luc: fmtDateTime(ca.doiSoatLuc) })}
        {ca.ghiChuDoiSoat ? <span className="block text-xs">{ca.ghiChuDoiSoat}</span> : null}
      </div>
    );
  }
  if (ca.cuaToi) {
    return <p className="rounded-control bg-bg px-3 py-2 text-xs text-muted">{t('quay.doiSoat.khongTuDoiSoat')}</p>;
  }
  const lech = d.lech !== null && d.lech !== 0;
  const loi = doiSoat.error instanceof ApiError ? doiSoat.error.fieldErrors.ghiChu : undefined;
  return (
    <div className="space-y-2 rounded-control border border-line p-3">
      <p className="text-sm font-semibold text-ink">{t('quay.doiSoat.tieuDe')}</p>
      <FormField label={t('quay.doiSoat.nhanXet')} htmlFor={`doi-soat-${ca.id}`} error={loi} required={lech}
        hint={lech ? t('quay.doiSoat.lechBatBuoc') : undefined}>
        <textarea id={`doi-soat-${ca.id}`} className="field min-h-16" value={ghiChu}
          onChange={(e) => setGhiChu(e.target.value)} />
      </FormField>
      <div className="flex justify-end">
        <Button size="sm" disabled={doiSoat.isPending || (lech && ghiChu.trim() === '')}
          onClick={() => doiSoat.mutate({ caId: ca.id, ghiChu: ghiChu.trim() || undefined })}>
          <CheckCircle2 className="h-4 w-4" />
          {t('quay.doiSoat.xacNhan')}
        </Button>
      </div>
    </div>
  );
}
