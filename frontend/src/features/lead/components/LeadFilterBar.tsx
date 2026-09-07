'use client';

import { Calendar, Copy, Plus } from 'lucide-react';
import { cn } from '@/lib/utils';
import type { BoLocLead, GiaiDoanLead, LocThongMinh } from '../types';
import { GIAI_DOAN_LIST } from '../types';
import { MOCK_SALES_STAFF } from '../mockData';

interface Props {
  value: BoLocLead;
  onChange: (next: BoLocLead) => void;
  onThemLead: () => void;
  onLoc: () => void;
  onNhapExcel: () => void;
}

const SMART_FILTERS: { id: LocThongMinh; label: string; icon?: boolean }[] = [
  { id: 'tat-ca', label: 'Tất cả' },
  { id: 'thieu-sdt', label: 'Thiếu SĐT' },
  { id: 'nguoi-30-ngay', label: 'Nguội >30 ngày' },
  { id: 'chua-gan-clb', label: 'Chưa gán CLB' },
  { id: 'chua-gan-nv', label: 'Chưa gán nhân viên' },
  { id: 'trung-lap', label: 'Trùng lặp', icon: true },
];

export function LeadFilterBar({
  value,
  onChange,
  onThemLead,
  onLoc,
  onNhapExcel,
}: Props) {
  const activeSmart = value.locThongMinh ?? 'tat-ca';
  const cheDoXem = value.cheDoXem ?? 'danh-sach';

  return (
    <div className="space-y-3 pt-1">
      {/* Row 1: Filters row with top labels */}
      <div className="flex flex-wrap items-end gap-2.5 text-xs">
        {/* Tìm kiếm */}
        <div className="space-y-1 min-w-[170px] flex-1 sm:flex-initial">
          <label className="block text-[11px] font-medium text-muted">
            Tìm kiếm (tên / SĐT / email)
          </label>
          <input
            type="text"
            placeholder="Nhập rồi Enter..."
            value={value.search ?? ''}
            onChange={(e) => onChange({ ...value, search: e.target.value })}
            className="w-full rounded-control border border-line bg-white px-2.5 py-1.5 text-xs text-ink placeholder:text-muted focus:border-amber-400 focus:outline-none"
          />
        </div>

        {/* Giai đoạn */}
        <div className="space-y-1 w-28">
          <label className="block text-[11px] font-medium text-muted">Giai đoạn</label>
          <select
            value={value.giaiDoan ?? ''}
            onChange={(e) =>
              onChange({
                ...value,
                giaiDoan: e.target.value ? (e.target.value as GiaiDoanLead) : undefined,
              })
            }
            className="w-full rounded-control border border-line bg-white px-2 py-1.5 text-xs text-ink focus:border-amber-400 focus:outline-none"
          >
            <option value="">Tất cả</option>
            {GIAI_DOAN_LIST.map((g) => (
              <option key={g.id} value={g.id}>
                {g.label}
              </option>
            ))}
          </select>
        </div>

        {/* CLB */}
        <div className="space-y-1 w-32">
          <label className="block text-[11px] font-medium text-muted">CLB</label>
          <select
            value={value.locationId ?? ''}
            onChange={(e) =>
              onChange({ ...value, locationId: e.target.value ? e.target.value : undefined })
            }
            className="w-full rounded-control border border-line bg-white px-2 py-1.5 text-xs text-ink focus:border-amber-400 focus:outline-none"
          >
            <option value="">Tất cả</option>
            <option value="loc-01">VFL Ecopark</option>
            <option value="loc-02">VFL Quận 7</option>
            <option value="loc-03">VFL Cầu Giấy</option>
          </select>
        </div>

        {/* Nhân viên */}
        <div className="space-y-1 w-36">
          <label className="block text-[11px] font-medium text-muted">Nhân viên</label>
          <select
            value={value.nhanVienId ?? ''}
            onChange={(e) =>
              onChange({ ...value, nhanVienId: e.target.value ? e.target.value : undefined })
            }
            className="w-full rounded-control border border-line bg-white px-2 py-1.5 text-xs text-ink focus:border-amber-400 focus:outline-none"
          >
            <option value="">Tất cả</option>
            {MOCK_SALES_STAFF.map((nv) => (
              <option key={nv.id} value={nv.id}>
                {nv.ten}
              </option>
            ))}
          </select>
        </div>

        {/* Vùng */}
        <div className="space-y-1 w-28">
          <label className="block text-[11px] font-medium text-muted">Vùng</label>
          <input
            type="text"
            placeholder="VD: Ecopark"
            value={value.vung ?? ''}
            onChange={(e) => onChange({ ...value, vung: e.target.value })}
            className="w-full rounded-control border border-line bg-white px-2 py-1.5 text-xs text-ink placeholder:text-muted focus:border-amber-400 focus:outline-none"
          />
        </div>

        {/* Từ ngày */}
        <div className="space-y-1 w-32">
          <label className="block text-[11px] font-medium text-muted">Từ ngày</label>
          <div className="relative">
            <input
              type="text"
              placeholder="dd-----yyyy"
              value={value.tuNgay ?? ''}
              onChange={(e) => onChange({ ...value, tuNgay: e.target.value })}
              className="w-full rounded-control border border-line bg-white pl-2 pr-7 py-1.5 text-xs text-ink placeholder:text-muted focus:border-amber-400 focus:outline-none"
            />
            <Calendar className="absolute right-2 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-muted pointer-events-none" />
          </div>
        </div>

        {/* Đến ngày */}
        <div className="space-y-1 w-32">
          <label className="block text-[11px] font-medium text-muted">Đến ngày</label>
          <div className="relative">
            <input
              type="text"
              placeholder="dd-----yyyy"
              value={value.denNgay ?? ''}
              onChange={(e) => onChange({ ...value, denNgay: e.target.value })}
              className="w-full rounded-control border border-line bg-white pl-2 pr-7 py-1.5 text-xs text-ink placeholder:text-muted focus:border-amber-400 focus:outline-none"
            />
            <Calendar className="absolute right-2 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-muted pointer-events-none" />
          </div>
        </div>

        {/* Chế độ xem Toggle: Danh sách / Lộ trình */}
        <div className="flex items-center rounded-control border border-line bg-white p-0.5 mb-0.5">
          <button
            type="button"
            onClick={() => onChange({ ...value, cheDoXem: 'danh-sach' })}
            className={cn(
              'rounded px-3 py-1 text-xs font-semibold transition',
              cheDoXem === 'danh-sach'
                ? 'bg-slate-900 text-white'
                : 'text-muted hover:text-ink',
            )}
          >
            Danh sách
          </button>
          <button
            type="button"
            onClick={() => onChange({ ...value, cheDoXem: 'lo-trinh' })}
            className={cn(
              'rounded px-3 py-1 text-xs font-medium transition',
              cheDoXem === 'lo-trinh'
                ? 'bg-slate-900 text-white font-semibold'
                : 'text-muted hover:text-ink',
            )}
          >
            Lộ trình
          </button>
        </div>

        {/* Nút Lọc & Nhập Excel */}
        <button
          type="button"
          onClick={onLoc}
          className="rounded-control border border-line bg-white px-3 py-1.5 text-xs text-ink hover:bg-slate-50 transition mb-0.5"
        >
          Lọc
        </button>

        <button
          type="button"
          onClick={onNhapExcel}
          className="rounded-control border border-line bg-white px-3 py-1.5 text-xs text-ink hover:bg-slate-50 transition mb-0.5"
        >
          Nhập Excel
        </button>
      </div>

      {/* Row 2: Nút + Lead mới vàng nổi bật */}
      <div>
        <button
          type="button"
          onClick={onThemLead}
          className="inline-flex items-center gap-1.5 rounded-full bg-amber-400 px-4 py-1.5 text-xs font-bold text-stone-900 shadow-xs hover:bg-amber-500 transition"
        >
          <Plus className="h-3.5 w-3.5 stroke-[2.5]" />
          <span>Lead mới</span>
        </button>
      </div>

      {/* Row 3: Lọc thông minh (Smart Filter chips) */}
      <div className="flex flex-wrap items-center gap-2 pt-1 text-xs">
        <span className="text-muted text-xs">Lọc thông minh:</span>
        <div className="flex flex-wrap items-center gap-1.5">
          {SMART_FILTERS.map((f) => {
            const isActive = activeSmart === f.id;
            return (
              <button
                key={f.id}
                type="button"
                onClick={() => onChange({ ...value, locThongMinh: f.id })}
                className={cn(
                  'inline-flex items-center gap-1 rounded-control px-2.5 py-1 text-xs font-medium transition border',
                  isActive
                    ? 'bg-amber-300 text-stone-900 border-amber-300 font-semibold'
                    : 'bg-white text-muted border-line hover:border-amber-300 hover:text-ink',
                )}
              >
                {f.icon ? <Copy className="h-3 w-3" /> : null}
                <span>{f.label}</span>
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}
