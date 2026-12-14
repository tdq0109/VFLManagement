'use client';

/* ĐIỂM MÓC ĐỢT C (giám sát) — khu "giảm tay chờ duyệt" trên chi tiết hợp đồng (ORD-01, việc 17):
   hiện yêu cầu đang chờ / đã duyệt / bị từ chối, và nút Duyệt / Từ chối cho người có
   DISCOUNT_APPROVE_L1 / _L2 (người lập cũng duyệt được, nhật ký ghi lại).
   Thân do c_donhang viết; chữ ký props do giám sát chốt, chỉ được THÊM prop tuỳ chọn.
   Đã gắn sẵn trong HopDongDetail.tsx (dưới bảng tổng tiền). */

import { useT } from '@/components/shell/NgonNguProvider';
import { useDuyetGiamCuaHopDong } from '../hooks/useDuyetGiam';
import { DuyetGiamThe } from './DuyetGiamThe';

export interface DuyetGiamTayKhuProps {
  hopDongId: string;
  locationId?: string;
  /** Trạng thái FE của hợp đồng — khu chỉ có việc khi còn 'bao-gia'. */
  trangThai: string;
}

/**
 * Chỉ tải khi hợp đồng còn ở Báo giá: sau chốt bán, mức giảm đã được duyệt (hoặc không cần) và
 * khu này không còn gì để làm. Không có yêu cầu nào thì không vẽ gì — hợp đồng trong hạn mức
 * không cần một khung trống báo "không cần duyệt".
 */
export function DuyetGiamTayKhu({ hopDongId, trangThai }: DuyetGiamTayKhuProps) {
  const t = useT();
  const q = useDuyetGiamCuaHopDong(hopDongId, trangThai === 'bao-gia');
  const d = q.data;
  if (trangThai !== 'bao-gia' || !d || (!d.yeuCau && d.tinhTrang === 'khong-can')) return null;

  return (
    <section className="space-y-2" aria-label={t('dcGiam.tieuDeKhu')}>
      <h3 className="text-sm font-medium text-ink">{t('dcGiam.tieuDeKhu')}</h3>
      {d.tinhTrang === 'cho-duyet' || d.tinhTrang === 'tu-choi' ? (
        <p className="text-xs text-warn">{t(`dcGiam.chanChotBan.${d.tinhTrang}`)}</p>
      ) : null}
      {d.yeuCau ? <DuyetGiamThe yc={d.yeuCau} /> : null}
    </section>
  );
}
