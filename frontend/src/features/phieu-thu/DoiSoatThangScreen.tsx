'use client';

import { useState } from 'react';
import { CheckCircle2, Lock, TriangleAlert } from 'lucide-react';
import { Button, Card, FormField, HopThoai, Pill, QueryState, Table, Td, Th, toast, ThangInput } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { fmtDateTime, money } from '@/lib/format';
import { useMonthSummary } from '@/features/ban-hang-quay';
import { useBangThang, useChotThang, useDanhDau } from './hooks';
import type { KhoanDoiSoat } from './types';

/* Đối soát tháng của kế toán (PAY-23, SRS v2.2 — sau demo 24/10/2026).

   Người thu đã xác nhận ngay khi thu, nên kế toán không còn là bước chờ. Cuối tháng kế toán đối chiếu
   từng khoản đã xác nhận với sao kê / sổ quỹ / máy POS: đánh dấu Khớp (chọn nhiều) hoặc Lệch (bắt buộc ghi
   chú — Quản lý CLB nhận cảnh báo để huỷ phiếu / hoàn tiền), rồi Chốt tháng. Bảng ca cho thấy tiền mặt,
   chuyển khoản, thẻ mà từng ca đã chốt — số để so với sao kê. */

function kyHienTai(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

export function DoiSoatThangScreen() {
  const t = useT();
  const user = useSession();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const [ky, setKy] = useState(kyHienTai);
  const [loc, setLoc] = useState<'tat-ca' | 'chua' | 'khop' | 'lech'>('chua');
  const [chon, setChon] = useState<Set<string>>(new Set());
  const [moLech, setMoLech] = useState(false);
  const [ghiChu, setGhiChu] = useState('');
  const [moChot, setMoChot] = useState(false);
  const [ghiChuChot, setGhiChuChot] = useState('');
  const q = useBangThang(locationId, ky);
  const danhDau = useDanhDau(locationId);
  const chot = useChotThang(locationId);
  /* V73: summary the system saved on the 1st of the next month; absent while the month is running. */
  const tongThang = useMonthSummary(locationId, ky);
  const tt = tongThang.data ?? null;
  const doiSoatDuoc = Boolean(locationId) && coQuyenTaiClb(user, 'PAYMENT_RECONCILE_MONTH', locationId);

  if (!locationId) return <Card className="text-center text-sm text-muted">{t('doiSoatThang.chonClb')}</Card>;
  const b = q.data;
  const ds = (b?.khoan ?? []).filter((k) =>
    loc === 'tat-ca' ? true : loc === 'chua' ? k.doiSoat === null : k.doiSoat === loc,
  );
  const sua = doiSoatDuoc && b && !b.daChot;

  const danh = (ketQua: 'khop' | 'lech' | 'bo', ids: string[], gc?: string) =>
    danhDau.mutate(
      { ids, ketQua, ghiChu: gc },
      {
        onSuccess: () => {
          setChon(new Set());
          setMoLech(false);
          setGhiChu('');
          toast.ok(t(`doiSoatThang.daDanh.${ketQua}`, { so: ids.length }));
        },
      },
    );

  return (
    <div className="space-y-4">
      <Card className="flex flex-wrap items-end gap-3">
        <FormField label={t('doiSoatThang.ky')} htmlFor="dst-ky">
          <ThangInput id="dst-ky" className="field" value={ky} onChange={(e) => setKy(e.target.value)} />
        </FormField>
        {b ? (
          <div className="flex flex-wrap items-center gap-2 text-sm">
            <Pill>{t('doiSoatThang.soKhoan', { so: b.soKhoan })}</Pill>
            <Pill tone="ok">{t('doiSoatThang.soKhop', { so: b.soKhop })}</Pill>
            <Pill tone={b.soLech > 0 ? 'bad' : 'default'}>{t('doiSoatThang.soLech', { so: b.soLech })}</Pill>
            <Pill tone={b.soChua > 0 ? 'warn' : 'default'}>{t('doiSoatThang.soChua', { so: b.soChua })}</Pill>
            {b.daChot ? (
              <Pill tone="ok">
                <Lock className="mr-1 inline h-3 w-3" aria-hidden />
                {t('doiSoatThang.daChot', { luc: fmtDateTime(b.chotLuc), nguoi: b.chotBoi ?? '' })}
              </Pill>
            ) : null}
          </div>
        ) : null}
        {sua ? (
          <Button className="ml-auto" onClick={() => setMoChot(true)} disabled={(b?.soChua ?? 0) > 0}>
            <Lock className="h-4 w-4" aria-hidden />
            {t('doiSoatThang.chotThang')}
          </Button>
        ) : null}
      </Card>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {b ? (
          <>
            <div className="grid gap-3 md:grid-cols-4">
              {b.tong.map((x) => (
                <Card key={x.phuongThuc} className="space-y-1">
                  <p className="text-xs text-muted">{t(`phieuThu.pt.${x.phuongThuc}`)}</p>
                  <p className="text-lg font-bold tabular-nums">{money(x.thuan)}</p>
                  <p className="text-xs text-muted">
                    {t('doiSoatThang.thuChi', { thu: money(x.thu), chi: money(x.chi), so: x.soKhoan })}
                  </p>
                </Card>
              ))}
            </div>

            {tt ? (
              <Card className="space-y-1 text-sm">
                <h3 className="font-semibold text-ink">
                  {t('doiSoatThang.tongHopHeThong', { luc: fmtDateTime(tt.savedAt) })}
                </h3>
                <p className="text-muted">
                  {t('doiSoatThang.tongHopTien', {
                    thu: money(tt.cashIn + tt.transferIn + tt.cardIn + tt.otherIn),
                    chi: money(tt.refundOut),
                    thuan: money(tt.net),
                    so: tt.paymentCount,
                  })}
                </p>
                <p className="text-muted">
                  {t('doiSoatThang.tongHopNgay', {
                    ngay: tt.closedDayCount,
                    kyVong: money(tt.expectedCash),
                    dem: money(tt.countedCash),
                  })}
                </p>
                {tt.unreviewedDayCount > 0 ? (
                  <p className="flex items-center gap-1.5 text-warn">
                    <TriangleAlert className="h-4 w-4 shrink-0" aria-hidden />
                    {t('doiSoatThang.tongHopChuaDuyet', { so: tt.unreviewedDayCount })}
                  </p>
                ) : null}
              </Card>
            ) : null}

            <Card className="overflow-x-auto p-0">
              <h3 className="px-3 pt-3 text-sm font-semibold text-ink">{t('doiSoatThang.caTrongThang')}</h3>
              <Table dinhCotDau>
                <thead>
                  <tr>
                    <Th>{t('doiSoatThang.ca')}</Th>
                    <Th>{t('doiSoatThang.ngay')}</Th>
                    <Th>{t('doiSoatThang.thuNgan')}</Th>
                    <Th className="text-right">{t('phieuThu.pt.tien-mat')}</Th>
                    <Th className="text-right">{t('phieuThu.pt.chuyen-khoan')}</Th>
                    <Th className="text-right">{t('phieuThu.pt.the')}</Th>
                    <Th className="text-right">{t('doiSoatThang.lechKet')}</Th>
                    <Th>{t('phieuThu.trangThai')}</Th>
                  </tr>
                </thead>
                <tbody>
                  {b.ca.map((c) => (
                    <tr key={c.caId}>
                      <Td className="font-mono text-xs">{c.maCa}</Td>
                      <Td>{c.ngay}</Td>
                      <Td>{c.thuNgan}</Td>
                      <Td className="text-right tabular-nums">{money(c.tienMat)}</Td>
                      <Td className="text-right tabular-nums">{money(c.chuyenKhoan)}</Td>
                      <Td className="text-right tabular-nums">{money(c.the)}</Td>
                      <Td className={`text-right tabular-nums ${c.lechKet !== 0 ? 'text-bad' : ''}`}>{money(c.lechKet)}</Td>
                      <Td>
                        <Pill tone={c.trangThai === 'da-doi-soat' ? 'ok' : c.trangThai === 'dang-mo' ? 'warn' : 'default'}>
                          {t(`doiSoatThang.ttCa.${c.trangThai}`)}
                        </Pill>
                      </Td>
                    </tr>
                  ))}
                  {b.ca.length === 0 ? (
                    <tr>
                      <Td colSpan={8} className="text-center text-xs text-muted">
                        {t('doiSoatThang.khongCoCa')}
                      </Td>
                    </tr>
                  ) : null}
                </tbody>
              </Table>
            </Card>

            <Card className="space-y-2 overflow-x-auto p-0">
              <div className="flex flex-wrap items-center gap-2 px-3 pt-3">
                {(['chua', 'lech', 'khop', 'tat-ca'] as const).map((x) => (
                  <Button key={x} size="sm" variant={loc === x ? 'primary' : 'ghost'} onClick={() => setLoc(x)}>
                    {t(`doiSoatThang.loc.${x}`)}
                  </Button>
                ))}
                {sua && chon.size > 0 ? (
                  <span className="ml-auto flex gap-2">
                    <Button size="sm" onClick={() => danh('khop', [...chon])} disabled={danhDau.isPending}>
                      <CheckCircle2 className="h-4 w-4" aria-hidden />
                      {t('doiSoatThang.danhKhop', { so: chon.size })}
                    </Button>
                    <Button size="sm" variant="danger" onClick={() => setMoLech(true)} disabled={danhDau.isPending}>
                      <TriangleAlert className="h-4 w-4" aria-hidden />
                      {t('doiSoatThang.danhLech', { so: chon.size })}
                    </Button>
                    <Button size="sm" variant="ghost" onClick={() => danh('bo', [...chon])} disabled={danhDau.isPending}>
                      {t('doiSoatThang.boDanh')}
                    </Button>
                  </span>
                ) : null}
              </div>
              <Table dinhCotDau>
                <thead>
                  <tr>
                    {sua ? (
                      <Th>
                        <input
                          type="checkbox"
                          aria-label={t('doiSoatThang.chonTatCa')}
                          checked={ds.length > 0 && ds.every((k) => chon.has(k.khoanThuId))}
                          onChange={(e) =>
                            setChon(e.target.checked ? new Set(ds.map((k) => k.khoanThuId)) : new Set())
                          }
                        />
                      </Th>
                    ) : null}
                    <Th>{t('doiSoatThang.ngay')}</Th>
                    <Th>{t('phieuThu.so')}</Th>
                    <Th>{t('phieuThu.hopDong')}</Th>
                    <Th>{t('phieuThu.khach')}</Th>
                    <Th>{t('phieuThu.phuongThuc')}</Th>
                    <Th>{t('phieuThu.maGiaoDich')}</Th>
                    <Th className="text-right">{t('phieuThu.soTien')}</Th>
                    <Th>{t('phieuThu.nguoiThu')}</Th>
                    <Th>{t('doiSoatThang.ketQua')}</Th>
                  </tr>
                </thead>
                <tbody>
                  {ds.map((k) => (
                    <DongKhoan
                      key={k.khoanThuId}
                      k={k}
                      sua={Boolean(sua)}
                      chon={chon.has(k.khoanThuId)}
                      onChon={(v) =>
                        setChon((c) => {
                          const m = new Set(c);
                          if (v) m.add(k.khoanThuId);
                          else m.delete(k.khoanThuId);
                          return m;
                        })
                      }
                    />
                  ))}
                  {ds.length === 0 ? (
                    <tr>
                      <Td colSpan={10} className="text-center text-xs text-muted">
                        {t('doiSoatThang.trong')}
                      </Td>
                    </tr>
                  ) : null}
                </tbody>
              </Table>
            </Card>
          </>
        ) : null}
      </QueryState>

      <HopThoai open={moLech} onOpenChange={setMoLech} title={t('doiSoatThang.lechTieuDe', { so: chon.size })} description={t('doiSoatThang.lechMoTa')}>
        <div className="space-y-3">
          <textarea className="field min-h-24" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} placeholder={t('doiSoatThang.lyDoLech')} />
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setMoLech(false)}>
              {t('action.huy')}
            </Button>
            <Button variant="danger" disabled={!ghiChu.trim() || danhDau.isPending} onClick={() => danh('lech', [...chon], ghiChu.trim())}>
              {t('doiSoatThang.ghiLech')}
            </Button>
          </div>
        </div>
      </HopThoai>

      <HopThoai open={moChot} onOpenChange={setMoChot} title={t('doiSoatThang.chotTieuDe', { ky })} description={t('doiSoatThang.chotMoTa')}>
        <div className="space-y-3">
          <textarea className="field min-h-20" value={ghiChuChot} onChange={(e) => setGhiChuChot(e.target.value)} placeholder={t('chung.ghiChu')} />
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setMoChot(false)}>
              {t('action.huy')}
            </Button>
            <Button
              disabled={chot.isPending}
              onClick={() =>
                chot.mutate(
                  { ky, ghiChu: ghiChuChot.trim() || undefined },
                  {
                    onSuccess: () => {
                      setMoChot(false);
                      toast.ok(t('doiSoatThang.daChotXong', { ky }));
                    },
                  },
                )
              }
            >
              {t('doiSoatThang.chotThang')}
            </Button>
          </div>
        </div>
      </HopThoai>
    </div>
  );
}

function DongKhoan({ k, sua, chon, onChon }: { k: KhoanDoiSoat; sua: boolean; chon: boolean; onChon: (v: boolean) => void }) {
  const t = useT();
  return (
    <tr>
      {sua ? (
        <Td>
          <input type="checkbox" checked={chon} onChange={(e) => onChon(e.target.checked)} aria-label={k.soKhoanThu} />
        </Td>
      ) : null}
      <Td className="whitespace-nowrap text-xs">{fmtDateTime(k.lucThu)}</Td>
      <Td className="font-mono text-xs">
        {k.soPhieuThu ?? k.soKhoanThu}
        {k.huong === 'chi' ? <span className="ml-1 text-bad">{t('doiSoatThang.phieuChi')}</span> : null}
      </Td>
      <Td className="text-xs">{k.maHopDong ?? '—'}</Td>
      <Td>{k.khachHangTen}</Td>
      <Td>{t(`phieuThu.pt.${k.phuongThuc}`)}</Td>
      <Td className="text-xs">{k.maGiaoDich ?? '—'}</Td>
      <Td className={`text-right tabular-nums ${k.huong === 'chi' ? 'text-bad' : ''}`}>
        {k.huong === 'chi' ? '−' : ''}
        {money(k.soTien)}
      </Td>
      <Td className="text-xs">{k.nguoiThuTen}</Td>
      <Td>
        {k.doiSoat ? (
          <Pill tone={k.doiSoat === 'khop' ? 'ok' : 'bad'}>{t(`phieuThu.doiSoat.${k.doiSoat}`)}</Pill>
        ) : (
          <Pill tone="warn">{t('doiSoatThang.chuaDoiSoat')}</Pill>
        )}
        {k.doiSoatGhiChu ? <span className="block text-xs text-muted">{k.doiSoatGhiChu}</span> : null}
      </Td>
    </tr>
  );
}
