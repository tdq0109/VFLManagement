'use client';

import { Button } from '@/components/ui';
import { Download, Kanban, List, Plus, Search, Sparkles } from 'lucide-react';
import type { BoLocLead, GiaiDoanLead, NguonLead } from '../types';
import { GIAI_DOAN_LIST } from '../types';
import { MOCK_SALES_STAFF } from '../mockData';

export type CheDoXem = 'kanban' | 'table';

interface Props {
  value: BoLocLead;
  cheDoXem: CheDoXem;
  selectedCount: number;
  onChange: (next: BoLocLead) => void;
  onDoiCheDoXem: (cheDo: CheDoXem) => void;
  onThemLead: () => void;
  onMoChiaBai: () => void;
  onXuatExcel: () => void;
}

export function LeadFilters({
  value,
  cheDoXem,
  selectedCount,
  onChange,
  onDoiCheDoXem,
  onThemLead,
  onMoChiaBai,
  onXuatExcel,
}: Props) {
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3">
        {/* Search & Select Filters */}
        <div className="flex flex-wrap items-center gap-2 flex-1 min-w-[280px]">
          <div className="relative flex-1 min-w-[200px] max-w-sm">
            <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 h-4 w-4 text-muted" />
            <input
              type="text"
              placeholder="Tìm theo Tên hoặc Số điện thoại..."
              value={value.search ?? ''}
              onChange={(e) => onChange({ ...value, search: e.target.value })}
              className="field pl-8 h-9 text-sm"
            />
          </div>

          <select
            value={value.nguon ?? ''}
            onChange={(e) =>
              onChange({ ...value, nguon: e.target.value ? (e.target.value as NguonLead) : undefined })
            }
            className="field w-36 h-9 text-sm"
          >
            <option value="">Tất cả nguồn</option>
            <option value="facebook">Facebook Ads</option>
            <option value="tiktok">TikTok</option>
            <option value="walk-in">Vãng lai (Walk-in)</option>
            <option value="hotline">Hotline / Zalo</option>
            <option value="gioi-thieu">Giới thiệu</option>
          </select>

          <select
            value={value.giaiDoan ?? ''}
            onChange={(e) =>
              onChange({
                ...value,
                giaiDoan: e.target.value ? (e.target.value as GiaiDoanLead) : undefined,
              })
            }
            className="field w-40 h-9 text-sm"
          >
            <option value="">Tất cả giai đoạn</option>
            {GIAI_DOAN_LIST.map((g) => (
              <option key={g.id} value={g.id}>
                {g.label}
              </option>
            ))}
          </select>

          <select
            value={value.nhanVienId ?? ''}
            onChange={(e) =>
              onChange({
                ...value,
                nhanVienId: e.target.value ? e.target.value : undefined,
              })
            }
            className="field w-44 h-9 text-sm"
          >
            <option value="">Tất cả nhân viên</option>
            <option value="chua-gan">Chưa có người phụ trách</option>
            {MOCK_SALES_STAFF.map((nv) => (
              <option key={nv.id} value={nv.id}>
                {nv.ten}
              </option>
            ))}
          </select>
        </div>

        {/* Right side controls */}
        <div className="flex items-center gap-2">
          {/* View switcher */}
          <div className="flex items-center rounded-control border border-line bg-white p-0.5">
            <button
              type="button"
              onClick={() => onDoiCheDoXem('kanban')}
              className={`flex items-center gap-1 rounded-control px-2.5 py-1 text-xs font-semibold transition ${
                cheDoXem === 'kanban'
                  ? 'bg-brand-soft text-brand-ink'
                  : 'text-muted hover:text-ink'
              }`}
              title="Chế độ Phễu Kanban"
            >
              <Kanban className="h-3.5 w-3.5" />
              <span>Phễu</span>
            </button>
            <button
              type="button"
              onClick={() => onDoiCheDoXem('table')}
              className={`flex items-center gap-1 rounded-control px-2.5 py-1 text-xs font-semibold transition ${
                cheDoXem === 'table'
                  ? 'bg-brand-soft text-brand-ink'
                  : 'text-muted hover:text-ink'
              }`}
              title="Chế độ Bảng danh sách"
            >
              <List className="h-3.5 w-3.5" />
              <span>Bảng</span>
            </button>
          </div>

          <Button variant="ghost" onClick={onMoChiaBai} className="h-9 text-xs">
            <Sparkles className="h-3.5 w-3.5 text-amber-500" />
            <span>Chia bài {selectedCount > 0 ? `(${selectedCount})` : ''}</span>
          </Button>

          <Button variant="ghost" onClick={onXuatExcel} className="h-9 text-xs">
            <Download className="h-3.5 w-3.5" />
            <span className="hidden sm:inline">Xuất</span>
          </Button>

          <Button onClick={onThemLead} className="h-9 text-xs">
            <Plus className="h-4 w-4" />
            <span>Tiếp nhận Lead</span>
          </Button>
        </div>
      </div>
    </div>
  );
}
