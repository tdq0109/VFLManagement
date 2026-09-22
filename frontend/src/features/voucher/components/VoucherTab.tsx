'use client';

import { useState } from 'react';
import { Plus, Ticket } from 'lucide-react';
import { Button, Drawer, FormField, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money } from '@/lib/format';
import type { SanPham } from '@/features/san-pham';
import {
  useDoiKichHoatDot,
  useDotVoucher,
  useMaVoucher,
  usePhatHanhVoucher,
  useSuaDotVoucher,
  useTaoDotVoucher,
  useThuHoiVoucher,
} from '../hooks';
import {
  LOAI_DOT_KHOA,
  TRANG_THAI_MA_KHOA,
  TRANG_THAI_MA_ORDER,
  type DotVoucher,
  type TrangThaiMa,
} from '../types';
import { DotVoucherForm } from './DotVoucherForm';
import { KiemMaBox } from './KiemMaBox';

/* TAB VOUCHER — hai tầng, đọc từ trên xuống:

   1. Đợt phát hành: luật của chương trình (giảm gì, khi nào, giới hạn bao nhiêu).
   2. Mã lẻ của đợt đang chọn: từng mã, ai cầm, đã tiêu chưa.

   Ô kiểm mã ở cuối là chỗ thử — cùng component sẽ dùng lại ở màn Hợp đồng và
   POS khi hai màn đó có backend, nên luật chấm mã chỉ nằm ở một nơi. */

interface Props {
  sanPhams: SanPham[];
  canEdit: boolean;
}

type Panel =
  | { mode: 'closed' }
  | { mode: 'create' }
  | { mode: 'edit'; dot: DotVoucher }
  | { mode: 'phat-hanh'; dot: DotVoucher };

function loiField(err: unknown): Record<string, string> {
  if (!(err instanceof ApiError)) return {};
  const ra: Record<string, string> = {};
  for (const f of ['ma', 'ten', 'loai', 'loaiUuDai', 'soTienGiam', 'phanTramGiam', 'giamToiDa',
    'tangBuoi', 'tuNgay', 'denNgay', 'donToiThieu', 'gioiHanTong', 'gioiHanMoiKhach', 'soLuong']) {
    const msg = err.fieldError(f);
    if (msg) ra[f] = msg;
  }
  return ra;
}

export function VoucherTab({ sanPhams, canEdit }: Props) {
  const t = useT();
  const [panel, setPanel] = useState<Panel>({ mode: 'closed' });
  const [dotDangChon, setDotDangChon] = useState<string | null>(null);
  const [locMa, setLocMa] = useState<TrangThaiMa | ''>('');
  const [soLuong, setSoLuong] = useState(10);

  const dot = useDotVoucher();
  const ma = useMaVoucher(
    { page: 1, pageSize: 200, dotId: dotDangChon ?? undefined, trangThai: locMa || undefined },
    dotDangChon !== null,
  );

  const taoMut = useTaoDotVoucher();
  const suaMut = useSuaDotVoucher();
  const toggleMut = useDoiKichHoatDot();
  const phatMut = usePhatHanhVoucher();
  const thuHoiMut = useThuHoiVoucher();

  const dangSua = panel.mode === 'edit' ? panel.dot : null;
  const dangPhat = panel.mode === 'phat-hanh' ? panel.dot : null;
  const close = () => setPanel({ mode: 'closed' });

  function uuDaiChu(d: DotVoucher): string {
    if (d.loaiUuDai === 'so-tien') return money(d.soTienGiam ?? 0);
    if (d.loaiUuDai === 'phan-tram') {
      const pt = `${Math.round((d.phanTramGiam ?? 0) * 100)}%`;
      return d.giamToiDa ? t('voucher.toiDaLa', { phanTram: pt, soTien: money(d.giamToiDa) }) : pt;
    }
    return [
      d.tangBuoi ? t('voucher.soBuoi', { so: d.tangBuoi }) : null,
      d.tangThang ? t('voucher.soThang', { so: d.tangThang }) : null,
      d.tangNgay ? t('voucher.soNgay', { so: d.tangNgay }) : null,
    ]
      .filter(Boolean)
      .join(' · ');
  }

  return (
    <div className="space-y-3">
      <div className="flex justify-end">
        {canEdit ? (
          <Button onClick={() => setPanel({ mode: 'create' })}>
            <Plus className="h-4 w-4" />
            {t('voucher.themDot')}
          </Button>
        ) : null}
      </div>

      {/* Đợt phát hành */}
      <div className="overflow-hidden rounded-card border border-line bg-surface shadow-card">
        <QueryState
          isLoading={dot.isLoading}
          isError={dot.isError}
          error={dot.error}
          isEmpty={dot.data?.length === 0}
          onRetry={() => void dot.refetch()}
          emptyText={t('voucher.chuaCoDot')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('voucher.tenDot')}</Th>
                <Th>{t('voucher.kieuPhatHanh')}</Th>
                <Th align="right">{t('voucher.uuDai')}</Th>
                <Th>{t('khuyenMai.thoiGian')}</Th>
                <Th align="right">{t('voucher.daDungTren')}</Th>
                <Th>{t('chung.trangThai')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {(dot.data ?? []).map((d) => (
                <tr
                  key={d.id}
                  onClick={() => setDotDangChon(d.id === dotDangChon ? null : d.id)}
                  className={dotDangChon === d.id ? 'cursor-pointer bg-brand-soft' : 'cursor-pointer hover:bg-brand-tint'}
                >
                  <Td>
                    <span className="font-medium text-ink">{d.ten}</span>
                    <span className="mt-0.5 block font-mono text-xs text-muted">{d.ma}</span>
                  </Td>
                  <Td className="whitespace-nowrap text-xs">{t(LOAI_DOT_KHOA[d.loai])}</Td>
                  <Td align="right" className="whitespace-nowrap tabular-nums">{uuDaiChu(d)}</Td>
                  <Td className="whitespace-nowrap text-xs">
                    {fmtDate(d.tuNgay)} – {fmtDate(d.denNgay)}
                  </Td>
                  <Td align="right" className="whitespace-nowrap tabular-nums text-xs">
                    {d.loai === 'ma-le'
                      ? t('voucher.daDungTrenDaPhat', { daDung: d.daDung, daPhat: d.daPhatHanh })
                      : d.gioiHanTong
                        ? t('voucher.daDungTrenGioiHan', { daDung: d.daDung, gioiHan: d.gioiHanTong })
                        : d.daDung}
                  </Td>
                  <Td>
                    <Pill tone={d.kichHoat ? 'ok' : 'default'}>
                      {d.kichHoat ? t('khuyenMai.trangThai.dang-chay') : t('khuyenMai.trangThai.tam-dung')}
                    </Pill>
                    {d.choPhaSan ? (
                      <span className="mt-0.5 block text-[11px] text-warn">{t('voucher.choPhaSanNgan')}</span>
                    ) : null}
                  </Td>
                  <Td onClick={(e) => e.stopPropagation()}>
                    {canEdit ? (
                      <span className="flex justify-end gap-1">
                        {d.loai === 'ma-le' ? (
                          <Button size="sm" variant="ghost" onClick={() => setPanel({ mode: 'phat-hanh', dot: d })}>
                            {t('voucher.phatHanh')}
                          </Button>
                        ) : null}
                        <Button size="sm" variant="ghost" onClick={() => setPanel({ mode: 'edit', dot: d })}>
                          {t('action.sua')}
                        </Button>
                        <Button
                          size="sm"
                          variant="ghost"
                          disabled={toggleMut.isPending}
                          onClick={() => toggleMut.mutate({ id: d.id, kichHoat: !d.kichHoat })}
                        >
                          {d.kichHoat ? t('khuyenMai.tamDungNut') : t('khuyenMai.batNut')}
                        </Button>
                      </span>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </div>

      {/* Mã lẻ của đợt đang chọn */}
      {dotDangChon ? (
        <div className="overflow-hidden rounded-card border border-line bg-surface shadow-card">
          <div className="flex items-center justify-between gap-2 border-b border-line px-3 py-2">
            <p className="text-sm font-semibold text-ink">
              {t('voucher.maCuaDot', { so: ma.data?.total ?? 0 })}
            </p>
            <select className="field w-auto text-xs" value={locMa}
              onChange={(e) => setLocMa(e.target.value as TrangThaiMa | '')}>
              <option value="">{t('voucher.moiTrangThai')}</option>
              {TRANG_THAI_MA_ORDER.map((tt) => (
                <option key={tt} value={tt}>{t(TRANG_THAI_MA_KHOA[tt])}</option>
              ))}
            </select>
          </div>
          <QueryState
            isLoading={ma.isLoading}
            isError={ma.isError}
            error={ma.error}
            isEmpty={ma.data?.items.length === 0}
            onRetry={() => void ma.refetch()}
            emptyText={t('voucher.chuaCoMa')}
          >
            <Table>
              <thead>
                <tr>
                  <Th>{t('chung.ma')}</Th>
                  <Th>{t('voucher.khach')}</Th>
                  <Th>{t('chung.trangThai')}</Th>
                  <Th>{t('voucher.phatHanhLuc')}</Th>
                  <Th />
                </tr>
              </thead>
              <tbody>
                {(ma.data?.items ?? []).map((m) => (
                  <tr key={m.id}>
                    <Td className="font-mono font-medium text-ink">{m.ma}</Td>
                    <Td className="text-xs">{m.khachHangTen ?? <span className="text-muted">{t('voucher.voDanh')}</span>}</Td>
                    <Td>
                      <Pill tone={m.trangThai === 'chua-dung' ? 'ok' : 'default'}>
                        {t(TRANG_THAI_MA_KHOA[m.trangThai])}
                      </Pill>
                      {m.lyDoThuHoi ? (
                        <span className="mt-0.5 block text-[11px] text-muted">{m.lyDoThuHoi}</span>
                      ) : null}
                    </Td>
                    <Td className="whitespace-nowrap text-xs text-muted">{fmtDate(m.phatHanhLuc)}</Td>
                    <Td align="right">
                      {canEdit && m.trangThai === 'chua-dung' ? (
                        <Button
                          size="sm"
                          variant="ghost"
                          disabled={thuHoiMut.isPending}
                          onClick={() => thuHoiMut.mutate({ id: m.id })}
                        >
                          {t('voucher.thuHoi')}
                        </Button>
                      ) : null}
                    </Td>
                  </tr>
                ))}
              </tbody>
            </Table>
          </QueryState>
        </div>
      ) : null}

      {/* Thử một mã */}
      <div className="rounded-card border border-line bg-surface p-3 shadow-card">
        <p className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-ink">
          <Ticket className="h-4 w-4 text-muted" />
          {t('voucher.thuMa')}
        </p>
        <KiemMaBox soTien={1_000_000} />
      </div>

      {/* Thêm / sửa đợt */}
      <Drawer
        open={panel.mode === 'create' || panel.mode === 'edit'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={dangSua ? t('voucher.suaDot') : t('voucher.themDot')}
        className="max-w-xl"
      >
        <DotVoucherForm
          defaultValue={dangSua ?? undefined}
          sanPhams={sanPhams}
          khoaKieu={Boolean(dangSua && dangSua.daPhatHanh > 0)}
          fieldErrors={loiField(dangSua ? suaMut.error : taoMut.error)}
          submitting={taoMut.isPending || suaMut.isPending}
          submitLabel={dangSua ? t('action.luu') : t('action.them')}
          onCancel={close}
          onSubmit={(input) => {
            if (dangSua) {
              suaMut.mutate({ id: dangSua.id, input }, { onSuccess: close });
            } else {
              taoMut.mutate(input, { onSuccess: close });
            }
          }}
        />
      </Drawer>

      {/* Phát hành mã lẻ */}
      <Drawer
        open={panel.mode === 'phat-hanh'}
        onOpenChange={(open) => {
          if (!open) close();
        }}
        title={t('voucher.phatHanhMa')}
        description={dangPhat ? `${dangPhat.ma} · ${dangPhat.ten}` : undefined}
      >
        <div className="space-y-3">
          <FormField
            label={t('voucher.soLuongMa')}
            htmlFor="vc-so-luong"
            error={loiField(phatMut.error).soLuong}
            hint={t('voucher.soLuongGoiY')}
          >
            <input
              id="vc-so-luong"
              className="field tabular-nums"
              type="number"
              min={1}
              max={1000}
              value={soLuong}
              onChange={(e) => setSoLuong(Math.max(1, Math.min(1000, Number(e.target.value) || 1)))}
            />
          </FormField>
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={close}>
              {t('action.huy')}
            </Button>
            <Button
              disabled={phatMut.isPending}
              onClick={() => {
                if (!dangPhat) return;
                phatMut.mutate(
                  { id: dangPhat.id, input: { soLuong } },
                  {
                    onSuccess: () => {
                      setDotDangChon(dangPhat.id);
                      close();
                    },
                  },
                );
              }}
            >
              {phatMut.isPending ? t('state.dangLuu') : t('voucher.phatHanh')}
            </Button>
          </div>
        </div>
      </Drawer>
    </div>
  );
}
