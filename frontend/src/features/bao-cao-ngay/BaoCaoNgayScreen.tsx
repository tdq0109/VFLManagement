'use client';

import { useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Printer } from 'lucide-react';
import { Button, Card, FormField, QueryState, NgayInput } from '@/components/ui';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { api } from '@/lib/api';
import { fmtDate, money, toIsoDate } from '@/lib/format';
import { keys } from '@/lib/query/keys';

/* Báo cáo chốt ngày của một CLB (RPT-09, SRS v2.2 — sau demo 24/10/2026). Backend:
   BaoCaoChotNgayController (/api/v1/bao-cao/chot-ngay). Doanh số = tiền thu đã xác nhận trong ngày
   (không phải giá trị hợp đồng ký), chia theo nhóm sản phẩm; chỉ hiện khi có quyền tài chính / bán hàng. */

interface BaoCaoNgay {
  ngay: string;
  locationId: string;
  locationTen: string;
  luotCheckIn: number;
  khachCheckIn: number;
  goiConHan: { tong: number; hoiVien: number; pt: number; khac: number };
  lopNhomTrongNgay: number;
  leadMoi: number;
  khachDenTheoHen: number;
  theoHenCuaSale: { nhanVienId: string | null; ten: string; so: number }[];
  walkIn: number;
  tapThuF0: number;
  tapThuFa: number;
  tapThuDaTap: number;
  showPt: number;
  doanhSo: {
    sale: number;
    pt: number;
    banLe: number;
    boi: number;
    khac: number;
    hoan: number;
    tong: number;
    tienMat: number;
    chuyenKhoan: number;
    the: number;
  } | null;
}

export function BaoCaoNgayScreen() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const [ngay, setNgay] = useState(() => toIsoDate(new Date()));
  const q = useQuery({
    queryKey: keys.baoCaoNgay.xem({ locationId, ngay }),
    queryFn: () => api.get<BaoCaoNgay>('/v1/bao-cao/chot-ngay', { query: { locationId: locationId as string, ngay } }),
    enabled: Boolean(locationId),
  });

  if (!locationId) return <Card className="text-center text-sm text-muted">{t('baoCaoNgay.chonClb')}</Card>;
  const b = q.data;

  return (
    <div className="space-y-4 print:space-y-2">
      <Card className="flex flex-wrap items-end gap-3 print:hidden">
        <FormField label={t('baoCaoNgay.ngay')} htmlFor="bcn-ngay">
          <NgayInput id="bcn-ngay" className="field" value={ngay} onChange={(e) => setNgay(e.target.value)} />
        </FormField>
        <Button variant="ghost" onClick={() => window.print()}>
          <Printer className="h-4 w-4" aria-hidden />
          {t('baoCaoNgay.in')}
        </Button>
      </Card>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {b ? (
          <>
            <h2 className="text-lg font-bold text-ink">{t('baoCaoNgay.tieuDe', { clb: b.locationTen, ngay: fmtDate(b.ngay) })}</h2>
            <Nhom tieuDe={t('baoCaoNgay.nhom.vanHanh')}>
              <O nhan={t('baoCaoNgay.luotCheckIn')} so={b.luotCheckIn} phu={t('baoCaoNgay.khachKhacNhau', { so: b.khachCheckIn })} />
              <O
                nhan={t('baoCaoNgay.goiConHan')}
                so={b.goiConHan.tong}
                phu={t('baoCaoNgay.goiConHanChiTiet', { hv: b.goiConHan.hoiVien, pt: b.goiConHan.pt, khac: b.goiConHan.khac })}
              />
              <O nhan={t('baoCaoNgay.lopNhom')} so={b.lopNhomTrongNgay} />
              <O nhan={t('baoCaoNgay.showPt')} so={b.showPt} />
            </Nhom>
            <Nhom tieuDe={t('baoCaoNgay.nhom.khach')}>
              <O nhan={t('baoCaoNgay.leadMoi')} so={b.leadMoi} />
              <O
                nhan={t('baoCaoNgay.denTheoHen')}
                so={b.khachDenTheoHen}
                phu={b.theoHenCuaSale.map((s) => `${s.ten}: ${s.so}`).join(' · ') || undefined}
              />
              <O nhan={t('baoCaoNgay.walkIn')} so={b.walkIn} />
              <O nhan={t('baoCaoNgay.tapThu')} so={b.tapThuF0 + b.tapThuFa} phu={t('baoCaoNgay.tapThuChiTiet', { f0: b.tapThuF0, fa: b.tapThuFa, xong: b.tapThuDaTap })} />
            </Nhom>
            {b.doanhSo ? (
              <Nhom tieuDe={t('baoCaoNgay.nhom.doanhSo')}>
                <O nhan={t('baoCaoNgay.dsSale')} tien={b.doanhSo.sale} />
                <O nhan={t('baoCaoNgay.dsPt')} tien={b.doanhSo.pt} />
                <O nhan={t('baoCaoNgay.dsBanLe')} tien={b.doanhSo.banLe} />
                <O nhan={t('baoCaoNgay.dsBoi')} tien={b.doanhSo.boi} />
                {b.doanhSo.khac > 0 ? <O nhan={t('baoCaoNgay.dsKhac')} tien={b.doanhSo.khac} /> : null}
                {b.doanhSo.hoan > 0 ? <O nhan={t('baoCaoNgay.hoan')} tien={-b.doanhSo.hoan} /> : null}
                <O
                  nhan={t('baoCaoNgay.tongDoanhSo')}
                  tien={b.doanhSo.tong}
                  noiBat
                  phu={t('baoCaoNgay.theoPhuongThuc', {
                    tm: money(b.doanhSo.tienMat),
                    ck: money(b.doanhSo.chuyenKhoan),
                    the: money(b.doanhSo.the),
                  })}
                />
              </Nhom>
            ) : null}
            <p className="text-xs text-muted">{t('baoCaoNgay.ghiChu')}</p>
          </>
        ) : null}
      </QueryState>
    </div>
  );
}

function Nhom({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold text-muted">{tieuDe}</h3>
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{children}</div>
    </section>
  );
}

function O({ nhan, so, tien, phu, noiBat }: { nhan: string; so?: number; tien?: number; phu?: string; noiBat?: boolean }) {
  return (
    <Card className={noiBat ? 'border-brand bg-brand-soft' : undefined}>
      <p className="text-xs text-muted">{nhan}</p>
      <p className="text-2xl font-bold tabular-nums text-ink">{tien !== undefined ? money(tien) : so}</p>
      {phu ? <p className="text-xs text-muted">{phu}</p> : null}
    </Card>
  );
}
