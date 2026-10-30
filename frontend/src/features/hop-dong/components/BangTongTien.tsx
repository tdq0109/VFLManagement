import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { tinhTongHopDong } from '../hop-dong';
import type { DongHopDong, KhuyenMaiApDung } from '../types';

/* Bảng tổng tiền. Thuần trình bày, nhưng con số tự tính bằng tinhTongHopDong():
   tổng không được lưu ở đâu cả, mọi nơi hiển thị phải đi qua đúng một hàm. */

interface Props {
  dong: readonly DongHopDong[];
  khuyenMai?: KhuyenMaiApDung;
  /** Có phần thu tiền thì truyền vào để hiện "đã thu / còn phải thu". */
  daThu?: number;
  /**
   * Tiền đã ghi phiếu nhưng CHƯA ai xác minh.
   *
   * Hiện riêng, không cộng vào `daThu`: gộp lại thì màn báo "đã thu đủ" trong khi backend vẫn
   * thấy còn thiếu, và luồng kẹt ở chỗ không ai hiểu vì sao (kiểm thử 24/09).
   */
  choXacMinh?: number;
  /**
   * Đợt C (PAY-02): từng nguồn giảm của hợp đồng — `HopDong.nguonGiam` của backend, mỗi dòng
   * `contract_discounts` một mục. Có thì hiện từng nguồn theo thứ tự KM → giảm tay thay cho một
   * dòng "tổng giảm" gộp. Tuỳ chọn: chỗ gọi cũ không truyền vẫn chạy như trước.
   */
  nguonGiam?: readonly NguonGiamDong[];
  className?: string;
}

/** Một nguồn giảm đã ghi của hợp đồng (khớp mục `nguonGiam` trong HopDongViews). */
export interface NguonGiamDong {
  nguon: 'program' | 'manual' | string;
  soTien: number | string;
  ma?: string | null;
  ten?: string | null;
  lyDo?: string | null;
}

/** Thứ tự áp PAY-02: khuyến mại trước, giảm tay sau. */
const THU_TU: Record<string, number> = { program: 0, manual: 2 };

function Dong({ label, value, manh }: { label: string; value: string; manh?: boolean }) {
  return (
    <div className="flex items-baseline justify-between gap-2 py-1.5 text-sm">
      <span className="text-muted">{label}</span>
      <span className={cn('tabular-nums', manh ? 'text-base font-bold text-ink' : 'text-ink')}>
        {value}
      </span>
    </div>
  );
}

export function BangTongTien({ dong, khuyenMai, daThu, choXacMinh, nguonGiam, className }: Props) {
  const t = useT();
  /* Bản tính KHÔNG đặt tên `t` nữa — `t` nay là hàm dịch của `useT()`. */
  /* Không truyền khuyenMai: donGia từ API đã trừ khuyến mãi rồi. */
  const so = tinhTongHopDong(dong);
  const con = daThu === undefined ? undefined : Math.max(0, so.tong - daThu);

  return (
    <div className={cn('rounded-control bg-brand-tint px-3 py-2', className)}>
      <Dong label={t('hopDong.tamTinh', { so: dong.length })} value={money(so.tamTinh)} />
      {/* Hiện theo `giam > 0`, không theo `khuyenMai`: khoản giảm có thể đến từ việc hạ đơn
          giá ở từng dòng mà chẳng có chương trình nào. Gác bằng `khuyenMai` thì một hợp đồng
          giảm dòng sẽ hiện tạm tính và tổng lệch nhau mà không dòng nào giải thích vì sao. */}
      {nguonGiam && nguonGiam.length > 0
        ? [...nguonGiam]
            .sort((a, b) => (THU_TU[a.nguon] ?? 1) - (THU_TU[b.nguon] ?? 1))
            .map((n) => (
              <Dong
                key={n.nguon}
                label={n.nguon === 'program'
                  ? t('hopDong.khuyenMaiMa', { ma: n.ma ?? khuyenMai?.ma ?? '' })
                  : t('hopDong.gia.giamNhapTay')}
                /* V48: chương trình chỉ tặng kèm ghi dòng 0 đồng — nói "Chỉ tặng kèm" thay vì "- 0 ₫";
                   quà nằm trên từng dòng gói. */
                value={n.nguon === 'program' && Number(n.soTien) === 0
                  ? t('khuyenMai.loaiGiam.tang-kem')
                  : `- ${money(Number(n.soTien))}`}
              />
            ))
        : null}
      {so.giam > 0 && !(nguonGiam && nguonGiam.length > 0) ? (
        <Dong
          label={
            khuyenMai
              ? t('hopDong.khuyenMaiMa', { ma: khuyenMai.ma })
              : t('hopDong.tongGiamDaAp')
          }
          value={`- ${money(so.giam)}`}
        />
      ) : null}
      {/* QĐ1: VAT cộng thêm sau mọi khoản giảm. */}
      <Dong label={t('hopDong.truocThue')} value={money(so.truocThue)} />
      <Dong label={t('hopDong.vatCongThem')} value={money(so.vat)} />
      <div className="border-t border-line">
        <Dong label={t('hopDong.tongHopDong')} value={money(so.tong)} manh />
      </div>
      {daThu !== undefined ? (
        <div className="border-t border-line">
          <Dong label={t('hopDong.daThu')} value={money(daThu)} />
          {choXacMinh ? (
            <div className="flex items-baseline justify-between gap-2 py-1.5 text-sm">
              <span className="text-warn">{t('hopDong.choXacMinh')}</span>
              <span className="tabular-nums text-warn">{money(choXacMinh)}</span>
            </div>
          ) : null}
          <div className="flex items-baseline justify-between gap-2 py-1.5 text-sm">
            <span className="text-muted">{t('hopDong.conPhaiThu')}</span>
            <span
              className={cn(
                'text-base font-bold tabular-nums',
                con === 0 ? 'text-ok' : 'text-bad',
              )}
            >
              {money(con)}
            </span>
          </div>
        </div>
      ) : null}
    </div>
  );
}
