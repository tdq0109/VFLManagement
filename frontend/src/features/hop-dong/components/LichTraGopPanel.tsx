'use client';

import { useState } from 'react';
import { CalendarClock, Plus, Trash2 } from 'lucide-react';
import { Button, MoneyInput, NgayInput, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { nguongPhatHanh, tienDaThu, tinhTongHopDong } from '../hop-dong';
import { useLuuLichTraGop } from '../hooks/useHopDongMutations';
import type { HopDong, KyTraGop, KyTraGopNhap } from '../types';

/* 03/11 — đặt cọc / trả góp. Hợp đồng đạt "% thu tối thiểu" của gói (màn Sản phẩm) là phát hành, ký, kích
   hoạt được; phần còn lại chia kỳ ở đây. Tiền thu thuần trả dần từ kỳ 1 (backend tính tình trạng). Quá hạn
   chỉ cảnh báo: check-in vẫn cho vào kèm cảnh báo, Sale phụ trách nhận thông báo. */

const TONE: Record<KyTraGop['trangThai'], 'ok' | 'warn' | 'bad' | 'default'> = {
  'da-tra': 'ok',
  'mot-phan': 'warn',
  'chua-den-han': 'default',
  'den-han': 'warn',
  'qua-han': 'bad',
};

/** Cộng tháng kiểu lịch (31/01 + 1 tháng = 28/02), giá trị yyyy-MM-dd. */
function congThang(iso: string, n: number): string {
  const [y = 1970, m = 1, d = 1] = iso.split('-').map(Number);
  const dau = new Date(y, m - 1 + n, 1);
  const cuoi = new Date(dau.getFullYear(), dau.getMonth() + 1, 0).getDate();
  return toIsoDate(new Date(dau.getFullYear(), dau.getMonth(), Math.min(d, cuoi)));
}

export function LichTraGopPanel({ hopDong, duocSua }: { hopDong: HopDong; duocSua: boolean }) {
  const t = useT();
  const lich = hopDong.lichTraGop ?? [];
  const tong = tinhTongHopDong(hopDong.dong).tong;
  const nguong = nguongPhatHanh(hopDong);
  /* S-15: how much is still missing before the contract can be issued, signed and activated. */
  const conThieu = Math.max(0, nguong - tienDaThu(hopDong));
  const [dangSua, setDangSua] = useState(false);

  if (tong <= 0) return null;
  const coDatCoc = nguong < tong;
  if (!dangSua && lich.length === 0 && !coDatCoc && !duocSua) return null;

  return (
    <section className="space-y-2 rounded-card border border-line p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-sm font-bold text-ink">
          <CalendarClock className="h-4 w-4 text-brand" aria-hidden />
          {t('hopDong.traGop.tieuDe')}
        </h3>
        {duocSua && !dangSua ? (
          <Button size="sm" variant="ghost" onClick={() => setDangSua(true)}>
            {lich.length > 0 ? t('hopDong.traGop.sua') : t('hopDong.traGop.lap')}
          </Button>
        ) : null}
      </div>
      <p className="text-xs text-muted">
        {coDatCoc
          ? t('hopDong.traGop.nguong', { tien: money(nguong), phanTram: Math.round((nguong / tong) * 100) })
          : t('hopDong.traGop.nguongDu')}
      </p>
      {coDatCoc ? (
        <p className={cn('text-sm font-semibold', conThieu > 0 ? 'text-warn' : 'text-ok')}>
          {conThieu > 0
            ? t('hopDong.traGop.conThieu', { tien: money(conThieu) })
            : t('hopDong.traGop.daDatNguong')}
        </p>
      ) : null}

      {dangSua ? (
        <SuaLich hopDong={hopDong} tong={tong} nguong={nguong} onXong={() => setDangSua(false)} />
      ) : lich.length === 0 ? (
        <p className="text-sm text-muted">{t('hopDong.traGop.chuaChia')}</p>
      ) : (
        <ul className="divide-y divide-line text-sm">
          {lich.map((k) => (
            <li key={k.id} className="flex flex-wrap items-center justify-between gap-2 py-1.5">
              <span className="text-ink">
                {t('hopDong.traGop.ky', { so: k.soThuTu })} · {fmtDate(k.hanTra)}
                {k.loai === 'deposit' ? <span className="text-muted"> · {t('hopDong.traGop.datCoc')}</span> : null}
              </span>
              <span className="flex items-center gap-2">
                <span className="tabular-nums text-ink">
                  {k.daTra > 0 && k.daTra < k.soTien ? `${money(k.daTra)} / ` : ''}
                  {money(k.soTien)}
                </span>
                <Pill tone={TONE[k.trangThai]}>{t(`hopDong.traGop.trangThai.${k.trangThai}`)}</Pill>
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function SuaLich({
  hopDong,
  tong,
  nguong,
  onXong,
}: {
  hopDong: HopDong;
  tong: number;
  nguong: number;
  onXong: () => void;
}) {
  const t = useT();
  const luu = useLuuLichTraGop();
  const homNay = toIsoDate(new Date());
  const daThu = tienDaThu(hopDong);
  const [ky, setKy] = useState<KyTraGopNhap[]>(() =>
    (hopDong.lichTraGop ?? []).map((k) => ({ hanTra: k.hanTra, soTien: k.soTien })),
  );
  /* Chia nhanh: đặt cọc (mặc định = đã thu, hoặc mức tối thiểu) + N kỳ đều nhau, mỗi kỳ cách 1 tháng. */
  const [coc, setCoc] = useState<number>(Math.max(daThu, nguong < tong ? nguong : 0));
  const [soKy, setSoKy] = useState(2);
  const [batDau, setBatDau] = useState(congThang(homNay, 1));

  function chia() {
    const datCoc = Math.min(Math.max(0, coc), tong);
    const con = tong - datCoc;
    const n = Math.max(1, Math.min(24, soKy));
    const moiKy = Math.floor(con / n / 1000) * 1000;
    const ra: KyTraGopNhap[] = datCoc > 0 ? [{ hanTra: homNay, soTien: datCoc }] : [];
    for (let i = 0; i < n; i++) {
      const tien = i === n - 1 ? con - moiKy * (n - 1) : moiKy;
      if (tien > 0) ra.push({ hanTra: congThang(batDau, i), soTien: tien });
    }
    setKy(ra);
  }

  const cong = ky.reduce((s, k) => s + (k.soTien || 0), 0);
  const lech = tong - cong;
  const loi = luu.error instanceof ApiError ? Object.values(luu.error.fieldErrors) : [];

  return (
    <div className="space-y-3">
      <div className="grid grid-cols-1 gap-2 rounded-control bg-brand-tint p-2 sm:grid-cols-4 sm:items-end">
        <label className="text-xs text-muted">
          {t('hopDong.traGop.tienCoc')}
          <MoneyInput className="field mt-0.5" value={coc} onValueChange={setCoc} />
        </label>
        <label className="text-xs text-muted">
          {t('hopDong.traGop.soKy')}
          <input
            className="field mt-0.5"
            type="number"
            min={1}
            max={24}
            value={soKy}
            onChange={(e) => setSoKy(Number(e.target.value) || 1)}
          />
        </label>
        <label className="text-xs text-muted">
          {t('hopDong.traGop.kyDauTien')}
          <NgayInput className="field mt-0.5" value={batDau} onChange={(e) => setBatDau(e.target.value)} />
        </label>
        <Button size="sm" variant="ghost" onClick={chia}>
          {t('hopDong.traGop.chiaDeu')}
        </Button>
      </div>

      {ky.length > 0 ? (
        <ul className="space-y-1.5">
          {ky.map((k, i) => (
            <li key={i} className="flex flex-wrap items-center gap-2">
              <span className="w-14 text-xs font-semibold text-muted">{t('hopDong.traGop.ky', { so: i + 1 })}</span>
              <NgayInput
                className="field w-40"
                aria-label={t('hopDong.traGop.hanTra')}
                value={k.hanTra}
                onChange={(e) => setKy((ds) => ds.map((x, j) => (j === i ? { ...x, hanTra: e.target.value } : x)))}
              />
              <MoneyInput
                className="field w-40"
                aria-label={t('hopDong.traGop.soTien')}
                value={k.soTien}
                onValueChange={(v) => setKy((ds) => ds.map((x, j) => (j === i ? { ...x, soTien: v } : x)))}
              />
              <Button variant="ghost" size="icon"
                className="border-0 text-muted hover:bg-pill-bad-bg hover:text-pill-bad-fg"
                aria-label={t('hopDong.traGop.boKy', { so: i + 1 })}
                onClick={() => setKy((ds) => ds.filter((_, j) => j !== i))}
              >
                <Trash2 className="h-4 w-4" />
              </Button>
            </li>
          ))}
        </ul>
      ) : (
        <p className="text-xs text-muted">{t('hopDong.traGop.goiYChia')}</p>
      )}

      <div className="flex flex-wrap items-center justify-between gap-2">
        <Button
          size="sm"
          variant="ghost"
          onClick={() =>
            setKy((ds) => [
              ...ds,
              { hanTra: congThang(ds.at(-1)?.hanTra ?? homNay, ds.length > 0 ? 1 : 0), soTien: Math.max(0, lech) },
            ])
          }
        >
          <Plus className="h-4 w-4" />
          {t('hopDong.traGop.themKy')}
        </Button>
        <span className={cn('text-xs', lech === 0 ? 'text-muted' : 'font-semibold text-bad')}>
          {t('hopDong.traGop.tongKy', { cong: money(cong), tong: money(tong) })}
          {lech !== 0 ? ` · ${t('hopDong.traGop.lech', { tien: money(Math.abs(lech)) })}` : ''}
        </span>
      </div>

      {loi.length > 0 ? (
        <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{loi.join(' ')}</p>
      ) : null}

      <div className="flex justify-end gap-2">
        <Button variant="ghost" size="sm" onClick={onXong}>
          {t('action.huy')}
        </Button>
        {(hopDong.lichTraGop ?? []).length > 0 ? (
          <Button
            variant="ghost"
            size="sm"
            disabled={luu.isPending}
            onClick={() => luu.mutate({ id: hopDong.id, ky: [] }, { onSuccess: onXong })}
          >
            {t('hopDong.traGop.boLich')}
          </Button>
        ) : null}
        <Button
          size="sm"
          disabled={luu.isPending || ky.length === 0 || lech !== 0 || ky.some((k) => !k.hanTra || k.soTien <= 0)}
          onClick={() => luu.mutate({ id: hopDong.id, ky }, { onSuccess: onXong })}
        >
          {t('hopDong.traGop.luu')}
        </Button>
      </div>
    </div>
  );
}
