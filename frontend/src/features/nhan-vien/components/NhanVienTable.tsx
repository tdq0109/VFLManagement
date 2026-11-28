'use client';

import { Check, Globe } from 'lucide-react';
import { Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { roleKhoa } from '@/lib/auth/permissions';
import { maskPhone } from '@/lib/format';
import { cn } from '@/lib/utils';
import { thuKhoa } from '../nhanSu';
import type { NhanVien } from '../types';
import { TrangThaiPill } from './TrangThaiPill';

/* Bảng danh bạ nhân viên — một dòng một người, mật độ cao.

   Cột chọn chỉ hiện khi truyền `chon` (người xem có quyền thao tác hàng loạt).
   Ô "chọn hết" chỉ tính các dòng ĐANG HIỆN trên trang, giữ nguyên người đã
   chọn ở trang khác. Bấm vào dòng mở hồ sơ; bấm vào ô chọn thì không. */

interface Props {
  rows: NhanVien[];
  onRowClick: (id: string) => void;
  /** id đang mở hồ sơ — tô nền. */
  activeId?: string | null;
  /** Bỏ trống = ẩn cột chọn. */
  chon?: {
    ids: readonly string[];
    onChange: (ids: string[]) => void;
  };
}

export function NhanVienTable({ rows, onRowClick, activeId, chon }: Props) {
  const t = useT();
  const idTrang = rows.map((r) => r.id);
  const chonHet = chon !== undefined && rows.length > 0 && idTrang.every((id) => chon.ids.includes(id));
  const chonMot = chon !== undefined && !chonHet && idTrang.some((id) => chon.ids.includes(id));

  function batTatHet(bat: boolean) {
    if (!chon) return;
    chon.onChange(
      bat ? Array.from(new Set([...chon.ids, ...idTrang])) : chon.ids.filter((id) => !idTrang.includes(id)),
    );
  }

  function batTat(id: string) {
    if (!chon) return;
    chon.onChange(chon.ids.includes(id) ? chon.ids.filter((x) => x !== id) : [...chon.ids, id]);
  }

  return (
    <Table dinhTieuDe className="min-w-[980px]">
      <thead className="bg-bg/70">
        <tr>
          {chon ? (
            <Th className="w-10">
              <input
                type="checkbox"
                aria-label={t('nhanSu.ds.chonHetTrang')}
                checked={chonHet}
                ref={(el) => {
                  if (el) el.indeterminate = chonMot;
                }}
                onChange={(e) => batTatHet(e.target.checked)}
                className="h-4 w-4 accent-brand"
              />
            </Th>
          ) : null}
          <Th>{t('nhanVien.maNV')}</Th>
          <Th tieuDeThe>{t('chung.hoTen')}</Th>
          <Th>{t('nhanVien.chucVu')}</Th>
          <Th>{t('nhanSu.ds.boPhan')}</Th>
          <Th>{t('chung.clb')}</Th>
          <Th>{t('nhanSu.ds.offMacDinh')}</Th>
          <Th>{t('chung.dienThoai')}</Th>
          <Th align="center">{t('nhanSu.ds.taiKhoan')}</Th>
          <Th>{t('chung.trangThai')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map((nv) => {
          const daChon = chon?.ids.includes(nv.id) ?? false;
          return (
            <tr
              key={nv.id}
              onClick={() => onRowClick(nv.id)}
              className={cn(
                'cursor-pointer transition-colors',
                activeId === nv.id || daChon ? 'bg-brand-soft' : 'hover:bg-brand-tint',
                nv.trangThai === 'da-nghi' && 'text-muted',
              )}
            >
              {chon ? (
                <Td className="w-10" onClick={(e) => e.stopPropagation()}>
                  <input
                    type="checkbox"
                    aria-label={t('nhanSu.ds.chonNguoi', { ten: nv.hoTen })}
                    checked={daChon}
                    onChange={() => batTat(nv.id)}
                    className="h-4 w-4 accent-brand"
                  />
                </Td>
              ) : null}
              <Td className="whitespace-nowrap font-medium tabular-nums">{nv.maNhanVien}</Td>
              <Td>
                <span className="flex flex-wrap items-center gap-x-1.5 gap-y-0.5">
                  <span className="font-semibold text-ink">{nv.hoTen}</span>
                  {nv.bietDanh ? <span className="text-xs text-muted">“{nv.bietDanh}”</span> : null}
                  {nv.vaiTro === 'ctv' ? (
                    <span className="rounded bg-pill-warn-bg px-1 text-2xs font-bold uppercase text-pill-warn-fg">
                      {t('nhanSu.ds.ctv')}
                    </span>
                  ) : null}
                </span>
              </Td>
              <Td className="whitespace-nowrap">
                <Pill>{t(roleKhoa(nv.vaiTro))}</Pill>
              </Td>
              <Td className="whitespace-nowrap">{nv.boPhanTen ?? <span className="text-muted">—</span>}</Td>
              <Td className="whitespace-nowrap">
                {nv.allLocations ? (
                  <span className="inline-flex items-center gap-1 text-brand-ink" title={t('chung.toanHeThong')}>
                    <Globe className="h-3.5 w-3.5" aria-hidden />
                    <span className="sr-only">{t('chung.toanHeThong')}</span>
                    {nv.locationName ?? ''}
                  </span>
                ) : (
                  (nv.locationName ?? '—')
                )}
              </Td>
              <Td className="whitespace-nowrap">
                {nv.ngayOffMacDinh !== undefined && nv.ngayOffMacDinh !== null ? (
                  t(thuKhoa(nv.ngayOffMacDinh))
                ) : (
                  <span className="text-muted">—</span>
                )}
              </Td>
              <Td className="whitespace-nowrap tabular-nums">{maskPhone(nv.soDienThoai)}</Td>
              <Td align="center">
                {nv.coTaiKhoan ? (
                  <Check className="inline h-4 w-4 text-ok" aria-label={t('nhanSu.ds.coTaiKhoan')} />
                ) : (
                  <span className="text-muted">—</span>
                )}
              </Td>
              <Td className="whitespace-nowrap">
                <TrangThaiPill status={nv.trangThai} />
              </Td>
            </tr>
          );
        })}
      </tbody>
    </Table>
  );
}
