'use client';

import { useId, useMemo, useState, type FormEvent } from 'react';
import { Search, Trash2 } from 'lucide-react';
import { Button, Card, ConfirmDialog, FormField, NgayInput, QueryState, Table, Td, Th, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useSoCongBu, useTongHopCongBu } from '../../hooks/useNhanSu';
import { useGhiCongBu, useXoaCongBu } from '../../hooks/useNhanSuMutations';
import { homNay, khopTim } from '../../nhanSu';
import { LOAI_CONG_BU, type DongCongBu, type LoaiCongBu } from '../../nhanSuTypes';
import { ChonNhanVien } from '../nhan-su/ChonNhanVien';
import { boTienToCong } from './nghiPhep';
import { loiTruong, NguoiO, QuyTac } from './phan';

/* Công bù — hai ô: trái là số dư từng người (chỉ người có số dư khác 0, backend
   đã lọc), phải là sổ chi tiết của người đang chọn: số dư, form ghi thêm, bảng
   các dòng kèm nút xoá (hộp xác nhận). Muốn mở sổ của người chưa có số dư thì
   chọn ở ô "Mở sổ người khác". Chỉ cấp trên ghi / xoá được; người khác bấm sẽ
   nhận toast 403 từ backend — không đoán quyền ở đây. */

/** '+2' / '−1' / '0' với màu theo dấu. */
function SoDu({ so, className }: { so: number; className?: string }) {
  return (
    <span className={cn('font-bold tabular-nums', so < 0 ? 'text-bad' : so > 0 ? 'text-ok' : 'text-muted', className)}>
      {so > 0 ? `+${so}` : so < 0 ? `−${Math.abs(so)}` : '0'}
    </span>
  );
}

export function CongBuMuc({ locationId }: { locationId?: string }) {
  const t = useT();
  const id = useId();
  const tongHop = useTongHopCongBu(locationId);
  const [tim, setTim] = useState('');
  const [chon, setChon] = useState<string | null>(null);

  const ds = useMemo(
    () =>
      (tongHop.data ?? []).filter((s) =>
        khopTim(tim, s.nhanVien.hoTen, s.nhanVien.bietDanh, s.nhanVien.maNhanVien),
      ),
    [tongHop.data, tim],
  );

  return (
    <div className="space-y-3">
      <QuyTac>{t('nhanSu.nghi.congBu.quyTac')}</QuyTac>
      <div className="grid items-start gap-3 lg:grid-cols-[minmax(260px,320px)_1fr]">
        <Card className="space-y-3 p-3">
          <div className="flex items-baseline justify-between gap-2">
            <h3 className="text-sm font-semibold text-ink">{t('nhanSu.nghi.congBu.danhSach')}</h3>
            {tongHop.data ? (
              <span className="text-xs text-muted">{t('nhanSu.chung.nguoi', { so: tongHop.data.length })}</span>
            ) : null}
          </div>
          <label className="relative block">
            <span className="sr-only">{t('nhanSu.nghi.tim')}</span>
            <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
            <input
              type="search"
              className="field h-9 py-1.5 pl-8 text-sm"
              value={tim}
              onChange={(e) => setTim(e.target.value)}
              placeholder={t('nhanSu.nghi.tim')}
            />
          </label>
          <QueryState
            isLoading={tongHop.isLoading}
            isError={tongHop.isError}
            error={tongHop.error}
            onRetry={() => tongHop.refetch()}
            isEmpty={ds.length === 0}
            emptyText={tim ? t('nhanSu.nghi.congBu.khongKhop') : t('nhanSu.nghi.congBu.trong')}
          >
            <ul className="-mx-1 max-h-[420px] divide-y divide-line overflow-y-auto">
              {ds.map((s) => {
                const dang = s.nhanVien.id === chon;
                return (
                  <li key={s.nhanVien.id}>
                    <button
                      type="button"
                      aria-pressed={dang}
                      onClick={() => setChon(s.nhanVien.id)}
                      className={cn(
                        'flex w-full items-center justify-between gap-3 rounded-control px-2 py-2 text-left text-sm transition-colors',
                        dang ? 'bg-brand-tint' : 'hover:bg-bg',
                      )}
                    >
                      <NguoiO nguoi={s.nhanVien} />
                      <SoDu so={s.soDu} />
                    </button>
                  </li>
                );
              })}
            </ul>
          </QueryState>
          <div className="border-t border-line pt-3">
            <FormField label={t('nhanSu.nghi.congBu.nguoiKhac')} htmlFor={`${id}-khac`}>
              <ChonNhanVien
                id={`${id}-khac`}
                giaTri={chon ?? ''}
                onChange={(v) => setChon(v || null)}
                locationId={locationId}
              />
            </FormField>
          </div>
        </Card>

        {chon ? (
          <SoCongBuO key={chon} nhanVienId={chon} />
        ) : (
          <Card className="py-12 text-center text-sm text-muted">{t('nhanSu.nghi.congBu.chonNguoi')}</Card>
        )}
      </div>
    </div>
  );
}

/** Sổ công bù một người: số dư + ghi thêm + bảng dòng. `key` theo người để form tự làm mới. */
function SoCongBuO({ nhanVienId }: { nhanVienId: string }) {
  const t = useT();
  const id = useId();
  const so = useSoCongBu(nhanVienId);
  const ghi = useGhiCongBu();
  const xoa = useXoaCongBu();
  const [loai, setLoai] = useState<LoaiCongBu | ''>('');
  const [ngay, setNgay] = useState(() => homNay());
  const [ghiChu, setGhiChu] = useState('');
  const [dangXoa, setDangXoa] = useState<DongCongBu | null>(null);
  const loi = (ten: string) => loiTruong(ghi.error, ten);

  const luu = (e: FormEvent) => {
    e.preventDefault();
    ghi.mutate(
      { nhanVienId, loai: loai as LoaiCongBu, ngay, ghiChu: ghiChu.trim() || undefined },
      {
        onSuccess: () => {
          setLoai('');
          setGhiChu('');
        },
      },
    );
  };

  return (
    <Card className="space-y-4">
      <QueryState isLoading={so.isLoading} isError={so.isError} error={so.error} onRetry={() => so.refetch()}>
        {so.data ? (
          <>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <NguoiO nguoi={so.data.nhanVien} />
              <div className="text-right">
                <p className="text-xs text-muted">{t('nhanSu.nghi.congBu.soDu')}</p>
                <SoDu so={so.data.soDu} className="text-2xl" />
              </div>
            </div>

            <VungNhap>
            <form onSubmit={luu} noValidate className="rounded-control border border-line bg-bg p-3">
              <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-muted">
                {t('nhanSu.nghi.congBu.ghiThem')}
              </p>
              <div className="grid gap-3 sm:grid-cols-[minmax(0,1.4fr)_minmax(0,0.8fr)] md:grid-cols-[minmax(0,1.4fr)_minmax(0,0.8fr)_minmax(0,1.2fr)_auto] md:items-start">
                <FormField label={t('chung.loai')} htmlFor={`${id}-loai`} error={loi('loai')} required>
                  <select
                    id={`${id}-loai`}
                    className="field"
                    value={loai}
                    onChange={(e) => setLoai(e.target.value as LoaiCongBu | '')}
                  >
                    <option value="">{t('nhanSu.nghi.chonLoai')}</option>
                    {LOAI_CONG_BU.map((l) => (
                      <option key={l} value={l}>
                        {t(`nhanSu.loaiCongBu.${l}`)}
                      </option>
                    ))}
                  </select>
                </FormField>
                <FormField label={t('nhanSu.nghi.cot.ngay')} htmlFor={`${id}-ngay`} error={loi('ngay')} required>
                  <NgayInput
                    id={`${id}-ngay`}
                    className="field"
                    value={ngay}
                    onChange={(e) => setNgay(e.target.value)}
                  />
                </FormField>
                <FormField label={t('chung.ghiChu')} htmlFor={`${id}-ghichu`} error={loi('ghiChu')}>
                  <input
                    id={`${id}-ghichu`}
                    className="field"
                    maxLength={300}
                    value={ghiChu}
                    onChange={(e) => setGhiChu(e.target.value)}
                  />
                </FormField>
                <div className="md:pt-6">
                  <Button type="submit" disabled={ghi.isPending} className="w-full md:w-auto">
                    {ghi.isPending ? t('state.dangLuu') : t('nhanSu.nghi.congBu.ghi')}
                  </Button>
                </div>
              </div>
            </form>
            </VungNhap>

            {so.data.dong.length === 0 ? (
              <p className="py-6 text-center text-sm text-muted">{t('nhanSu.nghi.congBu.soTrong')}</p>
            ) : (
              <div className="-mx-4">
                <Table className="min-w-[620px]">
                  <thead>
                    <tr>
                      <Th>{t('nhanSu.nghi.cot.ngay')}</Th>
                      <Th>{t('chung.loai')}</Th>
                      <Th align="right">{t('nhanSu.nghi.congBu.cong')}</Th>
                      <Th>{t('chung.ghiChu')}</Th>
                      <Th>{t('nhanSu.nghi.congBu.nguoiGhi')}</Th>
                      <Th>
                        <span className="sr-only">{t('nhanSu.nghi.cot.thaoTac')}</span>
                      </Th>
                    </tr>
                  </thead>
                  <tbody>
                    {so.data.dong.map((d) => (
                      <tr key={d.id}>
                        <Td className="whitespace-nowrap tabular-nums">{fmtDate(d.ngay)}</Td>
                        <Td>{boTienToCong(t(`nhanSu.loaiCongBu.${d.loai}`))}</Td>
                        <Td align="right">
                          <SoDu so={d.giaTri} />
                        </Td>
                        <Td className="max-w-[240px] break-words text-xs text-muted">{d.ghiChu ?? '—'}</Td>
                        <Td className="text-xs">
                          <p>{d.nguoiGhi ?? '—'}</p>
                          <p className="text-muted">{fmtDateTime(d.ghiLuc)}</p>
                        </Td>
                        <Td align="right">
                          <Button
                            variant="ghost"
                            size="sm"
                            className="px-2"
                            aria-label={t('nhanSu.nghi.congBu.xoaDong', { ngay: fmtDate(d.ngay) })}
                            onClick={() => setDangXoa(d)}
                          >
                            <Trash2 className="h-3.5 w-3.5" aria-hidden />
                          </Button>
                        </Td>
                      </tr>
                    ))}
                  </tbody>
                </Table>
              </div>
            )}
          </>
        ) : null}
      </QueryState>

      <ConfirmDialog
        open={dangXoa !== null}
        onOpenChange={(mo) => {
          if (!mo) setDangXoa(null);
        }}
        title={t('nhanSu.nghi.congBu.xoaTieuDe')}
        description={
          dangXoa
            ? t('nhanSu.nghi.congBu.xoaMoTa', {
                ngay: fmtDate(dangXoa.ngay),
                loai: t(`nhanSu.loaiCongBu.${dangXoa.loai}`),
              })
            : undefined
        }
        confirmLabel={t('chung.xoa')}
        danger
        pending={xoa.isPending}
        onConfirm={() => {
          if (dangXoa) xoa.mutate(dangXoa.id, { onSuccess: () => setDangXoa(null) });
        }}
      />
    </Card>
  );
}
