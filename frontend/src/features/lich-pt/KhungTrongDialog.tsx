'use client';

import { useMemo, useState } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, HopThoai, QueryState, NgayInput } from '@/components/ui';
import { addDays, fmtDate, toIsoDate } from '@/lib/format';
import { gio } from './chung';
import { useKhungTrong } from './hooks';
import type { DanhMucPt, KhungTrong } from './types';

/* Tìm khung giờ trống (SRS PTB-01: PT, khoảng ngày, thời lượng → các khung giờ trống).

   Backend (/api/v1/lich-pt/khung-trong) lấy ca làm của HLV ở CLB (Xếp ca / Lịch làm của tôi), cắt
   theo giờ hoạt động CLB, trừ buổi tập khác, hẹn tư vấn, nghỉ phép, lịch chặn và giờ đã qua. Ngày
   HLV chưa có ca không tính khung (vẫn đặt tay được trên lịch). Bấm một khung để mở hộp thoại đặt
   lịch với HLV và giờ điền sẵn. */

const THOI_LUONG = [30, 45, 60, 90, 120] as const;
const SO_NGAY = 7;

export function KhungTrongDialog({
  danhMuc,
  locationId,
  hlvMacDinh,
  tuNgayMacDinh,
  datDuoc,
  onChon,
  onClose,
}: {
  danhMuc?: DanhMucPt;
  /** CLB theo bộ chọn trên đầu trang; undefined = "Tất cả CLB" → cho chọn trong hộp thoại. */
  locationId?: string;
  hlvMacDinh?: string;
  tuNgayMacDinh: Date;
  datDuoc: boolean;
  onChon: (k: KhungTrong) => void;
  onClose: () => void;
}) {
  const t = useT();
  const dsClb = danhMuc?.clb ?? [];
  const [clb, setClb] = useState(locationId ?? dsClb[0]?.id ?? '');
  const [hlv, setHlv] = useState(hlvMacDinh ?? '');
  const [tu, setTu] = useState(toIsoDate(tuNgayMacDinh));
  const [thoiLuong, setThoiLuong] = useState(60);
  const clbId = locationId ?? clb;
  const den = toIsoDate(addDays(new Date(`${tu}T00:00:00`), SO_NGAY - 1));
  const q = useKhungTrong({ locationId: clbId, hlvId: hlv || undefined, tuNgay: tu, denNgay: den, thoiLuong }, Boolean(clbId && tu));
  const dsHlv = (danhMuc?.hlv ?? []).filter((h) => !clbId || h.locationIds.includes(clbId));
  const tenHlv = useMemo(() => new Map((danhMuc?.hlv ?? []).map((h) => [h.id, h.hoTen])), [danhMuc]);

  const theoNgay = useMemo(() => {
    const m = new Map<string, KhungTrong[]>();
    for (const k of q.data?.khung ?? []) m.set(k.ngay, [...(m.get(k.ngay) ?? []), k]);
    /* Backend trả theo từng HLV; gộp mọi HLV thì xếp lại theo ngày rồi giờ. */
    return [...m.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([ngay, ds]) => [ngay, [...ds].sort((x, y) => x.batDau.localeCompare(y.batDau))] as const);
  }, [q.data]);
  const chuaCa = q.data?.chuaXepCa ?? [];

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('lichPt.khung.tieuDe')} description={t('lichPt.khung.moTa')} size="lg">
      <div className="space-y-3">
        <div className="flex flex-wrap items-end gap-2">
          {!locationId ? (
            <label className="text-xs text-muted">
              {t('xepCa.clb')}
              <select className="field mt-1 h-9 py-1.5 text-sm" value={clb} onChange={(e) => setClb(e.target.value)}>
                {dsClb.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.ten}
                  </option>
                ))}
              </select>
            </label>
          ) : null}
          <label className="text-xs text-muted">
            {t('lichPt.khung.hlv')}
            <select className="field mt-1 h-9 py-1.5 text-sm" value={hlv} onChange={(e) => setHlv(e.target.value)}>
              <option value="">{t('lichPt.khung.moiHlv')}</option>
              {dsHlv.map((h) => (
                <option key={h.id} value={h.id}>
                  {h.hoTen}
                </option>
              ))}
            </select>
          </label>
          <label className="text-xs text-muted">
            {t('lichPt.khung.tuNgay')}
            <NgayInput className="field mt-1 h-9 py-1.5 text-sm" value={tu} onChange={(e) => e.target.value && setTu(e.target.value)} />
          </label>
          <label className="text-xs text-muted">
            {t('lichPt.khung.thoiLuong')}
            <select className="field mt-1 h-9 py-1.5 text-sm" value={thoiLuong} onChange={(e) => setThoiLuong(Number(e.target.value))}>
              {THOI_LUONG.map((p) => (
                <option key={p} value={p}>
                  {t('lichPt.phut', { so: p })}
                </option>
              ))}
            </select>
          </label>
          <span className="pb-2 text-xs text-muted">
            {fmtDate(tu)} – {fmtDate(den)}
          </span>
        </div>

        <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
          {q.data ? (
            q.data.khung.length === 0 ? (
              <p className="rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">{t('lichPt.khung.khongCo')}</p>
            ) : (
              <div className="max-h-[50vh] space-y-3 overflow-y-auto pr-1">
                {theoNgay.map(([ngay, ds]) => (
                  <div key={ngay}>
                    <p className="mb-1 text-xs font-semibold text-ink">{fmtDate(ngay)}</p>
                    <div className="flex flex-wrap gap-1.5">
                      {ds.map((k) => (
                        <button
                          key={`${k.hlvId}-${k.batDau}`}
                          type="button"
                          disabled={!datDuoc}
                          onClick={() => onChon(k)}
                          className="rounded-control border border-line bg-pill-ok-bg px-2 py-1 text-xs text-pill-ok-fg enabled:hover:ring-1 enabled:hover:ring-ok disabled:cursor-default"
                          title={datDuoc ? t('lichPt.khung.bamDeDat') : undefined}
                        >
                          <span className="font-semibold tabular-nums">
                            {gio(k.batDau)}–{gio(k.ketThuc)}
                          </span>
                          {hlv ? null : <span className="ml-1">· {k.hlvTen}</span>}
                        </button>
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            )
          ) : null}
        </QueryState>

        {chuaCa.length > 0 ? (
          <p className="text-xs text-muted">
            {t('lichPt.khung.chuaXepCa', { so: chuaCa.length })}{' '}
            {chuaCa
              .slice(0, 6)
              .map((c) => `${tenHlv.get(c.hlvId) ?? c.hlvId} ${fmtDate(c.ngay)}`)
              .join(', ')}
            {chuaCa.length > 6 ? '…' : ''}
          </p>
        ) : null}
        <div className="flex justify-end">
          <Button variant="ghost" onClick={onClose}>
            {t('lichPt.dong')}
          </Button>
        </div>
      </div>
    </HopThoai>
  );
}
