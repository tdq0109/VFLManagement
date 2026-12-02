'use client';

import { useId, useState } from 'react';
import { Check, CheckCircle2, X } from 'lucide-react';
import { Button, Card, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { useChoDuyet } from '../../hooks/useNhanSu';
import { useQuyetDinhDon } from '../../hooks/useNhanSuMutations';
import type { DonNghi } from '../../nhanSuTypes';
import { KhoangNgay, loiTruong, NguoiO, QuyTac } from './phan';

/* Chờ duyệt — việc cần làm ngay nên đứng đầu khu.

   Chia hai nhóm: OFF tuần (nhiều, ngắn, duyệt nhanh) và Nghỉ phép (ít, cần đọc
   lý do). Mỗi dòng tự giữ mutation của mình để trạng thái "đang xử lý" và lỗi
   gắn đúng dòng. Từ chối mở ô lý do ngay trong dòng (backend bắt buộc lý do) —
   không dùng window.prompt. Danh sách backend trả đã chỉ gồm đơn người xem
   duyệt được; vẫn lọc theo cờ duyetDuoc cho chắc. */

export function ChoDuyetMuc() {
  const t = useT();
  const q = useChoDuyet();
  const ds = (q.data ?? []).filter((d) => d.duyetDuoc);
  const off = ds.filter((d) => d.loai === 'weekly_off');
  const phep = ds.filter((d) => d.loai !== 'weekly_off');

  return (
    <div className="space-y-3">
      <QuyTac>{t('nhanSu.nghi.choDuyet.quyTac')}</QuyTac>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => q.refetch()}>
        {ds.length === 0 ? (
          <Card className="flex items-center gap-2 text-sm text-muted">
            <CheckCircle2 className="h-4 w-4 text-ok" aria-hidden />
            {t('nhanSu.nghi.choDuyet.trong')}
          </Card>
        ) : (
          <div className="space-y-4">
            <NhomDon tieuDe={t('nhanSu.loaiNghi.weekly_off')} ds={off} />
            <NhomDon tieuDe={t('nhanSu.nghi.choDuyet.nhomPhep')} ds={phep} />
          </div>
        )}
      </QueryState>
    </div>
  );
}

function NhomDon({ tieuDe, ds }: { tieuDe: string; ds: DonNghi[] }) {
  const headingId = useId();
  if (ds.length === 0) return null;
  return (
    <section aria-labelledby={headingId}>
      <h3 id={headingId} className="mb-1.5 flex items-center gap-2 text-sm font-semibold text-ink">
        {tieuDe}
        <span className="rounded-full bg-line px-1.5 text-2xs font-bold tabular-nums">{ds.length}</span>
      </h3>
      <Card className="divide-y divide-line p-0">
        {ds.map((d) => (
          <DongChoDuyet key={d.id} don={d} />
        ))}
      </Card>
    </section>
  );
}

function DongChoDuyet({ don }: { don: DonNghi }) {
  const t = useT();
  const quyetDinh = useQuyetDinhDon();
  const [moTuChoi, setMoTuChoi] = useState(false);
  const [lyDo, setLyDo] = useState('');
  const [thieuLyDo, setThieuLyDo] = useState(false);
  const oLyDoId = useId();
  const loiLyDo = thieuLyDo ? t('nhanSu.nghi.choDuyet.canLyDo') : loiTruong(quyetDinh.error, 'ghiChu');

  const duyet = () => quyetDinh.mutate({ id: don.id, input: { quyetDinh: 'duyet' } });
  const tuChoi = () => {
    const ghiChu = lyDo.trim();
    if (!ghiChu) {
      setThieuLyDo(true);
      return;
    }
    quyetDinh.mutate({ id: don.id, input: { quyetDinh: 'tu-choi', ghiChu } });
  };

  return (
    <div className="space-y-2 px-4 py-3">
      <div className="flex flex-wrap items-start gap-x-4 gap-y-2">
        <div className="w-full min-w-0 sm:w-56">
          <NguoiO nguoi={don.nhanVien} />
        </div>
        <div className="min-w-0 flex-1 space-y-0.5 text-sm">
          <div className="flex flex-wrap items-center gap-2">
            {don.loai !== 'weekly_off' ? <Pill tone={don.coLuong ? 'ok' : 'default'}>{t(`nhanSu.loaiNghi.${don.loai}`)}</Pill> : null}
            <KhoangNgay tu={don.tuNgay} den={don.denNgay} so={don.soNgay} coThu dayPart={don.dayPart} />
          </div>
          {don.lyDo ? <p className="break-words text-ink">{don.lyDo}</p> : null}
          <p className="text-xs text-muted">
            {don.nguoiTao
              ? t('nhanSu.nghi.choDuyet.guiBoi', { ten: don.nguoiTao, luc: fmtDateTime(don.taoLuc) })
              : t('nhanSu.nghi.choDuyet.guiLuc', { luc: fmtDateTime(don.taoLuc) })}
          </p>
        </div>
        {!moTuChoi ? (
          <div className="flex shrink-0 gap-2">
            <Button size="sm" onClick={duyet} disabled={quyetDinh.isPending}>
              <Check className="h-3.5 w-3.5" aria-hidden />
              {t('nhanSu.nghi.choDuyet.duyet')}
            </Button>
            <Button size="sm" variant="ghost" onClick={() => setMoTuChoi(true)} disabled={quyetDinh.isPending}>
              <X className="h-3.5 w-3.5" aria-hidden />
              {t('nhanSu.nghi.choDuyet.tuChoi')}
            </Button>
          </div>
        ) : null}
      </div>

      {moTuChoi ? (
        <div className="space-y-1.5 rounded-control border border-line bg-bg p-3 sm:ml-60">
          <label htmlFor={oLyDoId} className="text-xs font-medium text-ink">
            {t('nhanSu.nghi.choDuyet.lyDoTuChoi')}
            <span className="text-bad"> *</span>
          </label>
          <textarea
            id={oLyDoId}
            className="field min-h-[64px] text-sm"
            maxLength={500}
            value={lyDo}
            autoFocus
            aria-invalid={loiLyDo ? true : undefined}
            onChange={(e) => {
              setLyDo(e.target.value);
              setThieuLyDo(false);
            }}
            placeholder={t('nhanSu.nghi.choDuyet.lyDoGoiY')}
          />
          {loiLyDo ? <p className="text-xs text-bad">{loiLyDo}</p> : null}
          <div className="flex justify-end gap-2">
            <Button
              size="sm"
              variant="ghost"
              onClick={() => {
                setMoTuChoi(false);
                setLyDo('');
                setThieuLyDo(false);
              }}
              disabled={quyetDinh.isPending}
            >
              {t('action.huy')}
            </Button>
            <Button size="sm" variant="danger" onClick={tuChoi} disabled={quyetDinh.isPending}>
              {quyetDinh.isPending ? t('state.dangXuLy') : t('nhanSu.nghi.choDuyet.xacNhanTuChoi')}
            </Button>
          </div>
        </div>
      ) : null}
    </div>
  );
}
