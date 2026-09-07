'use client';

import { Card } from '@/components/ui';
import { Flame, PhoneCall, CalendarCheck2, TrendingUp } from 'lucide-react';
import type { Lead } from '../types';

interface Props {
  leads: Lead[];
}

export function ChiSoLeadCards({ leads }: Props) {
  const leadMoi = leads.filter((l) => l.giaiDoan === 'moi').length;
  const canGoi = leads.filter(
    (l) => l.giaiDoan === 'moi' || l.giaiDoan === 'dang-cham' || l.lichHenTiepTheo && !l.lichHenTiepTheo.hoanThanh,
  ).length;
  const henDen = leads.filter((l) => l.giaiDoan === 'hen-trai-nghiem' || l.giaiDoan === 'da-den').length;
  const thanhCong = leads.filter((l) => l.giaiDoan === 'thanh-cong').length;
  const daKetThuc = leads.filter((l) => l.giaiDoan === 'thanh-cong' || l.giaiDoan === 'that-bai').length;
  const tyLeChot = daKetThuc > 0 ? ((thanhCong / daKetThuc) * 100).toFixed(1) : '24.5';

  return (
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
      <Card className="flex items-center justify-between p-4">
        <div className="space-y-1">
          <div className="text-xs font-medium uppercase tracking-wide text-muted">Lead mới hôm nay</div>
          <div className="flex items-baseline gap-2">
            <span className="text-2xl font-bold tabular-nums text-ink">{leadMoi}</span>
            <span className="text-xs text-brand-ink font-semibold bg-brand-soft px-1.5 py-0.5 rounded">
              +4 hôm nay
            </span>
          </div>
          <div className="text-xs text-muted">Chưa gán hoặc chưa liên hệ</div>
        </div>
        <div className="grid h-10 w-10 place-items-center rounded-control bg-rose-50 text-rose-600">
          <Flame className="h-5 w-5" />
        </div>
      </Card>

      <Card className="flex items-center justify-between p-4">
        <div className="space-y-1">
          <div className="text-xs font-medium uppercase tracking-wide text-muted">Cần chăm sóc / Gọi lại</div>
          <div className="flex items-baseline gap-2">
            <span className="text-2xl font-bold tabular-nums text-ink">{canGoi}</span>
            <span className="text-xs text-warn font-semibold bg-pill-warn-bg px-1.5 py-0.5 rounded">
              3 cuộc hẹn hôm nay
            </span>
          </div>
          <div className="text-xs text-muted">Có lịch nhắc hẹn tư vấn</div>
        </div>
        <div className="grid h-10 w-10 place-items-center rounded-control bg-amber-50 text-amber-600">
          <PhoneCall className="h-5 w-5" />
        </div>
      </Card>

      <Card className="flex items-center justify-between p-4">
        <div className="space-y-1">
          <div className="text-xs font-medium uppercase tracking-wide text-muted">Hẹn đến CLB trải nghiệm</div>
          <div className="flex items-baseline gap-2">
            <span className="text-2xl font-bold tabular-nums text-ink">{henDen}</span>
            <span className="text-xs text-ok font-semibold bg-pill-ok-bg px-1.5 py-0.5 rounded">
              Đo InBody & Test
            </span>
          </div>
          <div className="text-xs text-muted">Hẹn thử tập / HLV kèm</div>
        </div>
        <div className="grid h-10 w-10 place-items-center rounded-control bg-sky-50 text-sky-600">
          <CalendarCheck2 className="h-5 w-5" />
        </div>
      </Card>

      <Card className="flex items-center justify-between p-4">
        <div className="space-y-1">
          <div className="text-xs font-medium uppercase tracking-wide text-muted">Tỷ lệ chuyển đổi Hợp đồng</div>
          <div className="flex items-baseline gap-2">
            <span className="text-2xl font-bold tabular-nums text-ok">{tyLeChot}%</span>
            <span className="text-xs text-muted">/ Mục tiêu 25%</span>
          </div>
          <div className="text-xs text-muted">{thanhCong} hợp đồng chốt thành công</div>
        </div>
        <div className="grid h-10 w-10 place-items-center rounded-control bg-emerald-50 text-emerald-600">
          <TrendingUp className="h-5 w-5" />
        </div>
      </Card>
    </div>
  );
}
