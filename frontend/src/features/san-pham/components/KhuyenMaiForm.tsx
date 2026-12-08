'use client';

import { useEffect, useId, useRef, useState } from 'react';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useEnterChuyenO, useFocusODau } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { Button, FormField, MoneyInput, MultiSelect, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { kiemTraGiaTriGiam, kiemTraKhoangNgay, kiemTraQuaTang } from '../gia';
import {
  LOAI_GIAM_KHOA,
  LOAI_GIAM_ORDER,
  type KhuyenMaiInput,
  type LoaiGiam,
  type SanPham,
} from '../types';

/* Form khuyến mãi. Chương trình giảm trên giá niêm yết (chưa VAT) của từng
   sản phẩm trong phạm vi; để trống phạm vi là áp cho mọi sản phẩm.

   V48 (phản hồi 30/10): thêm hình thức "Chỉ tặng kèm" và khối quà tặng kèm — tặng tháng, tặng buổi PT,
   tặng vật phẩm. Hai kiểu giảm tiền cũng kèm quà được ("giảm 10% tặng 1 tháng"). */

interface Props {
  defaultValue?: Partial<KhuyenMaiInput>;
  sanPhams: SanPham[];
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  /** Bỏ trống thì dùng "Lưu". */
  submitLabel?: string;
  onSubmit: (input: KhuyenMaiInput) => void;
  /** Báo màn cha form đang sửa dở (để Drawer hỏi "Bỏ thay đổi?" khi đóng). */
  onChuaLuu?: (chuaLuu: boolean) => void;
  onCancel: () => void;
}

export function KhuyenMaiForm({
  defaultValue,
  sanPhams,
  fieldErrors = {},
  submitting = false,
  submitLabel,
  onSubmit,
  onChuaLuu,
  onCancel,
}: Props) {
  const t = useT();
  const uid = useId();
  const [v, setV] = useState<KhuyenMaiInput>({
    ma: defaultValue?.ma ?? '',
    ten: defaultValue?.ten ?? '',
    loaiGiam: defaultValue?.loaiGiam ?? 'phan-tram',
    giaTri: defaultValue?.giaTri ?? 0,
    tuNgay: defaultValue?.tuNgay ?? '',
    denNgay: defaultValue?.denNgay ?? '',
    sanPhamIds: defaultValue?.sanPhamIds ?? [],
    kichHoat: defaultValue?.kichHoat ?? true,
    tangThang: defaultValue?.tangThang ?? 0,
    tangBuoi: defaultValue?.tangBuoi ?? 0,
    tangNgay: defaultValue?.tangNgay ?? 0,
    quaTang: defaultValue?.quaTang ?? '',
  });

  function set<K extends keyof KhuyenMaiInput>(key: K, value: KhuyenMaiInput[K]) {
    setV((prev) => ({ ...prev, [key]: value }));
  }

  const chiTang = v.loaiGiam === 'tang-kem';
  const loiGiaTri = kiemTraGiaTriGiam(v.loaiGiam, v.giaTri);
  const loiNgay = kiemTraKhoangNgay(v.tuNgay, v.denNgay);
  const loiQua = kiemTraQuaTang(v);

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (loiGiaTri || loiNgay || loiQua) return;
    onSubmit({
      ...v,
      ma: v.ma.trim().toUpperCase(),
      ten: v.ten.trim(),
      giaTri: chiTang ? 0 : v.giaTri,
      tangThang: v.tangThang || 0,
      tangBuoi: v.tangBuoi || 0,
      tangNgay: v.tangNgay || 0,
      quaTang: v.quaTang?.trim() || undefined,
      sanPhamIds: v.sanPhamIds && v.sanPhamIds.length > 0 ? v.sanPhamIds : undefined,
    });
  }

  /* CHUAN_UI §4: Enter chuyển ô, con trỏ vào ô đầu, lỗi máy chủ → về ô lỗi đầu, báo đang sửa dở. */
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);
  useFocusODau(formRef);
  useFocusLoiDau(formRef, fieldErrors && Object.keys(fieldErrors).length > 0 ? fieldErrors : null);
  const chuaLuu = useChuaLuu(v, v);
  useEffect(() => {
    onChuaLuu?.(chuaLuu);
  }, [chuaLuu, onChuaLuu]);
  useEffect(() => () => onChuaLuu?.(false), [onChuaLuu]);
  return (
    <form ref={formRef} onSubmit={handleSubmit} className="space-y-4" noValidate>
      <FormField
        label={t('khuyenMai.maChuongTrinh')}
        htmlFor={`${uid}-ma`}
        error={fieldErrors.ma}
        required
      >
        <input
          id={`${uid}-ma`}
          className="field uppercase"
          value={v.ma}
          onChange={(e) => set('ma', e.target.value)}
          required
        />
      </FormField>

      <FormField
        label={t('khuyenMai.tenChuongTrinh')}
        htmlFor={`${uid}-ten`}
        error={fieldErrors.ten}
        required
      >
        <input
          id={`${uid}-ten`}
          className="field"
          value={v.ten}
          onChange={(e) => set('ten', e.target.value)}
          required
        />
      </FormField>

      <div className="grid grid-cols-2 gap-3">
        <FormField label={t('khuyenMai.hinhThuc')} htmlFor={`${uid}-loai`} error={fieldErrors.loaiGiam}>
          <select
            id={`${uid}-loai`}
            className="field"
            value={v.loaiGiam}
            onChange={(e) => set('loaiGiam', e.target.value as LoaiGiam)}
          >
            {LOAI_GIAM_ORDER.map((l) => (
              <option key={l} value={l}>
                {t(LOAI_GIAM_KHOA[l])}
              </option>
            ))}
          </select>
        </FormField>

        {chiTang ? null : (
        <FormField
          label={
            v.loaiGiam === 'phan-tram' ? t('khuyenMai.phanTramGiam') : t('khuyenMai.soTienGiam')
          }
          htmlFor={`${uid}-gt`}
          /* `loiGiaTri` là KHOÁ i18n do `kiemTraGiaTriGiam()` trả về. */
          error={fieldErrors.giaTri ?? (loiGiaTri ? t(loiGiaTri) : undefined)}
          required
        >
          {v.loaiGiam === 'phan-tram' ? (
            <input
              id={`${uid}-gt`}
              type="number"
              min={1}
              max={100}
              className="field text-right tabular-nums"
              value={v.giaTri || ''}
              onChange={(e) => set('giaTri', Number(e.target.value))}
              required
            />
          ) : (
            <MoneyInput id={`${uid}-gt`} value={v.giaTri} onValueChange={(n) => set('giaTri', n)} />
          )}
        </FormField>
        )}
      </div>

      {/* Quà tặng kèm (V48). Bắt buộc ít nhất một thứ khi hình thức là "Chỉ tặng kèm". */}
      <fieldset className="space-y-2 rounded-control border border-line p-3">
        <legend className="px-1 text-sm font-semibold text-ink">
          {chiTang ? t('khuyenMai.qua.tieuDeBatBuoc') : t('khuyenMai.qua.tieuDe')}
        </legend>
        <div className="grid grid-cols-3 gap-3 max-md:grid-cols-1">
          <FormField label={t('khuyenMai.qua.tangThang')} htmlFor={`${uid}-tt`} error={fieldErrors.tangThang}>
            <input
              id={`${uid}-tt`}
              type="number"
              min={0}
              max={60}
              inputMode="numeric"
              className="field text-right tabular-nums"
              value={v.tangThang || ''}
              onChange={(e) => set('tangThang', Math.max(0, Math.floor(Number(e.target.value) || 0)))}
            />
          </FormField>
          <FormField label={t('khuyenMai.qua.tangNgay')} htmlFor={`${uid}-tn`} error={fieldErrors.tangNgay}>
            <input
              id={`${uid}-tn`}
              type="number"
              min={0}
              max={366}
              inputMode="numeric"
              className="field text-right tabular-nums"
              value={v.tangNgay || ''}
              onChange={(e) => set('tangNgay', Math.max(0, Math.floor(Number(e.target.value) || 0)))}
            />
          </FormField>
          <FormField label={t('khuyenMai.qua.tangBuoi')} htmlFor={`${uid}-tb`} error={fieldErrors.tangBuoi}>
            <input
              id={`${uid}-tb`}
              type="number"
              min={0}
              max={200}
              inputMode="numeric"
              className="field text-right tabular-nums"
              value={v.tangBuoi || ''}
              onChange={(e) => set('tangBuoi', Math.max(0, Math.floor(Number(e.target.value) || 0)))}
            />
          </FormField>
        </div>
        <FormField
          label={t('khuyenMai.qua.vatPham')}
          htmlFor={`${uid}-vp`}
          error={fieldErrors.quaTang}
          hint={t('khuyenMai.qua.vatPhamGoiY')}
        >
          <input
            id={`${uid}-vp`}
            className="field"
            maxLength={200}
            value={v.quaTang ?? ''}
            onChange={(e) => set('quaTang', e.target.value)}
          />
        </FormField>
        <p className="text-xs text-muted">{t('khuyenMai.qua.giaiThich')}</p>
        {loiQua ? <p className="text-xs text-bad">{t(loiQua)}</p> : null}
      </fieldset>

      <div className="grid grid-cols-2 gap-3">
        <FormField label={t('chung.tuNgay')} htmlFor={`${uid}-tu`} error={fieldErrors.tuNgay} required>
          <NgayInput
            id={`${uid}-tu`}
            className="field"
            value={v.tuNgay}
            onChange={(e) => set('tuNgay', e.target.value)}
            required
          />
        </FormField>

        <FormField
          label={t('chung.denNgay')}
          htmlFor={`${uid}-den`}
          error={fieldErrors.denNgay ?? (loiNgay ? t(loiNgay) : undefined)}
          required
        >
          <NgayInput
            id={`${uid}-den`}
            className="field"
            value={v.denNgay}
            onChange={(e) => set('denNgay', e.target.value)}
            required
          />
        </FormField>
      </div>

      <FormField
        label={t('khuyenMai.apDungCho')}
        error={fieldErrors.sanPhamIds}
        hint={t('khuyenMai.khongChonLaTatCa')}
      >
        {/* Danh mục thật hơn sáu chục mã nên danh sách hộp tích cuộn tay không
            dùng được: ô tích chọn có sẵn ô lọc, và nút vẫn nói rõ "Mọi sản
            phẩm" khi chưa chọn gì — rỗng ở đây nghĩa là áp cho tất cả. */}
        <MultiSelect<string>
          nhan={t('khuyenMai.apDungCho')}
          nhanTatCa={t('khuyenMai.moiSanPham')}
          muc={sanPhams.map((sp) => ({
            giaTri: sp.id,
            nhan: sp.ten,
            phu: `${sp.maSanPham} · ${money(sp.giaNiemYet)}`,
          }))}
          giaTri={v.sanPhamIds ?? []}
          onChange={(ids) => set('sanPhamIds', ids)}
        />
      </FormField>

      <label className="flex items-center gap-2 text-sm text-ink">
        <input
          type="checkbox"
          className="h-4 w-4 rounded border-line accent-brand"
          checked={v.kichHoat}
          onChange={(e) => set('kichHoat', e.target.checked)}
        />
        {t('khuyenMai.kichHoatNgay')}
      </label>

      <div className="flex justify-end gap-2 pt-2">
        <Button type="button" variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={submitting || loiGiaTri !== null || loiNgay !== null || loiQua !== null}>
          {submitting ? t('state.dangLuu') : (submitLabel ?? t('action.luu'))}
        </Button>
      </div>
    </form>
  );
}
