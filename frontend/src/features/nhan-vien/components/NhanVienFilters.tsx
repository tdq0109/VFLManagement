'use client';

import { Search } from 'lucide-react';
import { ThanhLoc } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ROLE_KHOA, ROLE_ORDER, type Role } from '@/lib/auth/permissions';
import { NHAN_VIEN_STATUS_KHOA, NHAN_VIEN_STATUS_ORDER, type BoPhan, type NhanVienStatus } from '../types';

/* Thanh lọc danh bạ: tìm (tên / mã / SĐT / email), Chức vụ, Bộ phận, Trạng
   thái. Bộ phận chỉ liệt kê bộ phận đang dùng, kèm "Chưa gán bộ phận" ('none')
   để tìm người còn sót. Không truyền `boPhan` thì ẩn ô Bộ phận. */

export interface NhanVienFilterValue {
  search: string;
  vaiTro?: Role;
  trangThai?: NhanVienStatus;
  /** id bộ phận, hoặc 'none' = chưa gán. */
  boPhanId?: string;
}

interface Props {
  value: NhanVienFilterValue;
  onChange: (value: NhanVienFilterValue) => void;
  boPhan?: readonly BoPhan[];
}

export function NhanVienFilters({ value, onChange, boPhan }: Props) {
  const t = useT();
  return (
    <ThanhLoc
      className="min-w-0"
      soDangLoc={[value.vaiTro, value.boPhanId, value.trangThai].filter(Boolean).length}
      tim={
        <div className="relative w-full sm:w-72">
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
          <input
            type="search"
            aria-label={t('nhanVien.timKiem')}
            placeholder={t('nhanVien.timKiem')}
            value={value.search}
            onChange={(e) => onChange({ ...value, search: e.target.value })}
            className="field w-full pl-8"
          />
        </div>
      }
    >

      <select
        aria-label={t('nhanVien.chucVu')}
        value={value.vaiTro ?? ''}
        onChange={(e) => onChange({ ...value, vaiTro: e.target.value ? (e.target.value as Role) : undefined })}
        className="field w-auto min-w-36"
      >
        <option value="">{t('nhanVien.moiChucVu')}</option>
        {ROLE_ORDER.map((r) => (
          <option key={r} value={r}>
            {t(ROLE_KHOA[r])}
          </option>
        ))}
      </select>

      {boPhan ? (
        <select
          aria-label={t('nhanSu.ds.boPhan')}
          value={value.boPhanId ?? ''}
          onChange={(e) => onChange({ ...value, boPhanId: e.target.value || undefined })}
          className="field w-auto min-w-36"
        >
          <option value="">{t('nhanSu.ds.moiBoPhan')}</option>
          {boPhan
            .filter((b) => b.dangDung)
            .map((b) => (
              <option key={b.id} value={b.id}>
                {b.ten}
                {b.locationName ? ` · ${b.locationName}` : ''}
              </option>
            ))}
          <option value="none">{t('nhanSu.ds.chuaGanBoPhan')}</option>
        </select>
      ) : null}

      <select
        aria-label={t('chung.trangThai')}
        value={value.trangThai ?? ''}
        onChange={(e) =>
          onChange({ ...value, trangThai: e.target.value ? (e.target.value as NhanVienStatus) : undefined })
        }
        className="field w-auto min-w-36"
      >
        <option value="">{t('chung.moiTrangThai')}</option>
        {NHAN_VIEN_STATUS_ORDER.map((s) => (
          <option key={s} value={s}>
            {t(NHAN_VIEN_STATUS_KHOA[s])}
          </option>
        ))}
      </select>
    </ThanhLoc>
  );
}
