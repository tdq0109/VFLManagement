'use client';

import { Printer } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { useBienNhan } from '../hooks/useTien';

/* ĐIỂM MÓC ĐỢT C (giám sát) — nút in / in lại biên nhận của MỘT khoản thu (PAY-08, việc 12).
   Thân do c_tien viết; chữ ký props do giám sát chốt, chỉ được THÊM prop tuỳ chọn.
   Đã gắn sẵn cạnh từng phiếu thu trong HopDongDetail.tsx. Phiếu chưa xác nhận / đã huỷ: không in.

   Nút tự hỏi backend biên nhận của phiếu: phiếu chưa xác nhận trả 409 (PAY-08 "không sinh biên
   nhận cho khoản thu chưa xác nhận") nên nút không hiện — props không mang trạng thái xác minh, và
   tự suy ở FE là đoán. Bấm "In" mở trang in riêng (/bien-nhan/{id}); trang đó mới ĐẾM lần in, nên
   lần thứ hai trở đi tự ghi "BẢN SAO". Người không có RECEIPT_PRINT chỉ thấy số biên nhận. */

export interface BienNhanNutProps {
  /** payments.id của khoản thu. */
  phieuThuId: string;
  /** Phiếu đã huỷ (PAY-13) — biên nhận không in được nữa. */
  daHuy?: boolean;
  /** Thêm (c_tien): nhãn nút dài "In biên nhận" thay cho số biên nhận — dùng ngay sau khi thu. */
  nhanDai?: boolean;
}

export function BienNhanNut({ phieuThuId, daHuy, nhanDai }: BienNhanNutProps) {
  const t = useT();
  const user = useSession();
  const q = useBienNhan(daHuy ? undefined : phieuThuId);
  const bn = q.data;
  if (daHuy || !bn || bn.daHuy) return null;

  const inDuoc = coQuyenTaiClb(user, 'RECEIPT_PRINT', bn.clb.id);
  if (!inDuoc) {
    return <span className="shrink-0 text-xs text-muted">{bn.soBienNhan}</span>;
  }
  return (
    <button
      type="button"
      className="inline-flex shrink-0 items-center gap-1 text-xs font-medium text-brand hover:underline"
      title={t(bn.soLanIn > 0 ? 'dcTien.bienNhan.inLaiTitle' : 'dcTien.bienNhan.inTitle', {
        so: bn.soBienNhan,
        lan: bn.soLanIn,
      })}
      onClick={() => window.open(`/bien-nhan/${phieuThuId}`, '_blank', 'noopener')}
    >
      <Printer className="h-3.5 w-3.5" aria-hidden />
      {nhanDai ? t('dcTien.bienNhan.inBienNhan') : bn.soBienNhan}
    </button>
  );
}
