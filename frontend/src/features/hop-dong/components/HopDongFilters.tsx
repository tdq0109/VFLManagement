import { Search, X } from 'lucide-react';
import { Button, ThanhLoc } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { KhoangNgayGio, type KhoangNgayGioValue } from '@/components/loc/KhoangNgayGio';
import {
  MOC_LOC_HOP_DONG,
  THANH_TOAN_LOC_HOP_DONG,
  TRANG_THAI_HOP_DONG_KHOA,
  TRANG_THAI_HOP_DONG_ORDER,
  type MocLocHopDong,
  type ThanhToanLocHopDong,
  type TrangThaiHopDong,
} from '../types';

/* Thuần trình bày: nhận giá trị lọc và hàm đổi, không tự gọi API. CLB lấy từ thanh trên. */

export interface HopDongFilterValue extends KhoangNgayGioValue {
  search: string;
  trangThai?: TrangThaiHopDong;
  /** Mốc thời gian mà khoảng ngày / giờ áp vào (mặc định: ngày lập). */
  theo?: MocLocHopDong;
  loaiGoi?: 'hoi-vien' | 'pt';
  saleId?: string;
  thanhToan?: ThanhToanLocHopDong;
}

export const HOP_DONG_FILTER_TRONG: HopDongFilterValue = { search: '' };

export function dangLocHopDong(v: HopDongFilterValue): boolean {
  return Boolean(
    v.search.trim() || v.trangThai || (v.theo && v.theo !== 'lap') || v.loaiGoi || v.saleId || v.thanhToan
      || v.tuNgay || v.denNgay || v.tuGio || v.denGio,
  );
}

interface Props {
  value: HopDongFilterValue;
  onChange: (value: HopDongFilterValue) => void;
  /** Nhân viên tư vấn (Sale + PT) chọn được. */
  nguoiBan?: readonly { id: string; hoTen: string }[];
}

const O = 'field h-9 py-1.5 text-sm';

export function HopDongFilters({ value, onChange, nguoiBan = [] }: Props) {
  const t = useT();
  const doi = (patch: Partial<HopDongFilterValue>) => onChange({ ...value, ...patch });
  const soDangLoc = [value.trangThai, value.loaiGoi, value.thanhToan, value.saleId, value.tuNgay || value.denNgay || value.tuGio || value.denGio].filter(Boolean).length;
  /* Điện thoại: ThanhLoc gom mọi ô lọc (cả hàng ngày / giờ) sau nút "Bộ lọc". */
  return (
    <ThanhLoc
      soDangLoc={soDangLoc}
      tim={
        <div className="relative">
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" />
          <input
            type="search"
            placeholder={t('hopDong.timKiem')}
            value={value.search}
            onChange={(e) => doi({ search: e.target.value })}
            className={`${O} w-64 pl-8`}
          />
        </div>
      }
    >
      <div className="flex flex-wrap items-center gap-2 max-md:flex-col max-md:items-stretch">

        <select
          aria-label={t('chung.trangThai')}
          value={value.trangThai ?? ''}
          onChange={(e) => doi({ trangThai: e.target.value ? (e.target.value as TrangThaiHopDong) : undefined })}
          className={`${O} w-48`}
        >
          <option value="">{t('chung.moiTrangThai')}</option>
          {TRANG_THAI_HOP_DONG_ORDER.map((s) => (
            <option key={s} value={s}>
              {t(TRANG_THAI_HOP_DONG_KHOA[s])}
            </option>
          ))}
        </select>

        <select
          aria-label={t('hopDong.loc.loaiGoi')}
          value={value.loaiGoi ?? ''}
          onChange={(e) => doi({ loaiGoi: (e.target.value || undefined) as HopDongFilterValue['loaiGoi'] })}
          className={`${O} w-40`}
        >
          <option value="">{t('hopDong.loc.loaiGoi.tatCa')}</option>
          <option value="hoi-vien">{t('hopDong.loc.loaiGoi.hoi-vien')}</option>
          <option value="pt">{t('hopDong.loc.loaiGoi.pt')}</option>
        </select>

        <select
          aria-label={t('hopDong.loc.thanhToan')}
          value={value.thanhToan ?? ''}
          onChange={(e) => doi({ thanhToan: (e.target.value || undefined) as ThanhToanLocHopDong | undefined })}
          className={`${O} w-44`}
        >
          <option value="">{t('hopDong.loc.thanhToan.tatCa')}</option>
          {THANH_TOAN_LOC_HOP_DONG.map((x) => (
            <option key={x} value={x}>
              {t(`hopDong.loc.thanhToan.${x}`)}
            </option>
          ))}
        </select>

        {nguoiBan.length > 0 ? (
          <select
            aria-label={t('hopDong.loc.nguoiBan')}
            value={value.saleId ?? ''}
            onChange={(e) => doi({ saleId: e.target.value || undefined })}
            className={`${O} w-48`}
          >
            <option value="">{t('hopDong.loc.nguoiBan.tatCa')}</option>
            {nguoiBan.map((n) => (
              <option key={n.id} value={n.id}>
                {n.hoTen}
              </option>
            ))}
          </select>
        ) : null}
      </div>

      {/* Hàng ngày / giờ luôn xuống dòng riêng như trước. */}
      <div className="flex basis-full flex-wrap items-center gap-2 max-md:flex-col max-md:items-stretch">
        <select
          aria-label={t('hopDong.loc.theo')}
          value={value.theo ?? 'lap'}
          onChange={(e) => doi({ theo: e.target.value as MocLocHopDong })}
          className={`${O} w-44`}
        >
          {MOC_LOC_HOP_DONG.map((m) => (
            <option key={m} value={m}>
              {t(`hopDong.loc.theo.${m}`)}
            </option>
          ))}
        </select>
        <KhoangNgayGio
          idPrefix="hd-loc"
          value={value}
          onChange={(k) => onChange({ ...value, tuNgay: k.tuNgay, denNgay: k.denNgay, tuGio: k.tuGio, denGio: k.denGio })}
        />
        {dangLocHopDong(value) ? (
          <Button variant="ghost" className="h-9" onClick={() => onChange(HOP_DONG_FILTER_TRONG)}>
            <X className="h-3.5 w-3.5" aria-hidden />
            {t('loc.xoaLoc')}
          </Button>
        ) : null}
      </div>
    </ThanhLoc>
  );
}
