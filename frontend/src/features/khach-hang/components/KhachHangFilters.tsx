import { X } from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useDanhMucNguon } from '@/features/lead/hooks/useLead';

/* Bộ lọc màn Khách hàng (04/11/2026). Thuần trình bày, trừ danh mục nguồn tự tải.
   CLB lấy từ thanh trên như các màn khác, không lặp lại ở đây. */

export interface KhachHangFilterValue {
  hoiVien?: 'co' | 'chua';
  nguonId?: string;
  sdt?: 'co' | 'thieu';
  /** yyyy-mm-dd — ngày tạo hồ sơ, hai đầu tính cả. */
  taoTu?: string;
  taoDen?: string;
}

export function dangLocKhachHang(v: KhachHangFilterValue): boolean {
  return Boolean(v.hoiVien || v.nguonId || v.sdt || v.taoTu || v.taoDen);
}

interface Props {
  value: KhachHangFilterValue;
  onChange: (value: KhachHangFilterValue) => void;
}

const O_CHON = 'field h-9 py-1.5 text-sm';

export function KhachHangFilters({ value, onChange }: Props) {
  const t = useT();
  /* Không tải được danh mục nguồn (mất mạng, không có quyền) thì chỉ ẩn ô lọc nguồn. */
  const nguon = useDanhMucNguon(true);
  const dsNguon = nguon.data?.nguon ?? [];
  const doi = (patch: Partial<KhachHangFilterValue>) => onChange({ ...value, ...patch });

  return (
    <div className="flex flex-wrap items-center gap-2">
      <select
        aria-label={t('khachHang.loc.hoiVien')}
        value={value.hoiVien ?? ''}
        onChange={(e) => doi({ hoiVien: (e.target.value || undefined) as KhachHangFilterValue['hoiVien'] })}
        className={`${O_CHON} w-48`}
      >
        <option value="">{t('khachHang.loc.hoiVien.tatCa')}</option>
        <option value="co">{t('khachHang.loc.hoiVien.co')}</option>
        <option value="chua">{t('khachHang.loc.hoiVien.chua')}</option>
      </select>

      {dsNguon.length > 0 ? (
        <select
          aria-label={t('khachHang.loc.nguon')}
          value={value.nguonId ?? ''}
          onChange={(e) => doi({ nguonId: e.target.value || undefined })}
          className={`${O_CHON} w-44`}
        >
          <option value="">{t('khachHang.loc.nguon.tatCa')}</option>
          {dsNguon.map((n) => (
            <option key={n.id} value={n.id}>
              {n.ten}
            </option>
          ))}
        </select>
      ) : null}

      <select
        aria-label={t('khachHang.loc.sdt')}
        value={value.sdt ?? ''}
        onChange={(e) => doi({ sdt: (e.target.value || undefined) as KhachHangFilterValue['sdt'] })}
        className={`${O_CHON} w-40`}
      >
        <option value="">{t('khachHang.loc.sdt.tatCa')}</option>
        <option value="co">{t('khachHang.loc.sdt.co')}</option>
        <option value="thieu">{t('khachHang.loc.sdt.thieu')}</option>
      </select>

      <label className="flex items-center gap-1 text-xs text-muted">
        {t('khachHang.loc.taoTu')}
        <input
          type="date"
          value={value.taoTu ?? ''}
          max={value.taoDen || undefined}
          onChange={(e) => doi({ taoTu: e.target.value || undefined })}
          className={`${O_CHON} w-36`}
        />
      </label>
      <label className="flex items-center gap-1 text-xs text-muted">
        {t('khachHang.loc.den')}
        <input
          type="date"
          value={value.taoDen ?? ''}
          min={value.taoTu || undefined}
          onChange={(e) => doi({ taoDen: e.target.value || undefined })}
          className={`${O_CHON} w-36`}
        />
      </label>

      {dangLocKhachHang(value) ? (
        <Button variant="ghost" className="h-9" onClick={() => onChange({})}>
          <X className="h-3.5 w-3.5" aria-hidden />
          {t('khachHang.loc.xoaLoc')}
        </Button>
      ) : null}
    </div>
  );
}
