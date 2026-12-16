'use client';

import { useMemo, useState } from 'react';
import { Search, UserCheck, UserPlus } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, QueryState, Table, Td, Th, NgayInput } from '@/components/ui';
import { toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { LeadDetailDrawer } from '../components/LeadDetailDrawer';
import { StagePill } from '../components/NhanLead';
import { ThemLeadDrawer } from '../components/ThemLeadDrawer';
import { chuanHoaSdt, dangMo, isValidPhone } from '../flow';
import { useDanhMucLead, useTimKhach } from '../hooks/useLead';
import { useGhiNhanDen } from '../hooks/useLeadMutations';
import { LoaiMuc, TheDem, ThaoTacNhanh, TrangThaiMuc, VanHanhDau, gio } from './chung';
import { useLeTan } from './hooks';
import type { MucLich } from './types';

/* (15) Quầy lễ tân — xác nhận khách đến CLB.

   ┌ Tra số điện thoại: khách có lead đang mở → "Khách đến" ngay; chưa có → tạo lead
   ├ Dự kiến đến trong ngày: lịch hẹn tư vấn + buổi tập thử, có nút thao tác nhanh
   └ Đã đến trong ngày: các lượt club_visits đã ghi

   "Khách đến" gọi đúng lệnh POST /lead/{id}/den-clb của màn chi tiết (giờ đến = bây giờ,
   lễ tân = người đang đăng nhập), nên lead chuyển "Đã lên CLB" và lịch hẹn thành "Đã đến". */

type Loc = 'tat-ca' | 'chua-den' | 'hen' | 'tap-thu';

export function LeTanScreen() {
  const t = useT();
  const { current: scope, options: locations } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const danhMuc = useDanhMucLead(locationId);

  const [ngay, setNgay] = useState(() => toIsoDate(new Date()));
  const [loc, setLoc] = useState<Loc>('chua-den');
  const [activeId, setActiveId] = useState<string | null>(null);
  const [moThem, setMoThem] = useState(0);

  const q = useLeTan({ locationId, ngay });

  const duKien = useMemo(() => q.data?.duKien ?? [], [q.data]);
  const dem = useMemo(
    () => ({
      tatCa: duKien.length,
      chuaDen: duKien.filter(laChuaDen).length,
      hen: duKien.filter((m) => m.loai === 'hen').length,
      tapThu: duKien.filter((m) => m.loai === 'tap-thu').length,
    }),
    [duKien],
  );
  const loc2 = duKien.filter(
    (m) =>
      loc === 'tat-ca' ||
      (loc === 'chua-den' && laChuaDen(m)) ||
      (loc === 'hen' && m.loai === 'hen') ||
      (loc === 'tap-thu' && m.loai === 'tap-thu'),
  );
  const laHomNay = ngay === toIsoDate(new Date());

  return (
    <div className="space-y-4">
      <VanHanhDau
        tieuDe={t('vanHanh.leTan.tieuDe')}
        moTa={t('vanHanh.leTan.moTa')}
        phai={
          <>
            <NgayInput
              className="field h-9 w-auto py-1.5 text-sm"
              aria-label={t('vanHanh.lich.chonNgay')}
              value={ngay}
              onChange={(e) => e.target.value && setNgay(e.target.value)}
            />
            {!laHomNay ? (
              <Button size="sm" variant="ghost" onClick={() => setNgay(toIsoDate(new Date()))}>
                {t('vanHanh.homNay')}
              </Button>
            ) : null}
          </>
        }
      />

      <TraSoDienThoai locationId={locationId} onMoLead={setActiveId} onThemLead={() => setMoThem((k) => k + 1)} />

      <div className="grid grid-cols-2 gap-2 lg:grid-cols-5">
        <TheDem nhan={t('vanHanh.leTan.chuaDen')} so={q.data ? dem.chuaDen : undefined} tone="warn" chon={loc === 'chua-den'} onClick={() => setLoc('chua-den')} />
        <TheDem nhan={t('vanHanh.leTan.duKien')} so={q.data ? dem.tatCa : undefined} chon={loc === 'tat-ca'} onClick={() => setLoc('tat-ca')} />
        <TheDem nhan={t('vanHanh.loai.hen')} so={q.data ? dem.hen : undefined} chon={loc === 'hen'} onClick={() => setLoc('hen')} />
        <TheDem nhan={t('vanHanh.loai.tapThu')} so={q.data ? dem.tapThu : undefined} chon={loc === 'tap-thu'} onClick={() => setLoc('tap-thu')} />
        <TheDem nhan={t('vanHanh.leTan.daDen')} so={q.data?.daDen.length} tone="ok" />
      </div>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        <Card className="p-0">
          <h2 className="border-b border-line px-4 py-2.5 text-sm font-semibold text-ink">{t('vanHanh.leTan.duKienDen')}</h2>
          {loc2.length === 0 ? (
            <p className="p-6 text-center text-sm text-muted">{t('vanHanh.leTan.khongCoDuKien')}</p>
          ) : (
            <Table>
              <thead>
                <tr>
                  <Th>{t('vanHanh.cot.gio')}</Th>
                  <Th tieuDeThe>{t('vanHanh.cot.khach')}</Th>
                  <Th>{t('vanHanh.cot.loai')}</Th>
                  <Th>{t('vanHanh.cot.nhanVien')}</Th>
                  {!locationId ? <Th>{t('vanHanh.cot.clb')}</Th> : null}
                  <Th>{t('vanHanh.cot.trangThai')}</Th>
                  <Th align="right">{t('vanHanh.cot.thaoTac')}</Th>
                </tr>
              </thead>
              <tbody>
                {loc2.map((m) => (
                  <tr key={`${m.loai}-${m.id}`} className={cn('hover:bg-brand-tint', !laChuaDen(m) && 'opacity-70')}>
                    <Td className="whitespace-nowrap font-semibold tabular-nums">{gio(m.batDau)}</Td>
                    <Td>
                      <button type="button" className="text-left" onClick={() => setActiveId(m.leadId)}>
                        <div className="font-medium text-ink hover:text-brand">{m.khachTen}</div>
                        <div className="text-xs tabular-nums text-muted">{m.soDienThoai ?? '—'}</div>
                      </button>
                    </Td>
                    <Td>
                      <LoaiMuc muc={m} />
                    </Td>
                    <Td className="text-sm">{m.nhanVienTen ?? '—'}</Td>
                    {!locationId ? <Td className="text-sm">{m.locationTen}</Td> : null}
                    <Td>
                      <TrangThaiMuc muc={m} />
                    </Td>
                    <Td align="right">
                      <ThaoTacNhanh muc={m} onMoLead={setActiveId} />
                    </Td>
                  </tr>
                ))}
              </tbody>
            </Table>
          )}
        </Card>

        <Card className="p-0">
          <h2 className="border-b border-line px-4 py-2.5 text-sm font-semibold text-ink">{t('vanHanh.leTan.daDenTrongNgay')}</h2>
          {(q.data?.daDen.length ?? 0) === 0 ? (
            <p className="p-6 text-center text-sm text-muted">{t('vanHanh.leTan.chuaAiDen')}</p>
          ) : (
            <Table>
              <thead>
                <tr>
                  <Th>{t('vanHanh.cot.denLuc')}</Th>
                  <Th tieuDeThe>{t('vanHanh.cot.khach')}</Th>
                  <Th>{t('vanHanh.cot.sale')}</Th>
                  <Th>{t('vanHanh.cot.leTan')}</Th>
                  {!locationId ? <Th>{t('vanHanh.cot.clb')}</Th> : null}
                  <Th>{t('vanHanh.cot.ghiChu')}</Th>
                </tr>
              </thead>
              <tbody>
                {q.data?.daDen.map((v) => (
                  <tr
                    key={v.id}
                    className={cn(v.leadId && 'cursor-pointer hover:bg-brand-tint')}
                    onClick={() => v.leadId && setActiveId(v.leadId)}
                  >
                    <Td className="whitespace-nowrap font-semibold tabular-nums">{gio(v.denLuc)}</Td>
                    <Td>
                      <div className="font-medium text-ink">{v.khachTen}</div>
                      <div className="flex items-center gap-2 text-xs text-muted">
                        <span className="tabular-nums">{v.soDienThoai ?? '—'}</span>
                        {v.stage ? <StagePill stage={v.stage} /> : null}
                      </div>
                    </Td>
                    <Td className="text-sm">{v.saleTen ?? '—'}</Td>
                    <Td className="text-sm">{v.leTanTen ?? '—'}</Td>
                    {!locationId ? <Td className="text-sm">{v.locationTen}</Td> : null}
                    <Td className="max-w-64 truncate text-sm text-muted">{v.ghiChu ?? ''}</Td>
                  </tr>
                ))}
              </tbody>
            </Table>
          )}
        </Card>
      </QueryState>

      <LeadDetailDrawer leadId={activeId} onClose={() => setActiveId(null)} danhMuc={danhMuc.data} onMoLead={setActiveId} />

      {moThem > 0 ? (
        <ThemLeadDrawer
          key={moThem}
          open
          onClose={() => setMoThem(0)}
          danhMuc={danhMuc.data}
          locations={locations}
          locationMacDinh={locationId}
          onDaTao={setActiveId}
          onMoLead={(id) => {
            setMoThem(0);
            setActiveId(id);
          }}
        />
      ) : null}
    </div>
  );
}

/** Còn chờ khách: lịch hẹn "đã hẹn" hoặc buổi tập thử "đã đặt". */
function laChuaDen(m: MucLich): boolean {
  return m.trangThai === 'scheduled' || m.trangThai === 'booked';
}

/** Tra khách theo SĐT (GET /lead/tim-khach) → mở lead / ghi khách đến / tạo lead mới. */
function TraSoDienThoai({
  locationId,
  onMoLead,
  onThemLead,
}: {
  locationId?: string;
  onMoLead: (id: string) => void;
  onThemLead: () => void;
}) {
  const t = useT();
  const [sdt, setSdt] = useState('');
  const chuan = chuanHoaSdt(sdt);
  const q = useTimKhach({ soDienThoai: chuan });
  const den = useGhiNhanDen();
  const hopLe = isValidPhone(chuan);
  const kq = q.data;
  const lead = kq?.leadDangMo;

  return (
    <Card className="space-y-3 p-4">
      <label htmlFor="lt-sdt" className="text-sm font-semibold text-ink">
        {t('vanHanh.leTan.traSdt')}
      </label>
      <div className="relative max-w-sm">
        <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
        <input
          id="lt-sdt"
          inputMode="tel"
          className="field h-10 pl-9 text-sm tabular-nums"
          placeholder="09xxxxxxxx"
          value={sdt}
          onChange={(e) => setSdt(e.target.value)}
        />
      </div>
      {!hopLe ? (
        sdt ? <p className="text-xs text-muted">{t('vanHanh.leTan.goSdt')}</p> : null
      ) : q.isLoading ? (
        <p className="text-sm text-muted">{t('vanHanh.dangTai')}</p>
      ) : !kq ? (
        <div className="flex flex-wrap items-center gap-3">
          <p className="text-sm text-ink">{t('vanHanh.leTan.khongThayKhach')}</p>
          <Button size="sm" onClick={onThemLead}>
            <UserPlus className="h-3.5 w-3.5" aria-hidden />
            {t('vanHanh.leTan.taoLead')}
          </Button>
        </div>
      ) : (
        <div className="flex flex-wrap items-center gap-3 rounded-control border border-line bg-brand-tint px-3 py-2">
          <div className="min-w-0">
            <div className="font-medium text-ink">
              {kq.khachHang.hoTen} <span className="text-xs text-muted">· {kq.khachHang.maKhach}</span>
            </div>
            {lead ? (
              <div className="flex items-center gap-2 text-xs text-muted">
                <StagePill stage={lead.stage} />
                {lead.locationTen ? <span>{lead.locationTen}</span> : null}
              </div>
            ) : (
              <div className="text-xs text-muted">{t('vanHanh.leTan.khongCoLeadMo')}</div>
            )}
          </div>
          <div className="ml-auto flex flex-wrap gap-2">
            {lead ? (
              <>
                <Button size="sm" variant="ghost" onClick={() => onMoLead(lead.id)}>
                  {t('vanHanh.moLead')}
                </Button>
                {dangMo(lead.stage) ? (
                  <Button
                    size="sm"
                    disabled={den.isPending}
                    onClick={() =>
                      den.mutate(
                        { id: lead.id, input: { denLuc: new Date().toISOString(), locationId } },
                        { onSuccess: () => setSdt('') },
                      )
                    }
                  >
                    <UserCheck className="h-3.5 w-3.5" aria-hidden />
                    {t('vanHanh.khachDen')}
                  </Button>
                ) : (
                  <span className="self-center text-xs text-muted">{t('vanHanh.leTan.daQuaBuocDen')}</span>
                )}
              </>
            ) : (
              <Button size="sm" onClick={onThemLead}>
                <UserPlus className="h-3.5 w-3.5" aria-hidden />
                {t('vanHanh.leTan.taoLead')}
              </Button>
            )}
          </div>
        </div>
      )}
    </Card>
  );
}
