'use client';

import { useId } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { FormField, MoneyInput } from '@/components/ui';
import { moTaQuaTang } from '@/features/san-pham';
import type { ThamSo } from '@/lib/i18n';
import { cn } from '@/lib/utils';
import type { NguonGiam, PreviewGia } from '../giaHopDong';
import { soTien } from '../giaHopDong';

/* Chọn khoản giảm cho hợp đồng.

   Đợt C (PAY-02, ORD-01, QĐ2 họp 15/10): khuyến mại và giảm tay CỘNG DỒN, thứ tự áp
   KM → voucher → giảm tay. Vì vậy đây là HAI ô bật/tắt độc lập chứ không còn ba nút radio
   "một nguồn" (D09 cũ). Giảm tay vượt hạn mức của người lập (Sale 5%, Quản lý CLB 15% — RV-T25)
   vẫn lưu được báo giá nhưng phải chờ duyệt mới chốt bán được: panel báo trước điều đó từ
   preview (`canDuyet`, `capDuyet`) để người bán không bất ngờ ở bước sau.

   Trần 30% do BACKEND quyết định. Con số trần hiển thị ở đây lấy từ chính phản hồi preview
   (`capAmount`), không tự nhân 0,3 ở frontend — nếu chính sách đổi thì chỗ hiển thị đổi theo
   mà không ai phải nhớ sửa hai nơi.

   31/10 (phản hồi vận hành):
   - Khuyến mãi: KHÔNG còn ô bật/tắt + danh sách mọi chương trình. Chọn sản phẩm xong, màn tự tải các chương
     trình ÁP ĐƯỢC cho đúng CLB / loại hợp đồng / sản phẩm đó (`khuyenMai` do HopDongForm lọc sẵn); không có
     chương trình nào thì không hiện khối khuyến mãi.
   - Giảm tay: chọn nhập SỐ TIỀN hoặc THEO % giá niêm yết. Backend vẫn chỉ nhận số tiền — % được quy ra tiền
     (làm tròn đồng) trên tổng giá niêm yết, đúng nền mà hạn mức giảm tay (5% / 15%) và trần 30% dùng. */

export interface ChonNguonGiam {
  /** Nguồn chính gửi backend — luôn suy bằng {@link nguonCua}, không đặt tay. */
  nguon: NguonGiam;
  khuyenMaiId?: string;
  soTienGiam?: string;
  lyDoGiam?: string;
  /** Ô "Khuyến mại" đang bật (có thể chưa chọn chương trình). */
  apKhuyenMai?: boolean;
  /** Ô "Giảm tay" đang bật (có thể chưa nhập số). */
  apGiamTay?: boolean;
  /** 31/10 — cách nhập giảm tay: số tiền (mặc định) hoặc % giá niêm yết. */
  kieuGiamTay?: KieuGiamTay;
  /** % giảm khi `kieuGiamTay = 'phan-tram'` (chuỗi như người dùng gõ, vd "7,5"). */
  phanTramGiam?: string;
}

export type KieuGiamTay = 'tien' | 'phan-tram';

/** "7,5" / "7.5" → 7.5; rỗng / không phải số → undefined. */
export function docPhanTram(v: string | undefined): number | undefined {
  if (!v) return undefined;
  const n = Number(v.replace(',', '.'));
  return Number.isFinite(n) ? n : undefined;
}

/**
 * Số tiền giảm tay gửi backend: kiểu số tiền → đúng số đã nhập; kiểu % → round(giá niêm yết × % / 100).
 * Trả undefined khi chưa có số dương.
 */
export function soTienGiamTay(g: ChonNguonGiam, giaNiemYet: number): string | undefined {
  if (!g.apGiamTay) return undefined;
  if (g.kieuGiamTay === 'phan-tram') {
    const pt = docPhanTram(g.phanTramGiam);
    if (pt === undefined || pt <= 0 || giaNiemYet <= 0) return undefined;
    const tien = Math.round((giaNiemYet * pt) / 100);
    return tien > 0 ? String(tien) : undefined;
  }
  return g.soTienGiam && Number(g.soTienGiam) > 0 ? g.soTienGiam : undefined;
}

/** Nguồn chính: có KM → 'program' (kèm giảm tay nếu bật), chỉ giảm tay → 'manual', còn lại 'none'. */
export function nguonCua(g: Omit<ChonNguonGiam, 'nguon'>): NguonGiam {
  if (g.apKhuyenMai) return 'program';
  if (g.apGiamTay) return 'manual';
  return 'none';
}

interface KhuyenMaiChon {
  id: string;
  ma: string;
  ten: string;
  /** `phan-tram` | `so-tien` | `tang-kem` — để người chọn thấy loại giảm ngay trong danh sách. */
  loaiGiam?: string;
  giaTri?: number;
  tuNgay?: string;
  denNgay?: string;
  /** V48: quà tặng kèm. */
  tangThang?: number;
  tangBuoi?: number;
  quaTang?: string;
}

/**
 * Nhãn một chương trình trong danh sách chọn.
 *
 * UI-C02 đòi hiện "code, loại, giá trị, hiệu lực". Chỉ hiện mã và tên thì người bán phải mở
 * sang tab Khuyến mãi để biết chương trình này giảm bao nhiêu — đúng lúc đang ngồi với khách.
 */
function moTaChuongTrinh(km: KhuyenMaiChon, t: (k: string, v?: ThamSo) => string): string {
  const phan: string[] = [`${km.ma} — ${km.ten}`];
  if (km.giaTri !== undefined && km.loaiGiam !== 'tang-kem') {
    phan.push(km.loaiGiam === 'so-tien'
      ? `giảm ${new Intl.NumberFormat('vi-VN').format(km.giaTri)} ₫`
      : `giảm ${km.giaTri}%`);
  }
  // V48: quà tặng kèm — người bán phải thấy ngay chương trình tặng gì.
  const qua = moTaQuaTang(km, t);
  if (qua) phan.push(qua.toLowerCase());
  if (km.tuNgay && km.denNgay) {
    phan.push(`${km.tuNgay} → ${km.denNgay}`);
  }
  return phan.join(' · ');
}

interface Props {
  gia: ChonNguonGiam;
  onChange: (gia: ChonNguonGiam) => void;
  /** Chương trình ÁP ĐƯỢC cho các sản phẩm đã chọn (HopDongForm lọc theo `/v1/khuyen-mai/ap-dung`). Rỗng = ẩn khối. */
  khuyenMai: readonly KhuyenMaiChon[];
  /** Tổng giá niêm yết các dòng (Σ giá niêm yết × số lượng) — nền quy đổi giảm tay theo %. */
  giaNiemYet: number;
  /** Kết quả preview của backend; undefined khi chưa tính xong. */
  preview?: PreviewGia;
  /**
   * Người dùng có grant `DISCOUNT_MANUAL` (mã cũ `CONTRACT_DISCOUNT_MANUAL`) không.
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
  giaNiemYet,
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
  /* Voucher đã tiêu cho đơn chiếm trần dù không trừ vào giá (G11) — dư địa tính trên tongChiuTran
     khi backend có trả. */
  const daChiuTran = preview ? soTien(preview.tongChiuTran ?? preview.discountAmount) : 0;
  const conLai = preview && tran !== undefined ? tran - daChiuTran : undefined;
  const base = preview ? soTien(preview.baseAmount) : 0;
  const phanTramDaGiam = base > 0 ? (daChiuTran / base) * 100 : 0;
  const hanMuc = preview?.hanMucNguoiLap;

  function doi(moi: Omit<ChonNguonGiam, 'nguon'>) {
    /* Tắt một ô thì XOÁ dữ liệu của nó: giữ lại sẽ gửi lên một khoản giảm người dùng không còn
       nhìn thấy trên màn. */
    const sach = {
      ...moi,
      khuyenMaiId: moi.apKhuyenMai ? moi.khuyenMaiId : undefined,
      soTienGiam: moi.apGiamTay ? moi.soTienGiam : undefined,
      lyDoGiam: moi.apGiamTay ? moi.lyDoGiam : undefined,
      kieuGiamTay: moi.apGiamTay ? moi.kieuGiamTay : undefined,
      phanTramGiam: moi.apGiamTay ? moi.phanTramGiam : undefined,
    };
    onChange({ ...sach, nguon: nguonCua(sach) });
  }

  return (
    <fieldset className={cn('space-y-3', className)} disabled={disabled}>
      <legend className="text-sm font-medium text-ink">{t('hopDong.nguonGiam.tieuDe')}</legend>
      <p className="text-xs text-muted">{t('dcGiam.thuTuApDung')}</p>

      <div className="flex flex-wrap gap-4">
        <HopChon
          id={`${uid}-manual`}
          checked={!!gia.apGiamTay}
          onChange={(v) => doi({ ...gia, apGiamTay: v })}
          label={t('hopDong.nguonGiam.nhapTay')}
          disabled={!duocGiamTay}
          hint={duocGiamTay ? undefined : t('hopDong.nguonGiam.thieuQuyenNhapTay')}
        />
      </div>

      {/* 31/10: chỉ hiện khi có chương trình áp được cho sản phẩm đã chọn. */}
      {khuyenMai.length > 0 ? (
        <FormField
          label={t('hopDong.nguonGiam.chuongTrinhApDung', { so: khuyenMai.length })}
          htmlFor={`${uid}-km`}
          error={fieldErrors.khuyenMaiId}
          hint={duocApChuongTrinh ? undefined : t('hopDong.nguonGiam.thieuQuyenApDung')}
        >
          <select
            id={`${uid}-km`}
            disabled={!duocApChuongTrinh}
            className="w-full rounded-control border border-line bg-surface px-3 py-2 text-sm text-ink disabled:opacity-60"
            value={gia.khuyenMaiId ?? ''}
            onChange={(e) =>
              doi({ ...gia, apKhuyenMai: e.target.value !== '', khuyenMaiId: e.target.value || undefined })
            }
          >
            <option value="">{t('hopDong.nguonGiam.khongApDung')}</option>
            {khuyenMai.map((km) => (
              <option key={km.id} value={km.id}>
                {moTaChuongTrinh(km, t)}
              </option>
            ))}
          </select>
          {(() => {
            /* V48: chương trình có quà thì nói rõ quà sẽ vào hợp đồng thế nào. */
            const chon = khuyenMai.find((k) => k.id === gia.khuyenMaiId);
            const qua = chon ? moTaQuaTang(chon, t) : '';
            return qua ? (
              <p className="mt-1 rounded-control bg-brand-tint px-3 py-1.5 text-xs text-ink">
                {qua} · {t('khuyenMai.qua.giaiThich')}
              </p>
            ) : null;
          })()}
        </FormField>
      ) : null}

      {gia.apGiamTay ? (
        <div className="space-y-3">
          <div className="inline-flex rounded-control border border-line p-0.5" role="radiogroup"
               aria-label={t('hopDong.nguonGiam.kieuNhap')}>
            {(['tien', 'phan-tram'] as const).map((k) => (
              <button
                key={k}
                type="button"
                role="radio"
                aria-checked={(gia.kieuGiamTay ?? 'tien') === k}
                onClick={() => {
                  if ((gia.kieuGiamTay ?? 'tien') === k) return;
                  /* Đổi kiểu thì quy đổi số đang có sang kiểu mới để người bán không phải gõ lại. */
                  const dang = Number(soTienGiamTay(gia, giaNiemYet) ?? 0);
                  doi(k === 'phan-tram'
                    ? { ...gia, kieuGiamTay: k, phanTramGiam: dang > 0 && giaNiemYet > 0
                        ? String(Math.round((dang / giaNiemYet) * 1000) / 10) : undefined }
                    : { ...gia, kieuGiamTay: k, soTienGiam: dang > 0 ? String(dang) : undefined });
                }}
                className={cn(
                  'rounded-control px-3 py-1 text-xs font-medium',
                  (gia.kieuGiamTay ?? 'tien') === k ? 'bg-brand text-white' : 'text-muted hover:text-ink',
                )}
              >
                {t(`hopDong.nguonGiam.kieu.${k}`)}
              </button>
            ))}
          </div>

          {gia.kieuGiamTay === 'phan-tram' ? (
            <FormField
              label={t('hopDong.nguonGiam.phanTram')}
              htmlFor={`${uid}-phan-tram`}
              required
              error={fieldErrors.manualAmount}
              hint={hanMuc ? t('dcGiam.hanMucCuaBan', {
                pt: phanTram(hanMuc.tyLe),
                so: dinhDang(Math.floor(base * hanMuc.tyLe)),
              }) : undefined}
            >
              <div className="flex items-center gap-2">
                <input
                  id={`${uid}-phan-tram`}
                  inputMode="decimal"
                  className="field w-28 text-right tabular-nums"
                  placeholder="0"
                  value={gia.phanTramGiam ?? ''}
                  onChange={(e) => {
                    const v = e.target.value.replace(/[^0-9.,]/g, '');
                    const n = docPhanTram(v);
                    doi({ ...gia, phanTramGiam: n !== undefined && n > 100 ? '100' : v || undefined });
                  }}
                />
                <span className="text-sm text-muted">%</span>
              </div>
              {(() => {
                const tien = Number(soTienGiamTay(gia, giaNiemYet) ?? 0);
                return tien > 0 ? (
                  <p className="mt-1 text-xs text-ink">
                    {t('hopDong.nguonGiam.quyDoi', { so: dinhDang(tien), goc: dinhDang(giaNiemYet) })}
                  </p>
                ) : null;
              })()}
            </FormField>
          ) : (
          <FormField
            label={t('hopDong.nguonGiam.soTien')}
            htmlFor={`${uid}-so-tien`}
            required
            error={fieldErrors.manualAmount}
            hint={
              hanMuc
                ? t('dcGiam.hanMucCuaBan', {
                    pt: phanTram(hanMuc.tyLe),
                    so: dinhDang(Math.floor(base * hanMuc.tyLe)),
                  })
                : tran === undefined
                  ? undefined
                  : t('hopDong.nguonGiam.toiDa', { so: dinhDang(tran) })
            }
          >
            <MoneyInput
              id={`${uid}-so-tien`}
              value={Number(gia.soTienGiam ?? 0)}
              onValueChange={(v) => doi({ ...gia, soTienGiam: v > 0 ? String(v) : undefined })}
            />
            {(() => {
              const tien = Number(gia.soTienGiam ?? 0);
              return tien > 0 && giaNiemYet > 0 ? (
                <p className="mt-1 text-xs text-muted">
                  {t('hopDong.nguonGiam.tuongDuong', { pt: phanTram(tien / giaNiemYet) })}
                </p>
              ) : null;
            })()}
          </FormField>
          )}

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
              onChange={(e) => doi({ ...gia, lyDoGiam: e.target.value })}
            />
          </FormField>

          {/* ORD-01: vượt hạn mức vẫn lưu được báo giá, nhưng chốt bán / thu tiền bị chặn tới khi
              được duyệt. Nói trước ở đây, đừng để người bán phát hiện ở nút Chốt bán. */}
          {preview?.canDuyet ? (
            <p role="status" className="rounded-control bg-pill-warn-bg px-3 py-2 text-xs text-pill-warn-fg">
              {t('dcGiam.vuotHanMuc', {
                pt: phanTram(Number(preview.tyLeGiamTay ?? 0)),
                cap: t(preview.capDuyet === 'L2' ? 'dcGiam.cap.L2' : 'dcGiam.cap.L1'),
              })}
            </p>
          ) : null}
        </div>
      ) : null}

      {preview ? (
        <div className="space-y-1">
          {/* Thanh tiến trình: người bán thấy còn bao nhiêu dư địa TRƯỚC khi thương lượng,
              không phải sau khi bị backend từ chối. */}
          <div className="h-1.5 overflow-hidden rounded-full bg-line" aria-hidden>
            <div
              className={cn('h-full rounded-full transition-all',
                conLai !== undefined && conLai <= 0 ? 'bg-bad' : 'bg-brand')}
              style={{ width: `${Math.min(100, phanTramDaGiam / 0.3)}%` }}
            />
          </div>
          <p className={cn('text-xs', conLai !== undefined && conLai <= 0 ? 'text-bad' : 'text-muted')}>
            {t('hopDong.nguonGiam.tienDo', {
              dang: phanTramDaGiam.toFixed(1),
              toiDa: (Number(preview.capRate) * 100).toFixed(0),
            })}
            {conLai !== undefined && conLai > 0
              ? ` · ${t('hopDong.nguonGiam.conGiamDuoc', { so: dinhDang(conLai) })}`
              : conLai !== undefined && conLai <= 0
                ? ` · ${t('hopDong.nguonGiam.daChamTran')}`
                : ''}
          </p>
        </div>
      ) : null}
    </fieldset>
  );
}

function HopChon({
  id,
  checked,
  onChange,
  label,
  disabled,
  hint,
}: {
  id: string;
  checked: boolean;
  onChange: (v: boolean) => void;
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
        type="checkbox"
        id={id}
        checked={checked}
        disabled={disabled}
        onChange={(e) => onChange(e.target.checked)}
        className="h-4 w-4 accent-brand"
      />
      {label}
      {/* Ô bị khoá thì nói lý do ngay cạnh — tooltip không ai thấy trên máy cảm ứng / khi không rê chuột. */}
      {disabled && hint ? <span className="text-xs text-muted">— {hint}</span> : null}
    </label>
  );
}

function dinhDang(v: number): string {
  return new Intl.NumberFormat('vi-VN').format(v);
}

/** 0.05 → "5", 0.125 → "12,5". */
function phanTram(tyLe: number): string {
  return new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 1 }).format(tyLe * 100);
}
