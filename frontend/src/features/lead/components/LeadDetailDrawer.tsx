'use client';

import { useState } from 'react';
import { AlertTriangle, AtSign, Phone } from 'lucide-react';
import { Drawer, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { kiemTraLech } from '../flow';
import { useLeadDetail } from '../hooks/useLead';
import type { DanhMucLead } from '../types';
import { DongThoiGian } from './chi-tiet/DongThoiGian';
import { HoSoKhach } from './chi-tiet/HoSoKhach';
import { TienTrinhLead } from './chi-tiet/TienTrinhLead';
import { LeadDetailSidePanel } from './LeadDetailSidePanel';
import { AnhDaiDien, NguonBadge, StagePill, useBayGio } from './NhanLead';

/* Chi tiết một lead: đầu trang (khách + liên hệ + bước), tiến trình 7 bước,
   cảnh báo lệch dữ liệu, rồi hai cột — trái là Dòng thời gian / Hồ sơ, phải là
   Bước tiếp theo + bằng chứng. Màn hẹp thì cột phải lên trước vì đó là việc
   cần làm. */

type Tab = 'dong-thoi-gian' | 'ho-so';

interface Props {
  leadId: string | null;
  onClose: () => void;
  danhMuc?: DanhMucLead;
  onGiaoSale: (leadId: string, saleHienTai?: string) => void;
  onMoLead: (id: string) => void;
}

export function LeadDetailDrawer({ leadId, onClose, danhMuc, onGiaoSale, onMoLead }: Props) {
  const t = useT();
  const now = useBayGio();
  const q = useLeadDetail(leadId);
  const [tab, setTab] = useState<Tab>('dong-thoi-gian');
  const lead = q.data && q.data.id === leadId ? q.data : undefined;
  const lech = lead ? kiemTraLech(lead) : [];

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
                <div role="tablist" className="mb-3 flex gap-1 border-b border-line">
                  {(['dong-thoi-gian', 'ho-so'] as const).map((id) => (
                    <button
                      key={id}
                      role="tab"
                      type="button"
                      aria-selected={tab === id}
                      onClick={() => setTab(id)}
                      className={cn(
                        '-mb-px border-b-2 px-3 py-2 text-sm font-semibold transition-colors',
                        tab === id ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
                      )}
                    >
                      {t(`lead.chiTiet.tab.${id}`)}
                    </button>
                  ))}
                </div>
                {tab === 'dong-thoi-gian' ? (
                  <DongThoiGian key={lead.id} lead={lead} now={now} />
                ) : (
                  <HoSoKhach key={lead.id} lead={lead} danhMuc={danhMuc} />
                )}
              </div>
              <aside className="order-1 lg:order-2">
                <LeadDetailSidePanel
                  key={lead.id}
                  lead={lead}
                  danhMuc={danhMuc}
                  onGiaoSale={() => onGiaoSale(lead.id, lead.saleId)}
                  onMoLead={onMoLead}
                />
              </aside>
            </div>
          </div>
        ) : null}
      </QueryState>
    </Drawer>
  );
}
