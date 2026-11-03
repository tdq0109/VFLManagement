'use client';

import { useMemo, useState } from 'react';
import { Plus, Search, X } from 'lucide-react';
import { Button, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useQuyenRiengTaiKhoan } from '../hooks/useTaiKhoan';
import { useDoiQuyenRieng } from '../hooks/useTaiKhoanMutations';
import type { QuyenRiengTaiKhoan } from '../types';

/* V55 — quyền riêng của MỘT tài khoản, cộng thêm ngoài quyền của vai trò (vd. cho một Sale
   "xem mọi lead của tất cả sale" mà không đổi vai trò Sale của cả nhóm). Có hiệu lực ở mọi CLB
   tài khoản làm việc, từ lần đăng nhập / làm mới phiên kế tiếp. Cùng cửa với gán vai trò
   (ACCOUNT_ROLE_ASSIGN) — backend kiểm lại. */

interface Props {
  taiKhoanId: string;
  /** Được sửa: có ACCOUNT_ROLE_ASSIGN và không phải chính mình. */
  duocSua: boolean;
}

export function QuyenRiengPanel({ taiKhoanId, duocSua }: Props) {
  const t = useT();
  const q = useQuyenRiengTaiKhoan(taiKhoanId);
  return (
    <section className="space-y-3 border-t border-line pt-4">
      <div>
        <h3 className="text-sm font-semibold text-ink">{t('taiKhoan.quyenRieng.tieuDe')}</h3>
        <p className="text-xs text-muted">{t('taiKhoan.quyenRieng.moTa')}</p>
      </div>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {q.data ? (
          /* Gắn lại khi máy chủ trả bản mới (sau khi lưu), không đồng bộ bằng effect. */
          <BangQuyenRieng
            key={q.data.daCap.join(',')}
            taiKhoanId={taiKhoanId}
            data={q.data}
            duocSua={duocSua}
          />
        ) : null}
      </QueryState>
    </section>
  );
}

function BangQuyenRieng({
  taiKhoanId,
  data,
  duocSua,
}: {
  taiKhoanId: string;
  data: QuyenRiengTaiKhoan;
  duocSua: boolean;
}) {
  const t = useT();
  const luu = useDoiQuyenRieng();
  const [chon, setChon] = useState<string[]>(data.daCap);
  const [tim, setTim] = useState('');
  const [moThem, setMoThem] = useState(false);

  const quaVaiTro = useMemo(() => new Set(data.quaVaiTro), [data.quaVaiTro]);
  const moTa = useMemo(() => new Map(data.khaDung.map((m) => [m.ma, m.moTa])), [data.khaDung]);
  const doi = chon.slice().sort().join(',') !== data.daCap.slice().sort().join(',');

  const ungVien = useMemo(() => {
    const k = tim.trim().toLowerCase();
    return data.khaDung.filter(
      (m) =>
        !chon.includes(m.ma) &&
        !quaVaiTro.has(m.ma) &&
        (k === '' || m.ma.toLowerCase().includes(k) || (m.moTa ?? '').toLowerCase().includes(k)),
    );
  }, [data.khaDung, chon, quaVaiTro, tim]);

  const theoNhom = useMemo(() => {
    const out = new Map<string, typeof ungVien>();
    for (const m of ungVien) {
      const ds = out.get(m.nhom) ?? [];
      ds.push(m);
      out.set(m.nhom, ds);
    }
    return data.nhom.filter((n) => out.has(n)).map((n) => [n, out.get(n) ?? []] as const);
  }, [ungVien, data.nhom]);

  return (
    <div className="space-y-3">
      {chon.length === 0 ? (
        <p className="text-xs text-muted">{t('taiKhoan.quyenRieng.chuaCo')}</p>
      ) : (
        <ul className="space-y-1">
          {chon.map((ma) => (
            <li key={ma} className="flex items-start justify-between gap-2 rounded-control bg-brand-tint px-2.5 py-1.5">
              <div className="min-w-0">
                <div className="text-xs font-semibold text-ink">{ma}</div>
                {moTa.get(ma) ? <div className="text-xs text-muted">{moTa.get(ma)}</div> : null}
              </div>
              {duocSua ? (
                <button
                  type="button"
                  aria-label={t('taiKhoan.quyenRieng.go', { ma })}
                  className="shrink-0 rounded p-0.5 text-muted hover:bg-pill-bad-bg hover:text-pill-bad-fg"
                  disabled={luu.isPending}
                  onClick={() => setChon((ds) => ds.filter((x) => x !== ma))}
                >
                  <X className="h-3.5 w-3.5" />
                </button>
              ) : null}
            </li>
          ))}
        </ul>
      )}

      {duocSua ? (
        <>
          {moThem ? (
            <div className="space-y-2 rounded-md border border-line p-2">
              <label className="relative block">
                <Search className="pointer-events-none absolute left-2 top-2.5 h-3.5 w-3.5 text-muted" aria-hidden />
                <input
                  className="field pl-7"
                  value={tim}
                  onChange={(e) => setTim(e.target.value)}
                  placeholder={t('taiKhoan.quyenRieng.timQuyen')}
                  aria-label={t('taiKhoan.quyenRieng.timQuyen')}
                />
              </label>
              <div className="max-h-72 space-y-2 overflow-y-auto">
                {theoNhom.length === 0 ? (
                  <p className="text-xs text-muted">{t('taiKhoan.quyenRieng.khongConQuyen')}</p>
                ) : (
                  theoNhom.map(([nhom, ds]) => (
                    <div key={nhom}>
                      <div className="text-[11px] font-semibold uppercase tracking-wide text-muted">{nhom}</div>
                      <ul>
                        {ds.map((m) => (
                          <li key={m.ma}>
                            <button
                              type="button"
                              className="flex w-full items-start gap-2 rounded px-1.5 py-1 text-left hover:bg-brand-soft"
                              onClick={() => setChon((c) => [...c, m.ma])}
                            >
                              <Plus className="mt-0.5 h-3.5 w-3.5 shrink-0 text-brand" aria-hidden />
                              <span className="min-w-0">
                                <span className="block text-xs font-semibold text-ink">{m.ma}</span>
                                {m.moTa ? <span className="block text-xs text-muted">{m.moTa}</span> : null}
                              </span>
                            </button>
                          </li>
                        ))}
                      </ul>
                    </div>
                  ))
                )}
              </div>
            </div>
          ) : null}
          <div className="flex flex-wrap items-center justify-between gap-2">
            <Button variant="ghost" onClick={() => setMoThem((v) => !v)}>
              <Plus className="h-4 w-4" />
              {moThem ? t('taiKhoan.quyenRieng.dongDanhSach') : t('taiKhoan.quyenRieng.them')}
            </Button>
            <div className="flex items-center gap-2">
              {doi ? <Pill tone="warn">{t('taiKhoan.quyenRieng.chuaLuu')}</Pill> : null}
              <Button
                disabled={!doi || luu.isPending}
                onClick={() => luu.mutate({ id: taiKhoanId, quyen: chon })}
              >
                {t('taiKhoan.quyenRieng.luu')}
              </Button>
            </div>
          </div>
          <p className="text-xs text-muted">{t('taiKhoan.quyenRieng.hieuLuc')}</p>
        </>
      ) : null}
    </div>
  );
}
