'use client';

import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import type { PreviewGia } from '../giaHopDong';

/* Bảng tổng tiền THEO BACKEND.

   Khác BangTongTien.tsx như thế nào và vì sao cả hai cùng tồn tại:

     · BangTongTien tự tính bằng `tinhTongHopDong()` ở trình duyệt. Nó nhanh, hiện ngay khi
       người dùng đang gõ, và KHÔNG biết gì về trần 30%, phạm vi chương trình hay cách tách
       thuế. Nó là một ước lượng.
     · Bảng này hiển thị đúng những con số backend trả về, kể cả phân bổ xuống từng dòng. Đây
       là con số hợp đồng sẽ mang.

   Khi có preview, màn phải hiện bảng NÀY. Ước lượng chỉ dùng lúc chưa có câu trả lời.

   Không có một phép cộng nào trong file này. Mọi số đều đến từ `preview`. */

interface Props {
  preview?: PreviewGia;
  /** Đang gọi backend — số cũ phải biến đi, không được đứng im như thể còn đúng. */
  dangTinh?: boolean;
  /** Input đã đổi nhưng chưa có kết quả mới: số hiện tại đã cũ. */
  daCu?: boolean;
  /** Đã thu bao nhiêu, dạng chuỗi thập phân từ backend. Bỏ trống thì không hiện phần công nợ. */
  daThu?: string;
  className?: string;
}

function Dong({
  label,
  value,
  manh,
  nhan,
}: {
  label: string;
  value: string;
  manh?: boolean;
  nhan?: 'giam' | 'canh-bao';
}) {
  return (
    <div className="flex items-baseline justify-between gap-2 py-1.5 text-sm">
      <span className="text-muted">{label}</span>
      <span
        className={cn(
          'tabular-nums',
          manh ? 'text-base font-bold text-ink' : 'text-ink',
          nhan === 'giam' ? 'text-ok' : undefined,
          nhan === 'canh-bao' ? 'text-bad' : undefined,
        )}
      >
        {value}
      </span>
    </div>
  );
}

/** Hiển thị một số tiền dạng chuỗi thập phân mà KHÔNG làm phép tính nào trên nó. */
function tien(chuoi: string | undefined): string {
  if (!chuoi) return '—';
  const [nguyen] = chuoi.split('.');
  const n = Number(nguyen);
  if (!Number.isFinite(n)) return chuoi;
  return new Intl.NumberFormat('vi-VN').format(n);
}

export function BangGiaBackend({ preview, dangTinh, daCu, daThu, className }: Props) {
  const t = useT();

  if (dangTinh || !preview) {
    return (
      <div className={cn('rounded-control bg-brand-tint px-3 py-4 text-sm text-muted', className)}>
        {dangTinh ? t('hopDong.gia.dangTinh') : t('hopDong.gia.chuaDuDuLieu')}
      </div>
    );
  }

  const phanTram = (Number(preview.effectiveRate) * 100).toFixed(1);

  return (
    <div
      className={cn(
        'rounded-control bg-brand-tint px-3 py-2',
        /* Số đã cũ thì phải TRÔNG như đã cũ. Người dùng không có cách nào khác để biết
           bảng này chưa theo kịp thao tác vừa rồi. */
        daCu ? 'opacity-50' : undefined,
        className,
      )}
      aria-busy={daCu ? true : undefined}
    >
      {daCu ? (
        <p className="pb-1 text-xs text-bad">{t('hopDong.gia.daCu')}</p>
      ) : null}

      <Dong label={t('hopDong.gia.tamTinh')} value={tien(preview.baseAmount)} />

      {/* Từng nguồn theo đúng thứ tự áp của PAY-02: khuyến mại → voucher → giảm tay. Backend đợt C
          trả số của TỪNG nguồn; backend cũ chỉ có `sourceDiscount` của một nguồn duy nhất. */}
      {preview.promotionCode ? (
        <Dong
          label={t('hopDong.gia.chuongTrinh', { ma: preview.promotionCode })}
          value={`- ${tien(preview.giamKhuyenMai ?? preview.sourceDiscount)}`}
          nhan="giam"
        />
      ) : null}

      {Number(preview.giamVoucher ?? 0) > 0 ? (
        <Dong
          label={t('dcGiam.gia.voucherDaTieu')}
          value={`(${tien(preview.giamVoucher)})`}
        />
      ) : null}

      {Number(preview.giamTay ?? 0) > 0 || (preview.discountSource === 'manual' && !preview.giamTay) ? (
        <Dong
          label={preview.canDuyet ? t('dcGiam.gia.giamTayChoDuyet') : t('hopDong.gia.giamNhapTay')}
          value={`- ${tien(preview.giamTay ?? preview.sourceDiscount)}`}
          nhan={preview.canDuyet ? 'canh-bao' : 'giam'}
        />
      ) : null}

      {Number(preview.lineDiscount) > 0 ? (
        <Dong
          label={t('hopDong.gia.giamTungDong')}
          value={`- ${tien(preview.lineDiscount)}`}
          nhan="giam"
        />
      ) : null}

      <Dong
        label={t('hopDong.gia.tongGiam')}
        value={`- ${tien(preview.discountAmount)}`}
        nhan="giam"
      />
      <Dong label={t('hopDong.gia.mucGiam')} value={`${phanTram}%`} />
      {/* Trần luôn hiện, kể cả khi chưa giảm đồng nào: người lập hợp đồng cần biết biên độ
          trước khi thương lượng, không phải sau khi bị từ chối. */}
      <Dong label={t('hopDong.gia.tran')} value={tien(preview.capAmount)} />

      {/* QĐ1 (13/10/2026, SRS PAY-02 / AC-020): giá niêm yết CHƯA VAT — VAT CỘNG THÊM sau mọi
          khoản giảm: niêm yết 10.000.000 → khách trả 10.800.000. totalNet là tiền sau giảm chưa
          thuế, totalGross = totalNet + totalTax là số khách trả. */}
      <div className="border-t border-line">
        <Dong label={t('hopDong.gia.truocThue')} value={tien(preview.totalNet)} />
        <Dong label={t('hopDong.gia.vatCongThem')} value={`+ ${tien(preview.totalTax)}`} />
      </div>
      <div className="border-t border-line">
        <Dong label={t('hopDong.gia.tongHopDong')} value={tien(preview.totalGross)} manh />
      </div>

      {daThu !== undefined ? (
        <div className="border-t border-line">
          <Dong label={t('hopDong.daThu')} value={tien(daThu)} />
        </div>
      ) : null}

      {preview.notes?.length ? (
        <ul className="border-t border-line pt-1.5 text-xs text-muted">
          {preview.notes.map((n) => (
            <li key={n}>{n}</li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}

/**
 * Phân bổ khoản giảm xuống từng dòng.
 *
 * Tách khỏi bảng tổng vì hai câu hỏi khác nhau: "hợp đồng này bao nhiêu tiền" và "vì sao dòng
 * này lại ra con số đó". Kế toán cần câu thứ hai khi đối soát.
 */
export function BangPhanBoDong({ preview }: { preview?: PreviewGia }) {
  const t = useT();
  if (!preview || preview.lines.length === 0) return null;

  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead>
          <tr className="border-b border-line text-left text-xs text-muted">
            <th className="py-1.5 pr-2 font-medium">{t('hopDong.gia.dong.sanPham')}</th>
            <th className="py-1.5 pr-2 text-right font-medium">{t('hopDong.gia.dong.soLuong')}</th>
            <th className="py-1.5 pr-2 text-right font-medium">{t('hopDong.gia.dong.niemYet')}</th>
            <th className="py-1.5 pr-2 text-right font-medium">{t('hopDong.gia.dong.giam')}</th>
            <th className="py-1.5 text-right font-medium">{t('hopDong.gia.dong.thanhTien')}</th>
          </tr>
        </thead>
        <tbody>
          {preview.lines.map((d) => (
            <tr key={d.lineNo} className="border-b border-line/50">
              <td className="py-1.5 pr-2 text-ink">{d.productName}</td>
              <td className="py-1.5 pr-2 text-right tabular-nums text-ink">{d.quantity}</td>
              <td className="py-1.5 pr-2 text-right tabular-nums text-ink">{tien(d.lineBase)}</td>
              <td className="py-1.5 pr-2 text-right tabular-nums text-ok">
                {/* Hai khoản giảm hiện RIÊNG: một do hạ đơn giá tại dòng này, một do khoản
                    giảm cấp hợp đồng phân bổ xuống. Gộp lại thì không ai đối soát được. */}
                {Number(d.lineDiscount) + Number(d.allocatedDiscount) > 0
                  ? `- ${tien(String(Number(d.lineDiscount) + Number(d.allocatedDiscount)))}`
                  : '—'}
              </td>
              <td className="py-1.5 text-right tabular-nums font-medium text-ink">
                {tien(d.grossAmount)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
