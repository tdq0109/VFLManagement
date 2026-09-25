'use client';

import { useId, useState } from 'react';
import { Plus, Sparkles, Trash2 } from 'lucide-react';
import { Button, ConfirmDialog, Drawer, FormField, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useGoiYPhieu } from '../../hooks/useBangLuong';
import { useChiTietPhieu } from '../../hooks/useNhanSu';
import { useLuuPhieu, useXoaPhieu } from '../../hooks/useNhanSuMutations';
import { NHOM_DONG_PHIEU, type DongPhieu, type NhomDongPhieu, type PhieuLuong } from '../../nhanSuTypes';
import { ChonNhanVien } from '../nhan-su/ChonNhanVien';
import { SoTienCoDau } from './chung';

/* Ngăn kéo soạn / xem một phiếu lương.

   - Phiếu mới: chọn nhân viên (bỏ những người đã có phiếu kỳ này), mặc định
     hai dòng P1 / P2 = 0; "Gợi ý từ bảng lương" lấy dòng backend tính sẵn (P1,
     P2 theo công, hoa hồng dạy / bán, khấu trừ BH) — nếu đã có dòng thì hỏi
     trước khi thay.
   - Phiếu nháp: sửa dòng, lưu nháp, xoá (có xác nhận). Nhân viên khoá.
   - Phiếu đã phát hành: chỉ đọc — bảng dòng tĩnh, không có nút ghi.
   Thành tiền = SL × đơn giá, tính ngay; khấu trừ nhập số âm. Lỗi từng ô
   (dong.i.noiDung…) của backend gắn ngay dưới ô tương ứng.

   Phần soạn (SoanPhieu) chỉ dựng khi đã có dữ liệu và có `key` theo phiếu, nên
   trạng thái form khởi tạo một lần từ props — không cần effect đồng bộ. */

interface DongNhap {
  khoa: string;
  nhom: NhomDongPhieu;
  noiDung: string;
  soLuong: number;
  donGia: number;
}

let dem = 0;
const khoaMoi = () => `d${++dem}`;

const thanhTien = (d: Pick<DongNhap, 'soLuong' | 'donGia'>) => Math.round((d.soLuong || 0) * (d.donGia || 0));

const tuDong = (ds: readonly DongPhieu[]): DongNhap[] =>
  ds.map((d) => ({ khoa: khoaMoi(), nhom: d.nhom, noiDung: d.noiDung, soLuong: d.soLuong, donGia: d.donGia }));

interface Props {
  mo: boolean;
  id: string | null;
  ky: string;
  loaiTru: readonly string[];
  onDong: () => void;
}

export function PhieuLuongDrawer({ mo, id, ky, loaiTru, onDong }: Props) {
  const t = useT();
  const ct = useChiTietPhieu(mo ? id : null);
  if (!mo) return null;
  if (id !== null && !ct.data) {
    return (
      <Drawer open onOpenChange={(o) => !o && onDong()} title={t('nhanSu.phieu.tieuDe')} className="max-w-3xl">
        <QueryState isLoading={ct.isLoading} isError={ct.isError} error={ct.error} onRetry={() => ct.refetch()}>
          {null}
        </QueryState>
      </Drawer>
    );
  }
  return <SoanPhieu key={id ?? 'moi'} phieu={id !== null ? ct.data : undefined} ky={ky} loaiTru={loaiTru} onDong={onDong} />;
}

function SoanPhieu({
  phieu,
  ky,
  loaiTru,
  onDong,
}: {
  phieu?: PhieuLuong;
  ky: string;
  loaiTru: readonly string[];
  onDong: () => void;
}) {
  const t = useT();
  const uid = useId();
  const luu = useLuuPhieu();
  const xoa = useXoaPhieu();
  const goiY = useGoiYPhieu();

  const kyPhieu = phieu?.ky ?? ky;
  const chiDoc = phieu?.trangThai === 'issued';
  const [nhanVienId, setNhanVienId] = useState(phieu?.nhanVien.id ?? '');
  const [ghiChu, setGhiChu] = useState(phieu?.ghiChu ?? '');
  const [dong, setDong] = useState<DongNhap[]>(() =>
    phieu
      ? tuDong(phieu.dong ?? [])
      : [
          { khoa: khoaMoi(), nhom: 'P1', noiDung: t('nhanSu.phieu.macDinhP1'), soLuong: 1, donGia: 0 },
          { khoa: khoaMoi(), nhom: 'P2', noiDung: t('nhanSu.phieu.macDinhP2'), soLuong: 1, donGia: 0 },
        ],
  );
  const [hoiThay, setHoiThay] = useState(false);
  const [hoiXoa, setHoiXoa] = useState(false);

  const loi = luu.error instanceof ApiError ? luu.error : null;
  const loiO = (ten: string) => loi?.fieldError(ten);
  const tongTien = dong.reduce((s, d) => s + thanhTien(d), 0);
  const coNoiDung = dong.some((d) => d.noiDung.trim() !== '' && d.donGia !== 0);

  const suaDong = (khoa: string, v: Partial<DongNhap>) =>
    setDong((ds) => ds.map((d) => (d.khoa === khoa ? { ...d, ...v } : d)));

  const layGoiY = () => {
    setHoiThay(false);
    goiY.mutate({ nhanVienId, ky: kyPhieu }, { onSuccess: (ds) => setDong(tuDong(ds)) });
  };

  const guiLuu = () =>
    luu.mutate(
      {
        id: phieu?.id,
        input: {
          nhanVienId,
          ky: kyPhieu,
          ghiChu: ghiChu.trim() || undefined,
          dong: dong.map((d) => ({ nhom: d.nhom, noiDung: d.noiDung.trim(), soLuong: d.soLuong, donGia: d.donGia })),
        },
      },
      { onSuccess: onDong },
    );

  const tieuDe = phieu
    ? t('nhanSu.phieu.tieuDeCua', { ten: phieu.nhanVien.hoTen, ky: kyPhieu })
    : t('nhanSu.phieu.tieuDeMoi', { ky: kyPhieu });

  const footer = chiDoc ? (
    <Button variant="ghost" onClick={onDong}>
      {t('action.dong')}
    </Button>
  ) : (
    <div className="flex w-full flex-wrap items-center gap-2">
      {phieu ? (
        <Button variant="danger" size="sm" onClick={() => setHoiXoa(true)} disabled={xoa.isPending}>
          <Trash2 className="h-4 w-4" aria-hidden />
          {t('nhanSu.phieu.xoa')}
        </Button>
      ) : null}
      <div className="ml-auto flex items-center gap-3">
        <span className="text-sm text-muted">
          {t('nhanSu.phieu.thucNhan')}{' '}
          <strong className={cn('text-base tabular-nums', tongTien < 0 ? 'text-bad' : 'text-ink')}>{money(tongTien)}</strong>
        </span>
        <Button variant="ghost" onClick={onDong}>
          {t('action.huy')}
        </Button>
        <Button onClick={guiLuu} disabled={!nhanVienId || luu.isPending}>
          {luu.isPending ? t('state.dangLuu') : t('nhanSu.phieu.luuNhap')}
        </Button>
      </div>
    </div>
  );

  return (
    <Drawer
      open
      onOpenChange={(o) => !o && onDong()}
      title={tieuDe}
      description={
        phieu ? (
          <span className="inline-flex flex-wrap items-center gap-1.5">
            <Pill tone={chiDoc ? 'ok' : 'warn'}>{t(`nhanSu.phieu.trangThai.${phieu.trangThai}`)}</Pill>
            {chiDoc && phieu.phatHanhLuc
              ? t('nhanSu.phieu.phatHanhBoi', { luc: fmtDateTime(phieu.phatHanhLuc), ai: phieu.nguoiPhatHanh ?? '—' })
              : null}
            {phieu.daXemLuc ? <Pill>{t('nhanSu.phieu.daXemLuc', { luc: fmtDateTime(phieu.daXemLuc) })}</Pill> : null}
          </span>
        ) : undefined
      }
      footer={footer}
      className="max-w-3xl"
    >
      <div className="space-y-4">
        <div className="grid gap-3 sm:grid-cols-[1fr_160px]">
          <FormField label={t('nhanSu.luong.cot.nhanVien')} htmlFor={`${uid}-nv`} required={!phieu} error={loiO('nhanVienId')}>
            <ChonNhanVien
              id={`${uid}-nv`}
              giaTri={nhanVienId}
              onChange={setNhanVienId}
              disabled={phieu !== undefined}
              loaiTru={phieu ? undefined : loaiTru}
            />
          </FormField>
          <FormField label={t('nhanSu.phieu.ky')} htmlFor={`${uid}-ky`}>
            <input id={`${uid}-ky`} className="field" value={kyPhieu} readOnly disabled />
          </FormField>
        </div>

        <section aria-labelledby={`${uid}-dong`} className="space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 id={`${uid}-dong`} className="text-sm font-bold text-ink">
              {t('nhanSu.phieu.cacDong')}
            </h3>
            {chiDoc ? null : (
              <Button
                size="sm"
                variant="subtle"
                disabled={!nhanVienId || goiY.isPending}
                onClick={() => (coNoiDung ? setHoiThay(true) : layGoiY())}
              >
                <Sparkles className="h-4 w-4" aria-hidden />
                {goiY.isPending ? t('state.dangTai') : t('nhanSu.phieu.goiY')}
              </Button>
            )}
          </div>

          {chiDoc ? <BangChiDoc dong={phieu?.dong ?? []} /> : (
            <div className="overflow-x-auto rounded-card border border-line">
              <table className="w-full min-w-[640px] border-collapse text-left text-sm text-ink">
                <thead>
                  <tr>
                    <Th className="w-44">{t('nhanSu.phieu.nhom')}</Th>
                    <Th>{t('nhanSu.phieu.noiDung')}</Th>
                    <Th align="right" className="w-20">{t('chung.soLuongTat')}</Th>
                    <Th align="right" className="w-36">{t('nhanSu.phieu.donGia')}</Th>
                    <Th align="right" className="w-32">{t('nhanSu.phieu.thanhTien')}</Th>
                    <Th className="w-10">
                      <span className="sr-only">{t('chung.xoa')}</span>
                    </Th>
                  </tr>
                </thead>
                <tbody>
                  {dong.length === 0 ? (
                    <tr>
                      <Td colSpan={6} className="py-6 text-center text-sm text-muted">
                        {t('nhanSu.phieu.chuaCoDong')}
                      </Td>
                    </tr>
                  ) : null}
                  {dong.map((d, i) => {
                    const tt = thanhTien(d);
                    const lNd = loiO(`dong.${i}.noiDung`);
                    const lSl = loiO(`dong.${i}.soLuong`);
                    const lDg = loiO(`dong.${i}.donGia`);
                    const lNhom = loiO(`dong.${i}.nhom`);
                    return (
                      <tr key={d.khoa} className="align-top">
                        <Td className="align-top">
                          <select
                            aria-label={t('nhanSu.phieu.nhomDong', { so: i + 1 })}
                            className={cn('field h-9 py-1 text-sm', lNhom && 'border-bad')}
                            value={d.nhom}
                            onChange={(e) => suaDong(d.khoa, { nhom: e.target.value as NhomDongPhieu })}
                          >
                            {NHOM_DONG_PHIEU.map((n) => (
                              <option key={n} value={n}>
                                {t(`nhanSu.nhomPhieu.${n}`)}
                              </option>
                            ))}
                          </select>
                        </Td>
                        <Td className="align-top">
                          <input
                            aria-label={t('nhanSu.phieu.noiDungDong', { so: i + 1 })}
                            aria-invalid={lNd ? true : undefined}
                            className={cn('field h-9 py-1 text-sm', lNd && 'border-bad')}
                            value={d.noiDung}
                            maxLength={200}
                            onChange={(e) => suaDong(d.khoa, { noiDung: e.target.value })}
                          />
                          {lNd ? <p className="mt-0.5 text-[11px] text-bad">{lNd}</p> : null}
                        </Td>
                        <Td className="align-top">
                          <input
                            type="number"
                            inputMode="decimal"
                            min={0}
                            step="any"
                            aria-label={t('nhanSu.phieu.soLuongDong', { so: i + 1 })}
                            aria-invalid={lSl ? true : undefined}
                            className={cn('field h-9 py-1 text-right text-sm tabular-nums', lSl && 'border-bad')}
                            value={Number.isFinite(d.soLuong) ? d.soLuong : ''}
                            onChange={(e) => suaDong(d.khoa, { soLuong: e.target.value === '' ? 0 : Number(e.target.value) })}
                          />
                          {lSl ? <p className="mt-0.5 text-[11px] text-bad">{lSl}</p> : null}
                        </Td>
                        <Td className="align-top">
                          <SoTienCoDau
                            aria-label={t('nhanSu.phieu.donGiaDong', { so: i + 1 })}
                            aria-invalid={lDg ? true : undefined}
                            className={cn('h-9 py-1 text-sm', lDg && 'border-bad')}
                            value={d.donGia}
                            onValueChange={(v) => suaDong(d.khoa, { donGia: v })}
                          />
                          {lDg ? <p className="mt-0.5 text-[11px] text-bad">{lDg}</p> : null}
                        </Td>
                        <Td align="right" className={cn('pt-3 align-top font-semibold', tt < 0 && 'text-bad')}>
                          {money(tt)}
                        </Td>
                        <Td className="align-top">
                          <button
                            type="button"
                            aria-label={t('nhanSu.phieu.xoaDong', { so: i + 1 })}
                            onClick={() => setDong((ds) => ds.filter((x) => x.khoa !== d.khoa))}
                            className="mt-1 rounded-control p-1.5 text-muted hover:bg-pill-bad-bg hover:text-bad"
                          >
                            <Trash2 className="h-4 w-4" aria-hidden />
                          </button>
                        </Td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}

          {chiDoc ? null : (
            <div className="flex flex-wrap items-center justify-between gap-2">
              <Button
                size="sm"
                variant="ghost"
                disabled={dong.length >= 50}
                onClick={() => setDong((ds) => [...ds, { khoa: khoaMoi(), nhom: 'KHAC', noiDung: '', soLuong: 1, donGia: 0 }])}
              >
                <Plus className="h-4 w-4" aria-hidden />
                {t('nhanSu.phieu.themDong')}
              </Button>
              <p className="text-xs text-muted">{t('nhanSu.phieu.goiYAm')}</p>
            </div>
          )}
          {loiO('dong') ? <p className="text-xs text-bad">{loiO('dong')}</p> : null}
        </section>

        <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={loiO('ghiChu')}>
          <textarea
            id={`${uid}-gc`}
            className="field min-h-[72px]"
            value={ghiChu}
            maxLength={1000}
            readOnly={chiDoc}
            onChange={(e) => setGhiChu(e.target.value)}
          />
        </FormField>

        {chiDoc ? (
          <div className="flex items-center justify-end gap-2 border-t border-line pt-3 text-sm">
            <span className="text-muted">{t('nhanSu.phieu.thucNhan')}</span>
            <strong className="text-lg tabular-nums text-ink">{money(phieu?.thucNhan ?? 0)}</strong>
          </div>
        ) : null}
      </div>

      <ConfirmDialog
        open={hoiThay}
        onOpenChange={setHoiThay}
        title={t('nhanSu.phieu.thayDongTieuDe')}
        description={t('nhanSu.phieu.thayDongMoTa')}
        confirmLabel={t('nhanSu.phieu.thayDong')}
        onConfirm={layGoiY}
      />
      <ConfirmDialog
        open={hoiXoa}
        onOpenChange={setHoiXoa}
        danger
        title={t('nhanSu.phieu.xoaTieuDe')}
        description={phieu ? t('nhanSu.phieu.xoaMoTa', { ten: phieu.nhanVien.hoTen, ky: kyPhieu }) : undefined}
        confirmLabel={t('nhanSu.phieu.xoa')}
        pending={xoa.isPending}
        onConfirm={() => {
          if (!phieu) return;
          xoa.mutate(phieu.id, {
            onSuccess: () => {
              setHoiXoa(false);
              onDong();
            },
          });
        }}
      />
    </Drawer>
  );
}

function BangChiDoc({ dong }: { dong: readonly DongPhieu[] }) {
  const t = useT();
  return (
    <div className="rounded-card border border-line">
      <Table>
        <thead>
          <tr>
            <Th>{t('nhanSu.phieu.nhom')}</Th>
            <Th>{t('nhanSu.phieu.noiDung')}</Th>
            <Th align="right">{t('chung.soLuongTat')}</Th>
            <Th align="right">{t('nhanSu.phieu.donGia')}</Th>
            <Th align="right">{t('nhanSu.phieu.thanhTien')}</Th>
          </tr>
        </thead>
        <tbody>
          {dong.length === 0 ? (
            <tr>
              <Td colSpan={5} className="py-6 text-center text-sm text-muted">
                {t('nhanSu.phieu.chuaCoDong')}
              </Td>
            </tr>
          ) : null}
          {dong.map((d, i) => (
            <tr key={d.id ?? i}>
              <Td className="whitespace-nowrap text-xs text-muted">{t(`nhanSu.nhomPhieu.${d.nhom}`)}</Td>
              <Td>{d.noiDung}</Td>
              <Td align="right">{d.soLuong}</Td>
              <Td align="right">{money(d.donGia)}</Td>
              <Td align="right" className={cn('font-semibold', d.thanhTien < 0 && 'text-bad')}>
                {money(d.thanhTien)}
              </Td>
            </tr>
          ))}
        </tbody>
      </Table>
    </div>
  );
}
