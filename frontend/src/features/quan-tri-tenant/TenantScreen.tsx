'use client';

import { useRef, useState } from 'react';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { Plus, Search, ShieldAlert } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { Button, NhomChon, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { NhanTinhTrang } from './components/NhanTinhTrang';
import { TaoTenantDrawer } from './components/TaoTenantDrawer';
import { TenantDrawer } from './components/TenantDrawer';
import { useDanhSachTenant } from './hooks/useTenant';

/* Quản trị doanh nghiệp (tenant) — chỉ quản trị nền tảng.

   Danh sách doanh nghiệp (chỉ xem) → bấm một dòng mở chi tiết, mọi thao tác ở
   đó. Nút "Tạo doanh nghiệp" mở form tạo bản dùng thử tách hẳn dữ liệu dev. */

const LOC = ['tat-ca', 'dung-thu', 'hoat-dong', 'dung'] as const;
type Loc = (typeof LOC)[number];

/* Bộ lọc mặc định — hằng ngoài component (useTrangThaiUrl). Lọc + đếm do server làm (cùng luật tinhTrang). */
const LOC_TENANT = { q: '', loc: 'tat-ca' };

export function TenantScreen() {
  const t = useT();
  const user = useSession();
  const duocXem = Boolean(user.platformAdmin);
  const dsUrl = useTrangThaiUrl({ loc: LOC_TENANT });
  const [tim, setTim] = useOTimUrl(dsUrl.loc.q, (v) => dsUrl.doiLoc({ q: v }));
  const loc = (LOC as readonly string[]).includes(dsUrl.loc.loc) ? (dsUrl.loc.loc as Loc) : 'tat-ca';
  const setLoc = (v: Loc) => dsUrl.doiLoc({ loc: v });
  const q = useDanhSachTenant({ q: dsUrl.loc.q, loc, page: dsUrl.trang, pageSize: dsUrl.kichThuoc }, duocXem);
  const khung = useRef<HTMLDivElement>(null);
  const [moId, setMoId] = useState<string | null>(null);
  const [moTao, setMoTao] = useState(0);

  const ds = q.data?.items ?? [];

  if (!duocXem) {
    return (
      <div className="flex items-start gap-3 rounded-card border border-line bg-surface p-4 text-sm text-ink">
        <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-warn" aria-hidden />
        <p>{t('tenant.khongQuyen')}</p>
      </div>
    );
  }

  const dem = (l: Loc) => q.data?.dem[l] ?? 0;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <label className="relative min-w-[220px] flex-1 sm:max-w-xs">
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
          <span className="sr-only">{t('tenant.timGoiY')}</span>
          <input type="search" className="field pl-8" value={tim} onChange={(e) => setTim(e.target.value)} placeholder={t('tenant.timGoiY')} />
        </label>
        <NhomChon
          aria-label={t('tenant.loc.nhan')}
          value={loc}
          onChange={setLoc}
          options={LOC.map((l) => ({ value: l, label: `${t(`tenant.loc.${l}`)} · ${dem(l)}` }))}
        />
        <Button className="ml-auto" onClick={() => setMoTao((k) => k + 1)}>
          <Plus className="h-4 w-4" aria-hidden />
          {t('tenant.tao.moNut')}
        </Button>
      </div>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        <div ref={khung} className="overflow-hidden rounded-card border border-line bg-surface">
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
                    {(q.data?.dem['tat-ca'] ?? 0) > 0 ? t('tenant.khongKhop') : t('tenant.trong')}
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
                      <Button variant="link" className="block min-h-0 px-0 text-left text-ink hover:text-brand"
                        onClick={(e) => {
                          e.stopPropagation();
                          setMoId(tn.id);
                        }}
                      >
                        {tn.ten}
                      </Button>
                      <span className="font-mono text-xs text-muted">{tn.ma}</span>
                    </Td>
                    <Td>
                      <NhanTinhTrang tenant={tn} />
                      {tn.dungThu && tn.dungThuDen ? (
                        <div className="mt-0.5 text-xs text-muted">{t('tenant.bang.den', { ngay: fmtDate(tn.dungThuDen) })}</div>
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
      {q.data ? (
        <Pagination
          page={q.data.page}
          pageCount={q.data.totalPages}
          onPageChange={dsUrl.doiTrang}
          tongSo={q.data.total}
          kichThuoc={dsUrl.kichThuoc}
          onKichThuoc={dsUrl.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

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
