'use client';

import { useMemo, useState } from 'react';
import { Plus, Search, ShieldAlert } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { Button, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { normalize } from '@/lib/format/text';
import { cn } from '@/lib/utils';
import { NhanTinhTrang } from './components/NhanTinhTrang';
import { TaoTenantDrawer } from './components/TaoTenantDrawer';
import { TenantDrawer } from './components/TenantDrawer';
import { useDanhSachTenant } from './hooks/useTenant';
import { tinhTrang, type TenantTomTat } from './types';

/* Quản trị doanh nghiệp (tenant) — chỉ quản trị nền tảng.

   Danh sách doanh nghiệp (chỉ xem) → bấm một dòng mở chi tiết, mọi thao tác ở
   đó. Nút "Tạo doanh nghiệp" mở form tạo bản dùng thử tách hẳn dữ liệu dev. */

const LOC = ['tat-ca', 'dung-thu', 'hoat-dong', 'dung'] as const;
type Loc = (typeof LOC)[number];

function khopLoc(tn: TenantTomTat, loc: Loc): boolean {
  const tt = tinhTrang(tn);
  if (loc === 'dung-thu') return tn.dungThu;
  if (loc === 'hoat-dong') return tt === 'hoat-dong';
  if (loc === 'dung') return tt !== 'hoat-dong';
  return true;
}

export function TenantScreen() {
  const t = useT();
  const user = useSession();
  const duocXem = Boolean(user.platformAdmin);
  const q = useDanhSachTenant(duocXem);
  const [tim, setTim] = useState('');
  const [loc, setLoc] = useState<Loc>('tat-ca');
  const [moId, setMoId] = useState<string | null>(null);
  const [moTao, setMoTao] = useState(0);

  const ds = useMemo(() => {
    const k = normalize(tim);
    return (q.data ?? []).filter(
      (tn) => khopLoc(tn, loc) && (!k || normalize(`${tn.ten} ${tn.ma}`).includes(k)),
    );
  }, [q.data, tim, loc]);

  if (!duocXem) {
    return (
      <div className="flex items-start gap-3 rounded-card border border-line bg-surface p-4 text-sm text-ink">
        <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-warn" aria-hidden />
        <p>{t('tenant.khongQuyen')}</p>
      </div>
    );
  }

  const dem = (l: Loc) => (q.data ?? []).filter((tn) => khopLoc(tn, l)).length;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <label className="relative min-w-[220px] flex-1 sm:max-w-xs">
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
          <span className="sr-only">{t('tenant.timGoiY')}</span>
          <input className="field pl-8" value={tim} onChange={(e) => setTim(e.target.value)} placeholder={t('tenant.timGoiY')} />
        </label>
        <div className="flex flex-wrap gap-1" role="group" aria-label={t('tenant.loc.nhan')}>
          {LOC.map((l) => (
            <button
              key={l}
              type="button"
              aria-pressed={loc === l}
              onClick={() => setLoc(l)}
              className={cn(
                'rounded-full border px-3 py-1 text-xs font-medium',
                loc === l ? 'border-brand bg-brand-soft text-brand-ink' : 'border-line text-ink hover:border-brand',
              )}
            >
              {t(`tenant.loc.${l}`)} <span className="tabular-nums text-muted">{dem(l)}</span>
            </button>
          ))}
        </div>
        <Button className="ml-auto" onClick={() => setMoTao((k) => k + 1)}>
          <Plus className="h-4 w-4" aria-hidden />
          {t('tenant.tao.moNut')}
        </Button>
      </div>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        <div className="overflow-hidden rounded-card border border-line bg-surface">
          <Table className="min-w-[860px]">
            <thead className="bg-bg/70">
              <tr>
                <Th>{t('tenant.bang.doanhNghiep')}</Th>
                <Th>{t('tenant.bang.tinhTrang')}</Th>
                <Th align="right">{t('tenant.bang.clb')}</Th>
                <Th align="right">{t('tenant.bang.taiKhoan')}</Th>
                <Th align="right">{t('tenant.bang.khachLead')}</Th>
                <Th align="right">{t('tenant.bang.donHang')}</Th>
                <Th>{t('tenant.bang.hoatDong')}</Th>
                <Th>{t('tenant.bang.taoLuc')}</Th>
              </tr>
            </thead>
            <tbody>
              {ds.length === 0 ? (
                <tr>
                  <Td colSpan={8} className="py-8 text-center text-sm text-muted">
                    {q.data?.length ? t('tenant.khongKhop') : t('tenant.trong')}
                  </Td>
                </tr>
              ) : (
                ds.map((tn) => (
                  <tr
                    key={tn.id}
                    onClick={() => setMoId(tn.id)}
                    className={cn('cursor-pointer transition-colors', moId === tn.id ? 'bg-brand-soft' : 'hover:bg-brand-tint')}
                  >
                    <Td>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          setMoId(tn.id);
                        }}
                        className="block text-left font-semibold text-ink hover:text-brand"
                      >
                        {tn.ten}
                      </button>
                      <span className="font-mono text-xs text-muted">{tn.ma}</span>
                    </Td>
                    <Td>
                      <NhanTinhTrang tenant={tn} />
                      {tn.dungThu && tn.dungThuDen ? (
                        <div className="mt-0.5 text-[11px] text-muted">{t('tenant.bang.den', { ngay: fmtDate(tn.dungThuDen) })}</div>
                      ) : null}
                    </Td>
                    <Td align="right" className="tabular-nums">{tn.soLieu.clb}</Td>
                    <Td align="right" className="tabular-nums">{tn.soLieu.taiKhoan}</Td>
                    <Td align="right" className="tabular-nums">
                      {tn.soLieu.khach} / {tn.soLieu.lead}
                    </Td>
                    <Td align="right" className="tabular-nums">{tn.soLieu.donHang}</Td>
                    <Td className="whitespace-nowrap text-xs text-muted">
                      {tn.hoatDongGanNhat ? fmtDateTime(tn.hoatDongGanNhat) : t('tenant.bang.chuaDung')}
                    </Td>
                    <Td className="whitespace-nowrap text-xs text-muted">{fmtDate(tn.taoLuc)}</Td>
                  </tr>
                ))
              )}
            </tbody>
          </Table>
        </div>
      </QueryState>

      <TenantDrawer tenantId={moId} onClose={() => setMoId(null)} />

      {moTao > 0 ? (
        <TaoTenantDrawer
          key={moTao}
          open
          onClose={() => setMoTao(0)}
          onMo={(id) => {
            setMoTao(0);
            setMoId(id);
          }}
        />
      ) : null}
    </div>
  );
}
