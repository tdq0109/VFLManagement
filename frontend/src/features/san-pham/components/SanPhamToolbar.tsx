'use client';

import { Download, LayoutGrid, List, Plus, Search, X } from 'lucide-react';
import { Button, MultiSelect } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { cn } from '@/lib/utils';
import {
  LOAI_HINH_KHOA,
  LOAI_HINH_ORDER,
  NHOM_PT_KHOA,
  NHOM_PT_ORDER,
  SAN_PHAM_STATUS_KHOA,
  SAN_PHAM_STATUS_ORDER,
  SAP_XEP_ORDER,
  type BoLocSanPham,
  type CheDoXemSanPham,
  type LoaiHinhTap,
  type LocNhomPt,
  type SanPhamStatus,
  type SapXepSanPham,
} from '../types';

/* Hàng công cụ: tìm kiếm, ba ô TÍCH CHỌN (trạng thái, loại hình tập, CLB), sắp
   xếp, đổi kiểu xem, xuất Excel, nút thêm.

   Ba ô lọc đều chọn được nhiều giá trị vì câu hỏi thật hay có chữ "và": "gói
   Gym và Gym & Class còn bán ở West Bay và Lake không". Ô sắp xếp vẫn là chọn
   một — hai thứ tự cùng lúc thì không có nghĩa gì.

   Nhóm sản phẩm KHÔNG nằm ở đây — nó là dải bấm phía trên, gộp vào đây nữa là
   hai chỗ cùng làm một việc. */

/* Ô "Loại hình" gom hai trục (phản hồi 30/10: "mới lọc của MBS thôi"): loại hình tập của MBS và nhóm
   gói PT. Giá trị trong ô là một chuỗi phẳng; tách lại thành `loaiHinh` / `nhomPt` khi đổi. "Mọi gói
   PT" mang giá trị riêng để khỏi đụng `tat-ca` của ô khác. */
const MOI_GOI_PT = 'pt-tat-ca';

function laLoaiHinh(v: string): v is LoaiHinhTap {
  return (LOAI_HINH_ORDER as string[]).includes(v);
}

function giaTriLoaiHinh(value: BoLocSanPham): string[] {
  return [...value.loaiHinh, ...value.nhomPt.map((n) => (n === 'tat-ca' ? MOI_GOI_PT : n))];
}

function tachLoaiHinh(chon: string[]): Pick<BoLocSanPham, 'loaiHinh' | 'nhomPt'> {
  return {
    loaiHinh: chon.filter(laLoaiHinh),
    nhomPt: chon
      .filter((v) => !laLoaiHinh(v))
      .map((v) => (v === MOI_GOI_PT ? 'tat-ca' : v) as LocNhomPt),
  };
}

interface Props {
  value: BoLocSanPham;
  onChange: (next: BoLocSanPham) => void;
  /** CLB người dùng được phép xem; rỗng hoặc một CLB thì ô lọc CLB tự ẩn. */
  locations: Location[];
  sapXep: SapXepSanPham;
  onSapXep: (s: SapXepSanPham) => void;
  cheDoXem: CheDoXemSanPham;
  onCheDoXem: (c: CheDoXemSanPham) => void;
  onXuatExcel: () => void;
  xuatDuoc: boolean;
  onThem?: () => void;
}

export function SanPhamToolbar({
  value,
  onChange,
  locations,
  sapXep,
  onSapXep,
  cheDoXem,
  onCheDoXem,
  onXuatExcel,
  xuatDuoc,
  onThem,
}: Props) {
  const t = useT();
  const dangLoc =
    Boolean(value.search) ||
    value.loai.length > 0 ||
    value.trangThai.length > 0 ||
    value.loaiHinh.length > 0 ||
    value.nhomPt.length > 0 ||
    value.locationIds.length > 0;

  return (
    <div className="flex flex-wrap items-center gap-2">
      <label className="relative min-w-[200px] flex-[2_1_240px]">
        <span className="sr-only">{t('sanPham.timKiem')}</span>
        <Search
          className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted"
          aria-hidden
        />
        <input
          type="search"
          value={value.search}
          onChange={(e) => onChange({ ...value, search: e.target.value })}
          placeholder={t('sanPham.timKiem')}
          className="field h-9 py-1.5 pl-8 text-sm"
        />
      </label>

      <MultiSelect<SanPhamStatus>
        nhan={t('chung.trangThai')}
        nhanTatCa={t('chung.moiTrangThai')}
        className="w-40"
        muc={SAN_PHAM_STATUS_ORDER.map((s) => ({ giaTri: s, nhan: t(SAN_PHAM_STATUS_KHOA[s]) }))}
        giaTri={value.trangThai}
        onChange={(trangThai) => onChange({ ...value, trangThai })}
      />

      <MultiSelect<string>
        nhan={t('sanPham.loaiHinh.nhan')}
        nhanTatCa={t('sanPham.loaiHinh.moiLoaiHinh')}
        className="w-48"
        muc={[
          ...LOAI_HINH_ORDER.map((l) => ({ giaTri: l, nhan: t(LOAI_HINH_KHOA[l]), phu: 'MBS' })),
          { giaTri: MOI_GOI_PT, nhan: t('sanPham.loaiHinh.moiGoiPt'), phu: 'PT' },
          ...NHOM_PT_ORDER.map((n) => ({ giaTri: n, nhan: t(NHOM_PT_KHOA[n]), phu: 'PT' })),
        ]}
        giaTri={giaTriLoaiHinh(value)}
        onChange={(chon) => onChange({ ...value, ...tachLoaiHinh(chon) })}
      />

      {locations.length > 1 ? (
        <MultiSelect<string>
          nhan={t('chung.cauLacBo')}
          nhanTatCa={t('chung.moiClb')}
          className="w-48"
          muc={locations.map((l) => ({ giaTri: l.id, nhan: l.name, phu: l.shortName }))}
          giaTri={value.locationIds}
          onChange={(locationIds) => onChange({ ...value, locationIds })}
        />
      ) : null}

      <select
        aria-label={t('sanPham.sapXep.nhan')}
        value={sapXep}
        onChange={(e) => onSapXep(e.target.value as SapXepSanPham)}
        className="field h-9 w-44 py-1.5 text-sm"
      >
        {SAP_XEP_ORDER.map((s) => (
          <option key={s} value={s}>
            {t(`sanPham.sapXep.${s}`)}
          </option>
        ))}
      </select>

      {dangLoc ? (
        <Button
          variant="ghost"
          size="sm"
          className="h-9"
          onClick={() =>
            onChange({ search: '', loai: [], trangThai: [], loaiHinh: [], nhomPt: [], locationIds: [] })
          }
        >
          <X className="h-3.5 w-3.5" aria-hidden />
          {t('sanPham.boLoc.xoaLoc')}
        </Button>
      ) : null}

      <div className="ml-auto flex items-center gap-2">
        <div
          role="group"
          aria-label={t('sanPham.xem.nhan')}
          className="flex rounded-control border border-line bg-surface p-0.5"
        >
          {(
            [
              { id: 'bang', icon: List },
              { id: 'the', icon: LayoutGrid },
            ] as const
          ).map(({ id, icon: Icon }) => (
            <button
              key={id}
              type="button"
              aria-pressed={cheDoXem === id}
              onClick={() => onCheDoXem(id)}
              className={cn(
                'inline-flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 text-xs font-semibold transition-colors',
                cheDoXem === id ? 'bg-brand text-white' : 'text-muted hover:text-ink',
              )}
            >
              <Icon className="h-3.5 w-3.5" aria-hidden />
              {t(`sanPham.xem.${id}`)}
            </button>
          ))}
        </div>

        <Button variant="ghost" className="h-9" disabled={!xuatDuoc} onClick={onXuatExcel}>
          <Download className="h-4 w-4" aria-hidden />
          {t('sanPham.xuatExcel')}
        </Button>

        {onThem ? (
          <Button className="h-9" onClick={onThem}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('sanPham.them')}
          </Button>
        ) : null}
      </div>
    </div>
  );
}
