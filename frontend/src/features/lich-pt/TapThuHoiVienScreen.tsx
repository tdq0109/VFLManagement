'use client';

import { useState } from 'react';
import Link from 'next/link';
import { CalendarPlus } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { fmtDate } from '@/lib/format';
import { CauHinhNut, DatLichDialog, LichPtDau, SuatThu, type DatLichMacDinh } from './chung';
import { useDanhMucPt, useHoiVienTapThu } from './hooks';

/* 31/10 — Tập thử PT F0 / FA của hội viên.

   Mỗi hội viên (khách đang có gói hiệu lực) được 1 F0 + 1 FA mỗi chu kỳ 3 tháng, chu kỳ tính từ ngày
   thành hội viên. Mặc định chỉ hiện người còn suất chưa đặt — danh sách cảnh báo "chưa dùng buổi tập thử
   miễn phí" để lễ tân / PT chủ động mời. Đặt F0 / FA tự gắn (hoặc tự mở) lead nhu cầu PT để theo dõi bán. */

export function TapThuHoiVienScreen() {
  const t = useT();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const dm = useDanhMucPt(locationId);
  const [tim, setTim] = useState('');
  const [chuaDung, setChuaDung] = useState(true);
  const search = useDebouncedValue(tim.trim(), 300);
  const q = useHoiVienTapThu({ locationId, search: search || undefined, chuaDung });
  const [dat, setDat] = useState<DatLichMacDinh | null>(null);
  const coDat = Boolean(dm.data?.quyen.datLich);
  const soChuaDung = (q.data ?? []).filter((h) => h.datDuoc).length;

  return (
    <div className="space-y-4">
      <LichPtDau
        tieuDe={t('lichPt.tapThuHv.tieuDe')}
        moTa={t('lichPt.tapThuHv.moTa')}
        phai={<CauHinhNut danhMuc={dm.data} locationId={locationId} />}
      />

      <div className="flex flex-wrap items-center gap-2">
        <input
          type="search"
          className="field h-9 w-full max-w-xs py-1.5 text-sm"
          placeholder={t('lichPt.tapThuHv.timHoiVien')}
          value={tim}
          onChange={(e) => setTim(e.target.value)}
        />
        <label className="inline-flex items-center gap-2 text-sm text-ink">
          <input type="checkbox" checked={chuaDung} onChange={(e) => setChuaDung(e.target.checked)} />
          {t('lichPt.tapThuHv.chiChuaDung')}
        </label>
        {q.data && soChuaDung > 0 ? (
          <Pill tone="warn" className="whitespace-nowrap">
            {t('lichPt.tapThuHv.soChuaDung', { so: soChuaDung })}
          </Pill>
        ) : null}
      </div>

      <Card className="p-0">
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={(q.data?.length ?? 0) === 0}
          emptyText={chuaDung ? t('lichPt.tapThuHv.trongChuaDung') : t('lichPt.tapThuHv.khongCo')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('lichPt.cot.khach')}</Th>
                <Th>{t('lichPt.tapThuHv.cotChuKy')}</Th>
                <Th>F0</Th>
                <Th>FA</Th>
                {!locationId ? <Th>{t('lichPt.cot.clb')}</Th> : null}
                <Th align="right">{t('lichPt.cot.thaoTac')}</Th>
              </tr>
            </thead>
            <tbody>
              {q.data?.map((h) => (
                <tr key={h.khachId} className="hover:bg-brand-tint">
                  <Td>
                    <div className="font-medium text-ink">{h.khachTen}</div>
                    <div className="text-xs tabular-nums text-muted">{h.soDienThoai ?? h.maHoiVien ?? h.maKhach ?? ''}</div>
                  </Td>
                  <Td className="whitespace-nowrap text-sm">
                    <div>{t('lichPt.tapThuHv.chuKy', { so: h.chuKy, tu: fmtDate(h.chuKyTu), den: fmtDate(h.chuKyDen) })}</div>
                    <div className={h.datDuoc && h.conNgay <= 14 ? 'text-xs text-bad' : 'text-xs text-muted'}>
                      {t('lichPt.tapThuHv.conNgay', { so: h.conNgay })}
                    </div>
                  </Td>
                  <Td>
                    <SuatThu nhan="" b={h.f0} />
                  </Td>
                  <Td>
                    <SuatThu nhan="" b={h.fa} />
                  </Td>
                  {!locationId ? <Td className="whitespace-nowrap text-sm">{h.locationTen}</Td> : null}
                  <Td align="right">
                    {coDat && h.datDuoc ? (
                      <Button size="sm" onClick={() => setDat({ hoiVien: h, loai: h.datDuoc })}>
                        <CalendarPlus className="h-3.5 w-3.5" aria-hidden />
                        {t('lichPt.tapThuHv.datLoai', { loai: h.datDuoc === 'fa' ? 'FA' : 'F0' })}
                      </Button>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      {dat ? (
        <DatLichDialog danhMuc={dm.data} locationId={dat.hoiVien?.locationId ?? locationId} macDinh={dat} onClose={() => setDat(null)} />
      ) : null}
    </div>
  );
}

/** Băng cảnh báo trên màn Buổi hôm nay: số hội viên chưa dùng F0 / FA chu kỳ này. */
export function CanhBaoTapThu({ locationId }: { locationId?: string }) {
  const t = useT();
  const q = useHoiVienTapThu({ locationId, chuaDung: true });
  const so = q.data?.length ?? 0;
  if (!so) return null;
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 rounded-control border border-warn/40 bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
      <span>{t('lichPt.tapThuHv.canhBao', { so })}</span>
      <Link href="/lich-pt/tap-thu" className="font-semibold underline">
        {t('lichPt.tapThuHv.xem')}
      </Link>
    </div>
  );
}
