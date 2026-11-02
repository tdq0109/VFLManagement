'use client';

import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Card, Pill, QueryState, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { cn } from '@/lib/utils';
import { vaiTroQuyenApi } from './api';
import { KhoiManHinh } from './KhoiManHinh';
import type { BangQuyen, VaiTro } from './types';

/* Vai trò & quyền (SYS-03): chọn một vai trò, bật / tắt từng mã quyền, lưu là thay toàn bộ tập quyền.
   Backend chặn mã lạ và chặn tự khoá; màn chỉ khoá sẵn ô ROLE_PERMISSION_MANAGE của ADMIN cho rõ. */

const QUYEN_SUA_QUYEN = 'ROLE_PERMISSION_MANAGE';

export function VaiTroQuyenScreen() {
  const t = useT();
  const bang = useQuery({ queryKey: keys.vaiTroQuyen.all, queryFn: () => vaiTroQuyenApi.xem() });
  const [chonId, setChonId] = useState<string | null>(null);

  const vaiTro = bang.data?.vaiTro ?? [];
  const dangChon = vaiTro.find((v) => v.id === chonId) ?? vaiTro[0] ?? null;

  return (
    <QueryState isLoading={bang.isLoading} isError={bang.isError} error={bang.error} onRetry={() => bang.refetch()}>
      {bang.data && dangChon ? (
        <div className="grid gap-4 lg:grid-cols-[18rem_1fr]">
          <Card className="space-y-1 p-2">
            {vaiTro.map((v) => (
              <button
                key={v.id}
                type="button"
                onClick={() => setChonId(v.id)}
                className={cn(
                  'flex w-full items-center justify-between gap-2 rounded-control px-3 py-2 text-left text-sm',
                  v.id === dangChon.id ? 'bg-brand-tint font-semibold text-brand-ink' : 'text-ink hover:bg-brand-tint',
                )}
              >
                <span className="min-w-0">
                  <span className="block truncate">{v.ten}</span>
                  <span className="block text-xs text-muted">{v.ma}</span>
                </span>
                <span className="shrink-0 text-xs text-muted">
                  {t('vaiTroQuyen.demQuyen', { so: v.quyen.length })}
                </span>
              </button>
            ))}
          </Card>
          {/* key: đổi vai trò thì dựng lại bảng chọn, bỏ thay đổi chưa lưu của vai trò trước. */}
          <BangChon key={dangChon.id} bang={bang.data} vaiTro={dangChon} />
        </div>
      ) : null}
    </QueryState>
  );
}

function BangChon({ bang, vaiTro }: { bang: BangQuyen; vaiTro: VaiTro }) {
  const t = useT();
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  const [chon, setChon] = useState<Set<string>>(() => new Set(vaiTro.quyen));
  const [tim, setTim] = useState('');
  const [chiDangBat, setChiDangBat] = useState(false);
  /* V54 — hai phần của một vai trò: mã quyền, và màn hình hiện trên menu. */
  const [phan, setPhan] = useState<'quyen' | 'man-hinh'>('quyen');

  const goc = useMemo(() => new Set(vaiTro.quyen), [vaiTro.quyen]);
  const them = [...chon].filter((m) => !goc.has(m));
  const bo = [...goc].filter((m) => !chon.has(m));
  const coDoi = them.length + bo.length > 0;

  /* V53 — cờ "Làm việc ở mọi CLB": lưu ngay khi bấm, tách khỏi bộ thay đổi quyền chưa lưu bên dưới. */
  const moiClb = useMutation({
    mutationFn: (bat: boolean) => vaiTroQuyenApi.doiMoiClb(vaiTro.id, bat),
    onSuccess: (moi, bat) => {
      qc.setQueryData(keys.vaiTroQuyen.all, moi);
      toast.ok(t(bat ? 'vaiTroQuyen.moiClb.daBat' : 'vaiTroQuyen.moiClb.daTat', { vaiTro: vaiTro.ten }));
    },
    onError: baoLoi,
  });

  const luu = useMutation({
    mutationFn: () => vaiTroQuyenApi.sua(vaiTro.id, [...chon].sort()),
    onSuccess: (moi) => {
      qc.setQueryData(keys.vaiTroQuyen.all, moi);
      toast.ok(t('vaiTroQuyen.daLuu', { vaiTro: vaiTro.ten }));
    },
    onError: baoLoi,
  });

  const loc = tim.trim().toLowerCase();
  const theoNhom = useMemo(() => {
    const ds = new Map<string, BangQuyen['quyen']>();
    for (const n of bang.nhom) ds.set(n, []);
    for (const q of bang.quyen) {
      if (loc && !q.ma.toLowerCase().includes(loc) && !(q.moTa ?? '').toLowerCase().includes(loc)) continue;
      if (chiDangBat && !chon.has(q.ma)) continue;
      ds.get(q.nhom)?.push(q);
    }
    return [...ds.entries()].filter(([, qs]) => qs.length > 0);
  }, [bang, loc, chiDangBat, chon]);

  function doi(ma: string, bat: boolean) {
    setChon((cu) => {
      const moi = new Set(cu);
      if (bat) moi.add(ma);
      else moi.delete(ma);
      return moi;
    });
  }
  const khoa = (ma: string) => vaiTro.quanTri && ma === QUYEN_SUA_QUYEN;

  return (
    <Card className="space-y-4 p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-ink">
            {vaiTro.ten} <span className="text-sm font-normal text-muted">({vaiTro.ma})</span>
          </h2>
          <p className="text-sm text-muted">
            {t('vaiTroQuyen.anhHuong', { so: vaiTro.soTaiKhoan })}
          </p>
        </div>
        {phan === 'quyen' ? (
        <div className="flex flex-wrap items-center gap-2">
          {coDoi ? (
            <Pill tone="warn">{t('vaiTroQuyen.chuaLuu', { them: them.length, bo: bo.length })}</Pill>
          ) : null}
          <Button variant="ghost" size="sm" disabled={!coDoi || luu.isPending} onClick={() => setChon(new Set(goc))}>
            {t('vaiTroQuyen.huyThayDoi')}
          </Button>
          <Button size="sm" disabled={!coDoi || luu.isPending} onClick={() => luu.mutate()}>
            {luu.isPending ? t('state.dangLuu') : t('vaiTroQuyen.luu')}
          </Button>
        </div>
        ) : null}
      </div>

      <div role="tablist" className="flex gap-1 border-b border-line">
        {(['quyen', 'man-hinh'] as const).map((k) => (
          <button
            key={k}
            type="button"
            role="tab"
            aria-selected={phan === k}
            onClick={() => setPhan(k)}
            className={cn(
              '-mb-px border-b-2 px-3 py-2 text-sm font-medium',
              phan === k ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
            )}
          >
            {t(`vaiTroQuyen.phan.${k}`)}
            {k === 'man-hinh' && (vaiTro.anManHinh?.length ?? 0) > 0 ? (
              <span className="ml-1.5 text-xs text-muted">
                {t('vaiTroQuyen.manHinh.demAn', { so: vaiTro.anManHinh?.length ?? 0 })}
              </span>
            ) : null}
          </button>
        ))}
      </div>

      {phan === 'man-hinh' ? (
        <KhoiManHinh key={`${vaiTro.id}-${(vaiTro.anManHinh ?? []).join(',')}-${vaiTro.manMoDau ?? ''}`} vaiTro={vaiTro} />
      ) : (
      <>
      <label className="flex items-start gap-3 rounded-control border border-line bg-brand-tint/40 px-3 py-2">
        <input
          type="checkbox"
          className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
          checked={!!vaiTro.moiClb}
          disabled={moiClb.isPending}
          onChange={(e) => moiClb.mutate(e.target.checked)}
        />
        <span className="min-w-0">
          <span className="block text-sm font-medium text-ink">{t('vaiTroQuyen.moiClb')}</span>
          <span className="block text-xs text-muted">{t('vaiTroQuyen.moiClb.moTa')}</span>
        </span>
      </label>

      <div className="flex flex-wrap items-center gap-3">
        <input
          className="field w-full max-w-xs"
          placeholder={t('vaiTroQuyen.tim')}
          value={tim}
          onChange={(e) => setTim(e.target.value)}
          aria-label={t('vaiTroQuyen.tim')}
        />
        <label className="flex items-center gap-2 text-sm text-ink">
          <input type="checkbox" className="h-4 w-4 accent-brand" checked={chiDangBat} onChange={(e) => setChiDangBat(e.target.checked)} />
          {t('vaiTroQuyen.chiDangBat')}
        </label>
      </div>

      <p className="text-xs text-muted">{t('vaiTroQuyen.ghiChuHieuLuc')}</p>

      <div className="space-y-5">
        {theoNhom.map(([nhom, ds]) => {
          const batHet = ds.every((q) => chon.has(q.ma));
          return (
            <section key={nhom} className="space-y-2">
              <div className="flex items-center justify-between gap-2 border-b border-line pb-1">
                <h3 className="text-sm font-semibold text-ink">{nhom}</h3>
                <button
                  type="button"
                  className="text-xs font-medium text-brand-ink underline"
                  onClick={() => ds.forEach((q) => { if (!khoa(q.ma)) doi(q.ma, !batHet); })}
                >
                  {t(batHet ? 'vaiTroQuyen.boHet' : 'vaiTroQuyen.chonHet')}
                </button>
              </div>
              <div className="grid gap-x-4 gap-y-1 md:grid-cols-2">
                {ds.map((q) => (
                  <label
                    key={q.ma}
                    className={cn('flex items-start gap-2 rounded-control px-2 py-1 text-sm',
                      khoa(q.ma) ? 'cursor-not-allowed opacity-70' : 'cursor-pointer hover:bg-brand-tint')}
                    title={khoa(q.ma) ? t('vaiTroQuyen.khoaQuanTri') : undefined}
                  >
                    <input
                      type="checkbox"
                      className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
                      checked={chon.has(q.ma)}
                      disabled={khoa(q.ma)}
                      onChange={(e) => doi(q.ma, e.target.checked)}
                    />
                    <span className="min-w-0">
                      <span className="block break-all font-mono text-xs text-ink">{q.ma}</span>
                      {q.moTa ? <span className="block text-xs text-muted">{q.moTa}</span> : null}
                    </span>
                  </label>
                ))}
              </div>
            </section>
          );
        })}
      </div>
      </>
      )}
    </Card>
  );
}
