import { Search, X } from 'lucide-react';
import { Button, NgayInput, ThanhLoc } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import {
  HOI_VIEN_STATUS_KHOA,
  HOI_VIEN_STATUS_ORDER,
  LOAI_GOI_LOC,
  TINH_TRANG_GOI_LOC,
  type HoiVienLocStatus,
  type LoaiGoiLoc,
  type TinhTrangGoiLoc,
} from '../types';

/* Thuần trình bày: nhận giá trị lọc và hàm đổi, không tự gọi API. CLB lấy từ thanh trên. */

export interface HoiVienFilterValue {
  search: string;
  trangThai?: HoiVienLocStatus;
  /** Tình trạng gói của hội viên (04/11/2026). */
  goi?: TinhTrangGoiLoc;
  loaiGoi?: LoaiGoiLoc;
  /** yyyy-mm-dd, theo ngày tham gia. */
  thamGiaTu?: string;
  thamGiaDen?: string;
}

export const HOI_VIEN_FILTER_TRONG: HoiVienFilterValue = { search: '' };

export function dangLocHoiVien(v: HoiVienFilterValue): boolean {
  return Boolean(v.search.trim() || v.trangThai || v.goi || v.loaiGoi || v.thamGiaTu || v.thamGiaDen);
}

interface Props {
  value: HoiVienFilterValue;
  onChange: (value: HoiVienFilterValue) => void;
}

const O_CHON = 'field h-9 py-1.5 text-sm';

export function HoiVienFilters({ value, onChange }: Props) {
  const t = useT();
  const doi = (patch: Partial<HoiVienFilterValue>) => onChange({ ...value, ...patch });
  const soDangLoc = [value.trangThai, value.goi, value.loaiGoi, value.thamGiaTu, value.thamGiaDen].filter(Boolean).length;
  return (
    <ThanhLoc
      soDangLoc={soDangLoc}
      tim={
        <div className="relative">
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" />
          <input
            type="search"
            placeholder={t('hoiVien.timKiem')}
            value={value.search}
            onChange={(e) => doi({ search: e.target.value })}
            className={`${O_CHON} w-64 pl-8`}
          />
        </div>
      }
      cuoi={
        dangLocHoiVien(value) ? (
          <Button variant="ghost" className="h-9" onClick={() => onChange(HOI_VIEN_FILTER_TRONG)}>
            <X className="h-3.5 w-3.5" aria-hidden />
            {t('hoiVien.loc.xoaLoc')}
          </Button>
        ) : null
      }
    >

      <select
        aria-label={t('chung.trangThai')}
        value={value.trangThai ?? ''}
        onChange={(e) => doi({ trangThai: e.target.value ? (e.target.value as HoiVienLocStatus) : undefined })}
        className={`${O_CHON} w-40`}
      >
        <option value="">{t('chung.moiTrangThai')}</option>
        {HOI_VIEN_STATUS_ORDER.map((s) => (
          <option key={s} value={s}>
            {t(HOI_VIEN_STATUS_KHOA[s])}
          </option>
        ))}
      </select>

      <select
        aria-label={t('hoiVien.loc.goi')}
        value={value.goi ?? ''}
        onChange={(e) => doi({ goi: e.target.value ? (e.target.value as TinhTrangGoiLoc) : undefined })}
        className={`${O_CHON} w-48`}
      >
        <option value="">{t('hoiVien.loc.goi.tatCa')}</option>
        {TINH_TRANG_GOI_LOC.map((g) => (
          <option key={g} value={g}>
            {t(`hoiVien.loc.goi.${g}`)}
          </option>
        ))}
      </select>

      <select
        aria-label={t('hoiVien.loc.loaiGoi')}
        value={value.loaiGoi ?? ''}
        onChange={(e) => doi({ loaiGoi: e.target.value ? (e.target.value as LoaiGoiLoc) : undefined })}
        className={`${O_CHON} w-40`}
      >
        <option value="">{t('hoiVien.loc.loaiGoi.tatCa')}</option>
        {LOAI_GOI_LOC.map((l) => (
          <option key={l} value={l}>
            {t(`hoiVien.loc.loaiGoi.${l}`)}
          </option>
        ))}
      </select>

      <label className="flex items-center gap-1 text-xs text-muted">
        {t('hoiVien.loc.thamGiaTu')}
        <NgayInput
          value={value.thamGiaTu ?? ''}
          max={value.thamGiaDen || undefined}
          onChange={(e) => doi({ thamGiaTu: e.target.value || undefined })}
          className={`${O_CHON} w-36`}
        />
      </label>
      <label className="flex items-center gap-1 text-xs text-muted">
        {t('hoiVien.loc.den')}
        <NgayInput
          value={value.thamGiaDen ?? ''}
          min={value.thamGiaTu || undefined}
          onChange={(e) => doi({ thamGiaDen: e.target.value || undefined })}
          className={`${O_CHON} w-36`}
        />
      </label>
    </ThanhLoc>
  );
}
