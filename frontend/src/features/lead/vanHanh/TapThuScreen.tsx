'use client';

import { useState } from 'react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Card, QueryState, Table, Td, Th, NgayInput } from '@/components/ui';
import { addDays, fmtDateTime, toIsoDate } from '@/lib/format';
import { LeadDetailDrawer } from '../components/LeadDetailDrawer';
import { StagePill } from '../components/NhanLead';
import { useDanhMucLead } from '../hooks/useLead';
import type { LoaiTapThu } from '../types';
import { LoaiMuc, TheDem, ThaoTacNhanh, TrangThaiMuc, VanHanhDau } from './chung';
import { useDanhSachTapThu } from './hooks';
import type { LocTapThu } from './types';

/* (16) Đăng ký & theo dõi tập thử.

   Danh sách buổi tập thử (bookings is_trial) theo khoảng ngày, đếm theo trạng thái, lọc
   Club / PT. Buổi còn chờ ghi kết quả ngay trên dòng (Đã tập + đánh giá, hoặc Vắng) bằng
   lệnh có sẵn POST /lead/{id}/tap-thu/{tapThuId}/ket-qua. Đặt buổi tập thử mới vẫn làm ở
   chi tiết lead (cần chọn CLB, giờ, HLV) — bấm tên khách để mở. */

const LOC: readonly LocTapThu[] = ['cho-ket-qua', 'booked', 'completed', 'no_show', 'cancelled'];

export function TapThuScreen() {
  const t = useT();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const danhMuc = useDanhMucLead(locationId);

  const [tuNgay, setTuNgay] = useState(() => toIsoDate(addDays(new Date(), -6)));
  const [denNgay, setDenNgay] = useState(() => toIsoDate(addDays(new Date(), 7)));
  const [trangThai, setTrangThai] = useState<LocTapThu | undefined>(undefined);
  const [loai, setLoai] = useState<LoaiTapThu | ''>('');
  const [activeId, setActiveId] = useState<string | null>(null);

  const q = useDanhSachTapThu({ tuNgay, denNgay, locationId, trangThai, loai: loai || undefined });
  const dem = q.data?.demTheoTrangThai;
  const tong = dem ? dem.booked + dem.checked_in + dem.completed + dem.no_show + dem.cancelled : undefined;

  return (
    <div className="space-y-4">
      <VanHanhDau tieuDe={t('vanHanh.tapThu.tieuDe')} moTa={t('vanHanh.tapThu.moTa')} />

      <div className="flex flex-wrap items-center gap-2">
        <label className="inline-flex items-center gap-2 text-sm text-muted">
          {t('vanHanh.tu')}
          <NgayInput className="field h-9 w-auto py-1.5 text-sm" value={tuNgay} onChange={(e) => e.target.value && setTuNgay(e.target.value)} />
        </label>
        <label className="inline-flex items-center gap-2 text-sm text-muted">
          {t('vanHanh.den')}
          <NgayInput className="field h-9 w-auto py-1.5 text-sm" value={denNgay} onChange={(e) => e.target.value && setDenNgay(e.target.value)} />
        </label>
        <select
          className="field h-9 w-auto py-1.5 text-sm"
          aria-label={t('vanHanh.tapThu.locLoai')}
          value={loai}
          onChange={(e) => setLoai(e.target.value as LoaiTapThu | '')}
        >
          <option value="">{t('vanHanh.tapThu.moiLoai')}</option>
          <option value="club">{t('vanHanh.loai.tapThuClub')}</option>
          <option value="pt">{t('vanHanh.loai.tapThuPt')}</option>
        </select>
      </div>

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 xl:grid-cols-6">
        <TheDem nhan={t('vanHanh.tapThu.tatCa')} so={tong} chon={!trangThai} onClick={() => setTrangThai(undefined)} />
        {LOC.map((k) => (
          <TheDem
            key={k}
            nhan={k === 'cho-ket-qua' ? t('vanHanh.tapThu.choKetQua') : t(`lead.tapThu.${k}`)}
            so={dem?.[k]}
            tone={k === 'cho-ket-qua' ? 'warn' : k === 'completed' ? 'ok' : k === 'no_show' ? 'bad' : 'default'}
            chon={trangThai === k}
            onClick={() => setTrangThai(k)}
          />
        ))}
      </div>

      <Card className="p-0">
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={(q.data?.items.length ?? 0) === 0}
          emptyText={t('vanHanh.tapThu.trong')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('vanHanh.cot.luc')}</Th>
                <Th tieuDeThe>{t('vanHanh.cot.khach')}</Th>
                <Th>{t('vanHanh.cot.loai')}</Th>
                <Th>{t('vanHanh.tapThu.ma')}</Th>
                <Th>{t('vanHanh.cot.hlv')}</Th>
                {!locationId ? <Th>{t('vanHanh.cot.clb')}</Th> : null}
                <Th>{t('vanHanh.cot.trangThai')}</Th>
                <Th>{t('vanHanh.tapThu.ketQua')}</Th>
                <Th align="right">{t('vanHanh.cot.thaoTac')}</Th>
              </tr>
            </thead>
            <tbody>
              {q.data?.items.map((m) => (
                <tr key={m.id} className="hover:bg-brand-tint">
                  <Td className="whitespace-nowrap text-sm tabular-nums">{fmtDateTime(m.batDau)}</Td>
                  <Td>
                    <button type="button" className="text-left" onClick={() => setActiveId(m.leadId)}>
                      <div className="font-medium text-ink hover:text-brand">{m.khachTen}</div>
                      <div className="flex items-center gap-2 text-xs text-muted">
                        <span className="tabular-nums">{m.soDienThoai ?? '—'}</span>
                        <StagePill stage={m.stage} />
                      </div>
                    </button>
                  </Td>
                  <Td>
                    <LoaiMuc muc={m} />
                  </Td>
                  <Td className="whitespace-nowrap text-sm tabular-nums">{m.maTapThu ?? '—'}</Td>
                  <Td className="whitespace-nowrap text-sm">{m.nhanVienTen ?? '—'}</Td>
                  {!locationId ? <Td className="whitespace-nowrap text-sm">{m.locationTen}</Td> : null}
                  <Td>
                    <TrangThaiMuc muc={m} />
                    {!m.laMoiNhat ? <div className="text-xs text-muted">{t('vanHanh.tapThu.cuHon')}</div> : null}
                  </Td>
                  <Td className="text-sm">{m.ketQuaTapThu ? t(`lead.ketQuaTapThu.${m.ketQuaTapThu}`) : '—'}</Td>
                  <Td align="right">
                    <ThaoTacNhanh muc={m} onMoLead={setActiveId} />
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      <LeadDetailDrawer leadId={activeId} onClose={() => setActiveId(null)} danhMuc={danhMuc.data} onMoLead={setActiveId} />
    </div>
  );
}
