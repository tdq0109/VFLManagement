'use client';

import { AlertTriangle } from 'lucide-react';
import { Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { kiemTraLech } from '../flow';
import { daQua } from '../thoiGian';
import type { LeadTomTat } from '../types';
import {
  AnhDaiDien,
  LienHe,
  NguonBadge,
  SaleTen,
  StagePill,
  TienTrinhMini,
  ViecKeTiepText,
} from './NhanLead';

/* Kiểu xem Bảng: mật độ cao, chọn nhiều để giao sale hàng loạt. */

interface Props {
  leads: LeadTomTat[];
  now: Date;
  selectedIds: string[];
  activeId: string | null;
  hienClb: boolean;
  onToggle: (id: string) => void;
  onToggleAll: (checked: boolean) => void;
  onOpen: (id: string) => void;
  /** false = ẩn cột chọn (màn của sale không chia bài). Mặc định true. */
  chonNhieu?: boolean;
}

export function LeadTable({ leads, now, selectedIds, activeId, hienClb, onToggle, onToggleAll, onOpen, chonNhieu = true }: Props) {
  const t = useT();
  const chonHet = leads.length > 0 && leads.every((l) => selectedIds.includes(l.id));

  return (
    <Table className="min-w-[1080px]">
      <thead className="bg-bg/70">
        <tr>
          {chonNhieu ? (
            <Th className="w-10">
              <input
                type="checkbox"
                aria-label={t('lead.bang.chonHet')}
                checked={chonHet}
                onChange={(e) => onToggleAll(e.target.checked)}
                className="h-4 w-4 accent-brand"
              />
            </Th>
          ) : null}
          <Th>{t('lead.bang.khach')}</Th>
          <Th>{t('lead.bang.lienHe')}</Th>
          <Th>{t('lead.bang.nguon')}</Th>
          <Th>{t('lead.bang.nhuCau')}</Th>
          <Th>{t('lead.bang.buoc')}</Th>
          <Th>{t('lead.bang.sale')}</Th>
          <Th>{t('lead.bang.viecKe')}</Th>
          <Th align="right">{t('lead.bang.capNhat')}</Th>
        </tr>
      </thead>
      <tbody>
        {leads.map((l) => {
          const lech = kiemTraLech(l);
          const cq = daQua(l.capNhatLuc, now);
          return (
            <tr
              key={l.id}
              onClick={() => onOpen(l.id)}
              className={cn(
                'cursor-pointer transition-colors',
                activeId === l.id ? 'bg-brand-soft' : 'hover:bg-brand-tint',
                l.stage === 'lost' && 'opacity-70',
              )}
            >
              {chonNhieu ? (
                <Td onClick={(e) => e.stopPropagation()} className="w-10">
                  <input
                    type="checkbox"
                    aria-label={t('lead.bang.chon', { ten: l.khachHang.hoTen })}
                    checked={selectedIds.includes(l.id)}
                    onChange={() => onToggle(l.id)}
                    className="h-4 w-4 accent-brand"
                  />
                </Td>
              ) : null}
              <Td>
                <div className="flex items-center gap-2.5">
                  <AnhDaiDien ten={l.khachHang.hoTen} />
                  <div className="min-w-0">
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpen(l.id);
                      }}
                      className="block max-w-[200px] truncate text-left font-semibold text-ink hover:text-brand"
                    >
                      {l.khachHang.hoTen}
                    </button>
                    <div className="truncate text-xs text-muted">
                      {l.khachHang.maKhach}
                      {hienClb || !l.locationId ? ` · ${l.locationTen ?? t('lead.chuaGanClb')}` : ''}
                      {l.loaiCoHoi !== 'new_sale' ? ` · ${t(`lead.coHoi.${l.loaiCoHoi}`)}` : ''}
                    </div>
                  </div>
                </div>
              </Td>
              <Td>
                <LienHe khach={l.khachHang} gon />
              </Td>
              <Td className="max-w-[170px]">
                <NguonBadge nguon={l.nguon} chiTiet={l.nguonChiTiet?.ten} />
              </Td>
              <Td className="max-w-[220px]">
                {l.nhuCau ? (
                  <div className="line-clamp-2 text-xs text-ink" title={l.nhuCau}>
                    {l.nhuCau}
                  </div>
                ) : (
                  <span className="text-xs text-muted">—</span>
                )}
                {l.dichVuQuanTamTen ? (
                  <div className="mt-0.5 text-[11px] font-medium text-brand-ink">{l.dichVuQuanTamTen}</div>
                ) : null}
              </Td>
              <Td>
                <div className="flex items-center gap-1">
                  <StagePill stage={l.stage} laHoiVien={l.laHoiVien} />
                  {lech.length ? (
                    <span title={lech.map((k) => t(k)).join(' · ')} className="inline-flex">
                      <AlertTriangle className="h-3.5 w-3.5 text-bad" aria-hidden />
                      <span className="sr-only">{lech.map((k) => t(k)).join(' · ')}</span>
                    </span>
                  ) : null}
                </div>
                <TienTrinhMini lead={l} />
              </Td>
              <Td>
                <SaleTen lead={l} />
              </Td>
              <Td className="max-w-[210px]">
                <ViecKeTiepText lead={l} now={now} />
              </Td>
              <Td align="right" className="whitespace-nowrap text-xs text-muted">
                {t(cq.khoa, cq.thamSo)}
              </Td>
            </tr>
          );
        })}
      </tbody>
    </Table>
  );
}
