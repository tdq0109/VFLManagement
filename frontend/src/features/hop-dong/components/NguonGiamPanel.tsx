'use client';

import { useId } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { FormField, MoneyInput } from '@/components/ui';
import { cn } from '@/lib/utils';
import type { NguonGiam, PreviewGia } from '../giaHopDong';
import { soTien } from '../giaHopDong';

/* Chọn nguồn giảm giá cho hợp đồng.

   D09 — Phase 1 chỉ MỘT nguồn giảm cho một hợp đồng: chọn chương trình HOẶC nhập số tiền,
   không cộng dồn. Đó là lý do đây là ba nút radio chứ không phải hai ô nhập song song: giao
   diện phải nói ra luật, không để người dùng điền cả hai rồi mới nhận lỗi từ backend.

   Trần 30% do BACKEND quyết định. Con số trần hiển thị ở đây lấy từ chính phản hồi preview
   (`capAmount`), không tự nhân 0,3 ở frontend — nếu chính sách đổi thì chỗ hiển thị đổi theo
   mà không ai phải nhớ sửa hai nơi. */

export interface ChonNguonGiam {
  nguon: NguonGiam;
  khuyenMaiId?: string;
  soTienGiam?: string;
  lyDoGiam?: string;
}

interface KhuyenMaiChon {
  id: string;
  ma: string;
  ten: string;
}

interface Props {
  gia: ChonNguonGiam;
  onChange: (gia: ChonNguonGiam) => void;
  /** Chương trình đang chạy, lấy từ API thật `/v1/khuyen-mai`. */
  khuyenMai: readonly KhuyenMaiChon[];
  /** Kết quả preview của backend; undefined khi chưa tính xong. */
  preview?: PreviewGia;
  /**
   * Người dùng có grant `CONTRACT_DISCOUNT_MANUAL` không.
   *
   * Ẩn ô nhập KHÔNG phải cơ chế bảo vệ — backend từ chối bằng 403 dù frontend có hiện hay
   * không. Nó chỉ để người không có quyền không phải gõ xong rồi mới biết mình không được.
   */
  duocGiamTay: boolean;
  /** Người dùng có quyền chọn chương trình không (`PROMOTION_APPLY`). */
  duocApChuongTrinh: boolean;
  fieldErrors?: Record<string, string>;
  disabled?: boolean;
  className?: string;
}

export function NguonGiamPanel({
  gia,
  onChange,
  khuyenMai,
  preview,
  duocGiamTay,
  duocApChuongTrinh,
  fieldErrors = {},
  disabled,
  className,
}: Props) {
  const t = useT();
  const uid = useId();

  const tran = preview ? soTien(preview.capAmount) : undefined;
  const conLai = preview ? soTien(preview.remainingDiscountRoom) : undefined;

  function chonNguon(nguon: NguonGiam) {
    /* Đổi nguồn thì XOÁ dữ liệu của nguồn cũ. Giữ lại sẽ khiến payload mang cả
       `khuyenMaiId` lẫn `soTienGiam`, và backend từ chối đúng — nhưng người dùng sẽ không
       hiểu vì sao, vì trên màn chỉ còn một ô. */
    onChange({ nguon });
  }

  return (
    <fieldset className={cn('space-y-3', className)} disabled={disabled}>
      <legend className="text-sm font-medium text-ink">{t('hopDong.nguonGiam.tieuDe')}</legend>

      <div className="flex flex-wrap gap-4" role="radiogroup" aria-label={t('hopDong.nguonGiam.tieuDe')}>
        <Radio
          id={`${uid}-none`}
          name={`${uid}-nguon`}
          checked={gia.nguon === 'none'}
          onChange={() => chonNguon('none')}
          label={t('hopDong.nguonGiam.khong')}
        />
        <Radio
          id={`${uid}-program`}
          name={`${uid}-nguon`}
          checked={gia.nguon === 'program'}
          onChange={() => chonNguon('program')}
          label={t('hopDong.nguonGiam.chuongTrinh')}
          disabled={!duocApChuongTrinh}
          hint={duocApChuongTrinh ? undefined : t('hopDong.nguonGiam.thieuQuyenApDung')}
        />
        <Radio
          id={`${uid}-manual`}
          name={`${uid}-nguon`}
          checked={gia.nguon === 'manual'}
          onChange={() => chonNguon('manual')}
          label={t('hopDong.nguonGiam.nhapTay')}
          disabled={!duocGiamTay}
          hint={duocGiamTay ? undefined : t('hopDong.nguonGiam.thieuQuyenNhapTay')}
        />
      </div>

      {gia.nguon === 'program' ? (
        <FormField
          label={t('hopDong.nguonGiam.chonChuongTrinh')}
          htmlFor={`${uid}-km`}
          required
          error={fieldErrors.khuyenMaiId}
        >
          <select
            id={`${uid}-km`}
            className="w-full rounded-control border border-line bg-surface px-3 py-2 text-sm text-ink"
            value={gia.khuyenMaiId ?? ''}
            onChange={(e) => onChange({ ...gia, khuyenMaiId: e.target.value || undefined })}
          >
            <option value="">{t('hopDong.nguonGiam.chuaChon')}</option>
            {khuyenMai.map((km) => (
              <option key={km.id} value={km.id}>
                {km.ma} — {km.ten}
              </option>
            ))}
          </select>
        </FormField>
      ) : null}

      {gia.nguon === 'manual' ? (
        <div className="space-y-3">
          <FormField
            label={t('hopDong.nguonGiam.soTien')}
            htmlFor={`${uid}-so-tien`}
            required
            error={fieldErrors.manualAmount}
            hint={
              tran === undefined
                ? undefined
                : t('hopDong.nguonGiam.toiDa', { so: dinhDang(tran) })
            }
          >
            <MoneyInput
              id={`${uid}-so-tien`}
              value={Number(gia.soTienGiam ?? 0)}
              onValueChange={(v) => onChange({ ...gia, soTienGiam: v > 0 ? String(v) : undefined })}
            />
          </FormField>

          {/* Lý do là BẮT BUỘC, không phải ghi chú tuỳ chọn: một khoản tiền giảm không có lý
              do là một khoản tiền không ai chịu trách nhiệm. Backend cũng từ chối nếu thiếu. */}
          <FormField
            label={t('hopDong.nguonGiam.lyDo')}
            htmlFor={`${uid}-ly-do`}
            required
            error={fieldErrors.manualReason}
          >
            <textarea
              id={`${uid}-ly-do`}
              rows={2}
              maxLength={500}
              className="w-full rounded-control border border-line bg-surface px-3 py-2 text-sm text-ink"
              value={gia.lyDoGiam ?? ''}
              onChange={(e) => onChange({ ...gia, lyDoGiam: e.target.value })}
            />
          </FormField>
        </div>
      ) : null}

      {preview && conLai !== undefined ? (
        <p className={cn('text-xs', conLai <= 0 ? 'text-bad' : 'text-muted')}>
          {conLai <= 0
            ? t('hopDong.nguonGiam.daChamTran')
            : t('hopDong.nguonGiam.conGiamDuoc', { so: dinhDang(conLai) })}
        </p>
      ) : null}
    </fieldset>
  );
}

function Radio({
  id,
  name,
  checked,
  onChange,
  label,
  disabled,
  hint,
}: {
  id: string;
  name: string;
  checked: boolean;
  onChange: () => void;
  label: string;
  disabled?: boolean;
  hint?: string;
}) {
  return (
    <label
      htmlFor={id}
      className={cn(
        'flex items-center gap-2 text-sm',
        disabled ? 'cursor-not-allowed text-muted' : 'cursor-pointer text-ink',
      )}
      title={hint}
    >
      <input
        type="radio"
        id={id}
        name={name}
        checked={checked}
        disabled={disabled}
        onChange={onChange}
        className="h-4 w-4 accent-brand"
      />
      {label}
    </label>
  );
}

function dinhDang(v: number): string {
  return new Intl.NumberFormat('vi-VN').format(v);
}
