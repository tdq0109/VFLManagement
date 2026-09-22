'use client';

import { useId, useState } from 'react';
import { Button, FormField, MoneyInput, MultiSelect } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import type { SanPham } from '@/features/san-pham';
import {
  LOAI_DOT_KHOA,
  LOAI_DOT_ORDER,
  LOAI_UU_DAI_KHOA,
  LOAI_UU_DAI_ORDER,
  type DotVoucherInput,
  type LoaiDotVoucher,
  type LoaiUuDai,
} from '../types';

/* Form đợt phát hành voucher.

   Ba kiểu ưu đãi loại trừ nhau nên form chỉ hiện đúng bộ ô của kiểu đang chọn —
   bày cả ba rồi chỉ đọc một là mời người dùng nhập số vào chỗ sẽ bị bỏ đi. */

interface Props {
  defaultValue?: Partial<DotVoucherInput>;
  sanPhams: SanPham[];
  /** Đợt đã phát mã lẻ thì không đổi được kiểu — backend cũng chặn. */
  khoaKieu?: boolean;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  submitLabel?: string;
  onSubmit: (input: DotVoucherInput) => void;
  onCancel: () => void;
}

const HOM_NAY = () => new Date().toISOString().slice(0, 10);

export function DotVoucherForm({
  defaultValue,
  sanPhams,
  khoaKieu = false,
  fieldErrors = {},
  submitting = false,
  submitLabel,
  onSubmit,
  onCancel,
}: Props) {
  const t = useT();
  const uid = useId();

  const [v, setV] = useState<DotVoucherInput>({
    ma: defaultValue?.ma ?? '',
    ten: defaultValue?.ten ?? '',
    loai: defaultValue?.loai ?? 'ma-le',
    loaiUuDai: defaultValue?.loaiUuDai ?? 'so-tien',
    soTienGiam: defaultValue?.soTienGiam ?? 0,
    phanTramGiam: defaultValue?.phanTramGiam,
    giamToiDa: defaultValue?.giamToiDa,
    tangBuoi: defaultValue?.tangBuoi,
    tangThang: defaultValue?.tangThang,
    tangNgay: defaultValue?.tangNgay,
    tuNgay: defaultValue?.tuNgay ?? HOM_NAY(),
    denNgay: defaultValue?.denNgay ?? HOM_NAY(),
    donToiThieu: defaultValue?.donToiThieu,
    gioiHanTong: defaultValue?.gioiHanTong,
    gioiHanMoiKhach: defaultValue?.gioiHanMoiKhach,
    choPhaSan: defaultValue?.choPhaSan ?? false,
    kichHoat: defaultValue?.kichHoat ?? true,
    sanPhamIds: defaultValue?.sanPhamIds ?? [],
  });

  function set<K extends keyof DotVoucherInput>(k: K, value: DotVoucherInput[K]) {
    setV((cu) => ({ ...cu, [k]: value }));
  }

  /** Số nguyên dương từ ô nhập; rỗng thành undefined chứ không thành 0. */
  function so(e: { target: { value: string } }): number | undefined {
    const n = Number(e.target.value);
    return e.target.value === '' || !Number.isFinite(n) || n <= 0 ? undefined : Math.floor(n);
  }

  const ngaySai = v.denNgay < v.tuNgay;

  return (
    <form
      className="space-y-4"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        onSubmit(v);
      }}
    >
      <div className="grid gap-3 sm:grid-cols-2">
        <FormField label={t('voucher.maDot')} htmlFor={`${uid}-ma`} required error={fieldErrors.ma}
          hint={t('voucher.maDotGoiY')}>
          <input
            id={`${uid}-ma`}
            className="field font-mono uppercase"
            value={v.ma}
            onChange={(e) => set('ma', e.target.value.toUpperCase())}
          />
        </FormField>
        <FormField label={t('voucher.tenDot')} htmlFor={`${uid}-ten`} required error={fieldErrors.ten}>
          <input id={`${uid}-ten`} className="field" value={v.ten} onChange={(e) => set('ten', e.target.value)} />
        </FormField>
      </div>

      <div className="grid gap-3 sm:grid-cols-2">
        <FormField label={t('voucher.kieuPhatHanh')} htmlFor={`${uid}-loai`} error={fieldErrors.loai}
          hint={khoaKieu ? t('voucher.khoaKieu') : t('voucher.kieuPhatHanhGoiY')}>
          <select
            id={`${uid}-loai`}
            className="field"
            value={v.loai}
            disabled={khoaKieu}
            onChange={(e) => set('loai', e.target.value as LoaiDotVoucher)}
          >
            {LOAI_DOT_ORDER.map((l) => (
              <option key={l} value={l}>
                {t(LOAI_DOT_KHOA[l])}
              </option>
            ))}
          </select>
        </FormField>

        <FormField label={t('voucher.kieuUuDai')} htmlFor={`${uid}-ud`} error={fieldErrors.loaiUuDai}>
          <select
            id={`${uid}-ud`}
            className="field"
            value={v.loaiUuDai}
            onChange={(e) => set('loaiUuDai', e.target.value as LoaiUuDai)}
          >
            {LOAI_UU_DAI_ORDER.map((l) => (
              <option key={l} value={l}>
                {t(LOAI_UU_DAI_KHOA[l])}
              </option>
            ))}
          </select>
        </FormField>
      </div>

      {v.loaiUuDai === 'so-tien' ? (
        <FormField label={t('voucher.soTienGiam')} htmlFor={`${uid}-tien`} required error={fieldErrors.soTienGiam}>
          <MoneyInput id={`${uid}-tien`} value={v.soTienGiam ?? 0} onValueChange={(n) => set('soTienGiam', n)} />
        </FormField>
      ) : null}

      {v.loaiUuDai === 'phan-tram' ? (
        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('voucher.phanTramGiam')} htmlFor={`${uid}-pt`} required
            error={fieldErrors.phanTramGiam}>
            <div className="flex items-center gap-2">
              <input
                id={`${uid}-pt`}
                className="field tabular-nums"
                type="number"
                min={0}
                max={100}
                step={0.5}
                value={v.phanTramGiam === undefined ? '' : Math.round(v.phanTramGiam * 1000) / 10}
                onChange={(e) => {
                  const n = Number(e.target.value);
                  set('phanTramGiam', e.target.value === '' || !Number.isFinite(n) ? undefined : n / 100);
                }}
              />
              <span className="text-sm text-muted">%</span>
            </div>
          </FormField>
          <FormField label={t('voucher.giamToiDa')} htmlFor={`${uid}-tran`} error={fieldErrors.giamToiDa}
            hint={t('voucher.giamToiDaGoiY')}>
            <MoneyInput id={`${uid}-tran`} value={v.giamToiDa ?? 0} onValueChange={(n) => set('giamToiDa', n || undefined)} />
          </FormField>
        </div>
      ) : null}

      {v.loaiUuDai === 'tang-them' ? (
        <div className="grid gap-3 sm:grid-cols-3">
          <FormField label={t('voucher.tangBuoi')} htmlFor={`${uid}-tb`} error={fieldErrors.tangBuoi}>
            <input id={`${uid}-tb`} className="field tabular-nums" type="number" min={0}
              value={v.tangBuoi ?? ''} onChange={(e) => set('tangBuoi', so(e))} />
          </FormField>
          <FormField label={t('voucher.tangThang')} htmlFor={`${uid}-tt`}>
            <input id={`${uid}-tt`} className="field tabular-nums" type="number" min={0}
              value={v.tangThang ?? ''} onChange={(e) => set('tangThang', so(e))} />
          </FormField>
          <FormField label={t('voucher.tangNgay')} htmlFor={`${uid}-tn`}>
            <input id={`${uid}-tn`} className="field tabular-nums" type="number" min={0}
              value={v.tangNgay ?? ''} onChange={(e) => set('tangNgay', so(e))} />
          </FormField>
        </div>
      ) : null}

      <div className="grid gap-3 sm:grid-cols-2">
        <FormField label={t('chung.tuNgay')} htmlFor={`${uid}-tu`} required error={fieldErrors.tuNgay}>
          <input id={`${uid}-tu`} type="date" className="field" value={v.tuNgay}
            onChange={(e) => set('tuNgay', e.target.value)} />
        </FormField>
        <FormField label={t('chung.denNgay')} htmlFor={`${uid}-den`} required
          error={fieldErrors.denNgay ?? (ngaySai ? t('voucher.loi.ngayKetThucTruoc') : undefined)}>
          <input id={`${uid}-den`} type="date" className="field" value={v.denNgay}
            onChange={(e) => set('denNgay', e.target.value)} />
        </FormField>
      </div>

      <div className="grid gap-3 sm:grid-cols-3">
        <FormField label={t('voucher.donToiThieu')} htmlFor={`${uid}-min`} error={fieldErrors.donToiThieu}>
          <MoneyInput id={`${uid}-min`} value={v.donToiThieu ?? 0}
            onValueChange={(n) => set('donToiThieu', n || undefined)} />
        </FormField>
        <FormField label={t('voucher.gioiHanTong')} htmlFor={`${uid}-gt`} error={fieldErrors.gioiHanTong}
          hint={t('voucher.boTrongLaKhongGioiHan')}>
          <input id={`${uid}-gt`} className="field tabular-nums" type="number" min={0}
            value={v.gioiHanTong ?? ''} onChange={(e) => set('gioiHanTong', so(e))} />
        </FormField>
        <FormField label={t('voucher.gioiHanMoiKhach')} htmlFor={`${uid}-gk`}
          error={fieldErrors.gioiHanMoiKhach}>
          <input id={`${uid}-gk`} className="field tabular-nums" type="number" min={0}
            value={v.gioiHanMoiKhach ?? ''} onChange={(e) => set('gioiHanMoiKhach', so(e))} />
        </FormField>
      </div>

      <MultiSelect<string>
        nhan={t('voucher.apDungCho')}
        nhanTatCa={t('khuyenMai.moiSanPham')}
        muc={sanPhams.map((sp) => ({
          giaTri: sp.id,
          nhan: sp.ten,
          phu: `${sp.maSanPham} · ${money(sp.giaNiemYet)}`,
        }))}
        giaTri={v.sanPhamIds ?? []}
        onChange={(ids) => set('sanPhamIds', ids)}
      />

      <label className="flex items-center gap-2 text-sm text-ink">
        <input type="checkbox" className="h-4 w-4 rounded border-line accent-brand"
          checked={v.choPhaSan} onChange={(e) => set('choPhaSan', e.target.checked)} />
        {t('voucher.choPhaSan')}
      </label>
      <p className="-mt-2 pl-6 text-xs text-muted">{t('voucher.choPhaSanGoiY')}</p>

      <label className="flex items-center gap-2 text-sm text-ink">
        <input type="checkbox" className="h-4 w-4 rounded border-line accent-brand"
          checked={v.kichHoat} onChange={(e) => set('kichHoat', e.target.checked)} />
        {t('khuyenMai.kichHoatNgay')}
      </label>

      <div className="flex justify-end gap-2 pt-2">
        <Button type="button" variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={submitting || ngaySai}>
          {submitting ? t('state.dangLuu') : (submitLabel ?? t('action.luu'))}
        </Button>
      </div>
    </form>
  );
}
