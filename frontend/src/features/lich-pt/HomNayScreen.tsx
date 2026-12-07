'use client';

import { useMemo, useState } from 'react';
import { BadgeCheck, CheckCircle2, Plus, ScanFace, UserCheck } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, QueryState, Table, Td, Th, NgayInput } from '@/components/ui';
import { toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { BuoiDrawer, CauHinhNut, DatLichDialog, LichPtDau, TrangThaiPill, gio, type DatLichMacDinh, type FormBuoi } from './chung';
import { loiCua, useDanhMucPt, useHoanThanhPt, useLichPt, useXacNhanPt } from './hooks';
import type { BuoiPt, TrangThaiBuoi } from './types';
import { CanhBaoTapThu } from './TapThuHoiVienScreen';
import { FaceCheckInDialog } from './FaceCheckInDialog';

/* (33–36) Buổi PT trong ngày — quầy lễ tân và HLV.

   Xác nhận, Check-in và Hoàn thành bấm ngay trên dòng; Vắng, đổi lịch, huỷ, override mở ngăn chi
   tiết (cần ghi chú / lý do). Nút nào hiện do backend quyết theo luật thời gian (ân hạn, hạn đổi
   lịch…). Hoàn thành chỉ sau check-in; hoàn thành và vắng tự trừ buổi theo luật của gói. */

type Loc = 'tat-ca' | 'cho' | 'dang-tap' | 'xong' | 'vang' | 'huy';
const LOC: readonly Loc[] = ['tat-ca', 'cho', 'dang-tap', 'xong', 'vang', 'huy'];
const LOC_TT: Record<Exclude<Loc, 'tat-ca'>, TrangThaiBuoi[]> = {
  cho: ['pending', 'confirmed'],
  'dang-tap': ['checked_in'],
  xong: ['completed'],
  vang: ['no_show'],
  huy: ['cancelled'],
};

export function HomNayScreen() {
  const t = useT();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const dm = useDanhMucPt(locationId);
  const [ngay, setNgay] = useState(() => toIsoDate(new Date()));
  const [loc, setLoc] = useState<Loc>('tat-ca');
  const [chiCuaToi, setChiCuaToi] = useState<boolean | null>(null);
  const [activeId, setActiveId] = useState<string | null>(null);
  const [activeForm, setActiveForm] = useState<FormBuoi>(null);
  const [dat, setDat] = useState<DatLichMacDinh | null>(null);

  const toi = dm.data?.quyen.toiLaHlvId;
  const laHlv = Boolean(toi && dm.data?.hlv.some((h) => h.id === toi));
  const cuaToi = chiCuaToi ?? (laHlv && !dm.data?.quyen.datLich);
  const q = useLichPt({ tuNgay: ngay, denNgay: ngay, locationId, hlvId: cuaToi && toi ? toi : undefined });
  const ds = useMemo(() => q.data?.buoi ?? [], [q.data]);
  const dem = useMemo(() => {
    const out: Record<Loc, number> = { 'tat-ca': ds.length, cho: 0, 'dang-tap': 0, xong: 0, vang: 0, huy: 0 };
    for (const b of ds) {
      for (const k of LOC.slice(1) as Exclude<Loc, 'tat-ca'>[]) if (LOC_TT[k].includes(b.trangThai)) out[k]++;
    }
    return out;
  }, [ds]);
  const hien = loc === 'tat-ca' ? ds : ds.filter((b) => LOC_TT[loc].includes(b.trangThai));
  const active = ds.find((b) => b.id === activeId) ?? null;

  return (
    <div className="space-y-4">
      <LichPtDau
        tieuDe={t('lichPt.homNay.tieuDe')}
        moTa={t('lichPt.homNay.moTa')}
        phai={
          <>
            <NgayInput className="field h-9 w-auto py-1.5 text-sm" aria-label={t('lichPt.chonNgay')} value={ngay} onChange={(e) => e.target.value && setNgay(e.target.value)} />
            {laHlv ? (
              <label className="inline-flex items-center gap-2 text-sm text-ink">
                <input type="checkbox" checked={cuaToi} onChange={(e) => setChiCuaToi(e.target.checked)} />
                {t('lichPt.chiCuaToi')}
              </label>
            ) : null}
            <CauHinhNut danhMuc={dm.data} locationId={locationId} />
            {dm.data?.quyen.datLich ? (
              <Button size="sm" onClick={() => setDat({})}>
                <Plus className="h-4 w-4" aria-hidden />
                {t('lichPt.dat.nut')}
              </Button>
            ) : null}
          </>
        }
      />

      {/* 31/10 — cảnh báo hội viên chưa dùng buổi tập thử miễn phí F0 / FA chu kỳ này. */}
      <CanhBaoTapThu locationId={locationId} />

      <div className="grid grid-cols-3 gap-2 lg:grid-cols-6">
        {LOC.map((k) => (
          <button
            key={k}
            type="button"
            aria-pressed={loc === k}
            onClick={() => setLoc(k)}
            className={cn(
              'flex flex-col gap-0.5 rounded-card border bg-surface px-3 py-2.5 text-left',
              loc === k ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/40',
            )}
          >
            <span className={cn('text-xl font-bold tabular-nums', k === 'vang' && dem[k] ? 'text-bad' : k === 'xong' && dem[k] ? 'text-ok' : 'text-ink')}>
              {q.data ? dem[k] : '…'}
            </span>
            <span className="text-sm font-semibold text-ink">{t(`lichPt.loc.${k}`)}</span>
          </button>
        ))}
      </div>

      <Card className="p-0">
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={hien.length === 0}
          emptyText={t('lichPt.homNay.trong')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('lichPt.cot.gio')}</Th>
                <Th tieuDeThe>{t('lichPt.cot.khach')}</Th>
                <Th>{t('lichPt.cot.goi')}</Th>
                <Th>{t('lichPt.hlv')}</Th>
                {!locationId ? <Th>{t('lichPt.cot.clb')}</Th> : null}
                <Th>{t('lichPt.cot.trangThai')}</Th>
                <Th align="right">{t('lichPt.cot.thaoTac')}</Th>
              </tr>
            </thead>
            <tbody>
              {hien.map((b) => (
                <tr key={b.id} className={cn('hover:bg-brand-tint', b.trangThai === 'cancelled' && 'opacity-60')}>
                  <Td className="whitespace-nowrap font-semibold tabular-nums">
                    {gio(b.batDau)}–{gio(b.ketThuc)}
                  </Td>
                  <Td>
                    <button
                      type="button"
                      className="text-left"
                      onClick={() => {
                        setActiveForm(null);
                        setActiveId(b.id);
                      }}
                    >
                      <div className="font-medium text-ink hover:text-brand">{b.khachTen}</div>
                      <div className="text-xs tabular-nums text-muted">{b.soDienThoai ?? b.maKhach ?? ''}</div>
                    </button>
                  </Td>
                  <Td className="text-sm">
                    {b.laTapThu ? (
                      <span className="text-alt">
                        {b.loaiBuoi === 'fa' ? 'FA' : 'F0'} · {t(b.doiTuongThu === 'hoi-vien' ? 'lichPt.tapThuHv.dt.hoi-vien' : 'lichPt.tapThu')}
                      </span>
                    ) : (
                      <>
                        <div className="whitespace-nowrap">{b.maGoi}</div>
                        {b.conLai !== undefined ? (
                          <div className="text-xs text-muted">{t('lichPt.conBuoi', { so: b.conLai })}</div>
                        ) : null}
                      </>
                    )}
                  </Td>
                  <Td className="whitespace-nowrap text-sm">{b.hlvTen ?? '—'}</Td>
                  {!locationId ? <Td className="whitespace-nowrap text-sm">{b.locationTen}</Td> : null}
                  <Td>
                    <TrangThaiPill b={b} />
                    {b.customerConfirmedAt ? (
                      <div className="mt-0.5 whitespace-nowrap text-xs text-muted">{t('lichPt.ratings.confirmedShort')}</div>
                    ) : null}
                  </Td>
                  <Td align="right">
                    <NutNhanh
                      b={b}
                      onMo={(form) => {
                        setActiveForm(form ?? null);
                        setActiveId(b.id);
                      }}
                    />
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      <BuoiDrawer key={active?.id} b={active} danhMuc={dm.data} formDau={activeForm} onClose={() => setActiveId(null)} />
      {dat ? <DatLichDialog danhMuc={dm.data} locationId={locationId} macDinh={dat} onClose={() => setDat(null)} /> : null}
    </div>
  );
}

/** Xác nhận / Hoàn thành một chạm; Check-in mở ngăn chi tiết để nhập lý do (sổ lỗi #8); còn lại mở ngăn chi tiết. */
function NutNhanh({ b, onMo }: { b: BuoiPt; onMo: (form?: FormBuoi) => void }) {
  const t = useT();
  const [faceOpen, setFaceOpen] = useState(false);
  const xong = useHoanThanhPt();
  const xacNhan = useXacNhanPt();
  const loi = loiCua(xacNhan.error ?? xong.error, t);
  return (
    <div className="flex flex-col items-end gap-1">
      <div className="flex items-center justify-end gap-1">
        {b.thaoTac.includes('xac-nhan') ? (
          <Button size="sm" variant="subtle" disabled={xacNhan.isPending} onClick={() => xacNhan.mutate(b.id)}>
            <BadgeCheck className="h-3.5 w-3.5" aria-hidden />
            {t('lichPt.tt.xac-nhan')}
          </Button>
        ) : null}
        {b.thaoTac.includes('check-in') ? (
          <Button size="sm" onClick={() => onMo('check-in')}>
            <UserCheck className="h-3.5 w-3.5" aria-hidden />
            {t('lichPt.tt.check-in')}
          </Button>
        ) : null}
        {b.thaoTac.includes('check-in') ? (
          <Button size="sm" variant="subtle" onClick={() => setFaceOpen(true)}>
            <ScanFace className="h-3.5 w-3.5" aria-hidden />
            {t('lichPt.tt.check-in-face')}
          </Button>
        ) : null}
        {b.thaoTac.includes('hoan-thanh') && b.trangThai === 'checked_in' ? (
          <Button size="sm" disabled={xong.isPending} onClick={() => xong.mutate({ id: b.id })}>
            <CheckCircle2 className="h-3.5 w-3.5" aria-hidden />
            {t('lichPt.tt.hoan-thanh')}
          </Button>
        ) : b.trangThai === 'checked_in' ? (
          /* Phản hồi 30/10: buổi chưa hết giờ thì chưa ghi Hoàn thành được — nói giờ mở. */
          <span className="text-xs text-muted">{t('lichPt.goiY.hoanThanhLuc', { gio: gio(b.ketThuc) })}</span>
        ) : null}
        <Button size="sm" variant="ghost" onClick={() => onMo()}>
          {t('lichPt.chiTiet')}
        </Button>
      </div>
      {loi ? <span className="max-w-64 text-right text-xs text-bad">{loi}</span> : null}
      {faceOpen ? <FaceCheckInDialog b={b} onClose={() => setFaceOpen(false)} /> : null}
    </div>
  );
}
