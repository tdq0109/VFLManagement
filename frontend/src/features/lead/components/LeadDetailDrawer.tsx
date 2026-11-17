'use client';

import { useState } from 'react';
import { AlertTriangle, AtSign, Phone } from 'lucide-react';
import { Drawer, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { kiemTraLech } from '../flow';
import { tinhDayDu } from '../hoSoMoRong';
import { useLeadDetail } from '../hooks/useLead';
import type { DanhMucLead } from '../types';
import { DongThoiGian } from './chi-tiet/DongThoiGian';
import { HoSoXem } from './chi-tiet/HoSoXem';
import { LichSuThayDoi } from './chi-tiet/LichSuThayDoi';
import { HopThaoTac, type ThaoTacDangMo } from './chi-tiet/ThaoTacLead';
import { TienTrinhLead } from './chi-tiet/TienTrinhLead';
import { LeadDetailSidePanel } from './LeadDetailSidePanel';
import { AnhDaiDien, NguonBadge, StagePill, useBayGio } from './NhanLead';

/* Chi tiết một lead: đầu trang (khách + liên hệ + bước), tiến trình 7 bước,
   dòng nguồn · dịch vụ · nhu cầu, cảnh báo lệch dữ liệu, rồi hai cột:

     trái  — tab Dòng thời gian (ô ghi chăm sóc ngay trên cùng) · Hồ sơ khách
             (chỉ xem, nút "Sửa hồ sơ" mở hộp thoại) · Lịch sử thay đổi
     phải  — Bước tiếp theo: lời nhắc + NÚT BƯỚC CHÍNH + các đường rẽ dạng chip
             ("Không đăng ký" luôn ở cuối), rồi phụ trách và dữ liệu thực tế.

   Mỗi bước mở form trong hộp thoại riêng (HopThaoTac). Màn hẹp thì cột phải
   lên trước vì đó là việc cần làm. */

const TABS = ['dong-thoi-gian', 'ho-so', 'lich-su'] as const;
type Tab = (typeof TABS)[number];

interface Props {
  leadId: string | null;
  onClose: () => void;
  danhMuc?: DanhMucLead;
  /** Bỏ trống = người xem không giao/đổi sale được (màn Việc của tôi). */
  onGiaoSale?: (leadId: string, saleHienTai?: string) => void;
  onMoLead: (id: string) => void;
}

export function LeadDetailDrawer({ leadId, onClose, danhMuc, onGiaoSale, onMoLead }: Props) {
  const t = useT();
  const now = useBayGio();
  const q = useLeadDetail(leadId);
  const [tab, setTab] = useState<Tab>('dong-thoi-gian');
  const [thaoTac, setThaoTac] = useState<ThaoTacDangMo | null>(null);
  const [leadCuaThaoTac, setLeadCuaThaoTac] = useState<string | null>(leadId);
  const lead = q.data && q.data.id === leadId ? q.data : undefined;
  const lech = lead ? kiemTraLech(lead) : [];

  /* Mở lead khác (cơ hội mới, bấm dòng khác) thì bỏ hộp thoại đang mở. */
  if (leadCuaThaoTac !== leadId) {
    setLeadCuaThaoTac(leadId);
    setThaoTac(null);
  }

  return (
    <Drawer
      open={leadId !== null}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      className="max-w-5xl"
      title={
        lead ? (
          <span className="flex items-center gap-3">
            <AnhDaiDien ten={lead.khachHang.hoTen} className="h-10 w-10 text-sm" />
            <span className="min-w-0">
              <span className="flex flex-wrap items-center gap-2">
                <span className="truncate">{lead.khachHang.hoTen}</span>
                <StagePill stage={lead.stage} laHoiVien={lead.laHoiVien} />
              </span>
              <span className="mt-0.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs font-normal text-muted">
                <span>{lead.khachHang.maKhach}</span>
                <span>{lead.locationTen ?? t('lead.chuaGanClb')}</span>
                {lead.khachHang.soDienThoai ? (
                  <a href={`tel:${lead.khachHang.soDienThoai}`} className="inline-flex items-center gap-1 font-medium text-brand hover:underline">
                    <Phone className="h-3 w-3" aria-hidden />
                    {lead.khachHang.soDienThoai}
                  </a>
                ) : (
                  <span className="rounded bg-pill-warn-bg px-1.5 font-semibold text-pill-warn-fg">{t('lead.lienHe.chuaCoSo')}</span>
                )}
                {lead.khachHang.facebookUrl ? (
                  <a
                    href={lead.khachHang.facebookUrl.startsWith('http') ? lead.khachHang.facebookUrl : `https://${lead.khachHang.facebookUrl}`}
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex items-center gap-1 font-medium text-brand hover:underline"
                  >
                    <AtSign className="h-3 w-3" aria-hidden />
                    {t('lead.lienHe.facebook')}
                  </a>
                ) : null}
              </span>
            </span>
          </span>
        ) : (
          t('lead.chiTiet.tieuDe')
        )
      }
      description={lead ? undefined : t('state.dangTai')}
    >
      <VungNhap>
      <QueryState isLoading={!lead && q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {lead ? (
          <div className="space-y-4">
            <div className="rounded-card border border-line bg-bg/50 px-2 py-3">
              <TienTrinhLead lead={lead} now={now} />
            </div>

            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-muted">
              <span className="flex items-center gap-1.5">
                {t('lead.truong.nguon')}: <NguonBadge nguon={lead.nguon} />
                {lead.nguonChiTiet ? <span className="text-ink">{lead.nguonChiTiet.ten}</span> : null}
              </span>
              {lead.dichVuQuanTamTen ? (
                <span>
                  {t('lead.truong.dichVu')}: <b className="text-ink">{lead.dichVuQuanTamTen}</b>
                </span>
              ) : null}
              {lead.nhuCau ? (
                <span className="min-w-0 basis-full sm:basis-auto">
                  {t('lead.truong.nhuCau')}: <span className="text-ink">{lead.nhuCau}</span>
                </span>
              ) : null}
            </div>

            {lech.length ? (
              <div role="alert" className="flex gap-2 rounded-control border border-bad/30 bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
                <div>
                  <p className="font-semibold">{t('lead.lech.tieuDe')}</p>
                  <ul className="list-disc pl-4 text-xs">
                    {lech.map((k) => (
                      <li key={k}>{t(k)}</li>
                    ))}
                  </ul>
                </div>
              </div>
            ) : null}

            <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_340px]">
              <div className="order-2 min-w-0 lg:order-1">
                <div role="tablist" className="mb-3 flex gap-1 overflow-x-auto border-b border-line">
                  {TABS.map((id) => (
                    <button
                      key={id}
                      role="tab"
                      type="button"
                      aria-selected={tab === id}
                      onClick={() => setTab(id)}
                      className={cn(
                        '-mb-px shrink-0 border-b-2 px-3 py-2 text-sm font-semibold transition-colors',
                        tab === id ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
                      )}
                    >
                      {t(`lead.chiTiet.tab.${id}`)}
                      {id === 'ho-so' ? (
                        <span className="ml-1 text-xs font-normal tabular-nums text-muted">{tinhDayDu(lead).baoGia.phanTram}%</span>
                      ) : null}
                    </button>
                  ))}
                </div>
                {tab === 'dong-thoi-gian' ? (
                  <DongThoiGian key={lead.id} lead={lead} now={now} />
                ) : tab === 'ho-so' ? (
                  <HoSoXem lead={lead} danhMuc={danhMuc} onSua={(oDau) => setThaoTac({ id: 'sua-ho-so', oDau })} />
                ) : (
                  <LichSuThayDoi key={lead.id} leadId={lead.id} />
                )}
              </div>
              <aside className="order-1 lg:order-2">
                <LeadDetailSidePanel
                  key={lead.id}
                  lead={lead}
                  onMo={setThaoTac}
                  onGiaoSale={onGiaoSale ? () => onGiaoSale(lead.id, lead.saleId) : undefined}
                  onMoLead={onMoLead}
                  onGhiChamSoc={() => {
                    setTab('dong-thoi-gian');
                    /* Chờ tab dựng xong rồi đưa con trỏ vào ô nội dung. */
                    requestAnimationFrame(() => {
                      const o = document.getElementById('gcs-nd');
                      o?.scrollIntoView({ behavior: 'smooth', block: 'center' });
                      o?.focus();
                    });
                  }}
                />
              </aside>
            </div>
            <HopThaoTac lead={lead} danhMuc={danhMuc} dangMo={thaoTac} onDong={() => setThaoTac(null)} />
          </div>
        ) : null}
      </QueryState>
      </VungNhap>
    </Drawer>
  );
}
