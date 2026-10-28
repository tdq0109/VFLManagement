'use client';

import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { useCongNoHopDong } from '../hooks/useTien';
import { TINH_TRANG_CONG_NO_TONE } from '../types';

/* ĐIỂM MÓC ĐỢT C (giám sát) — công nợ của một hợp đồng (PAY-12, việc 13).
   Thân do c_tien viết; chữ ký props do giám sát chốt, chỉ được THÊM prop tuỳ chọn.
   Đã gắn sẵn trong features/hop-dong/components/HopDongDetail.tsx (dưới bảng tổng tiền).

   Số liệu đọc thẳng từ backend (view v_cong_no_don) — KHÔNG tự cộng từ danh sách phiếu ở FE:
   hoàn huỷ gói không làm tăng nợ còn hoàn thu nhầm thì có, và chỉ một nơi được biết luật đó.
   Không có quyền xem (404) hoặc đơn chưa chốt thì không vẽ gì. */

export interface CongNoHopDongProps {
  /** id hợp đồng (contracts.id) — chuỗi như mọi id ở FE. */
  hopDongId: string;
  /** CLB bán hợp đồng. */
  locationId?: string;
}

export function CongNoHopDong({ hopDongId }: CongNoHopDongProps) {
  const t = useT();
  const q = useCongNoHopDong(hopDongId);
  const cn = q.data;
  if (!cn || cn.tinhTrang === 'khong-tinh') return null;

  const dong: { khoa: string; giaTri: number; am?: boolean }[] = [
    { khoa: 'dcTien.congNo.phaiTra', giaTri: cn.phaiTra },
    ...(cn.giamCongNo > 0 ? [{ khoa: 'dcTien.congNo.giamCongNo', giaTri: cn.giamCongNo, am: true }] : []),
    { khoa: 'dcTien.congNo.daThu', giaTri: cn.daThu, am: true },
    ...(cn.hoanThuNham > 0 ? [{ khoa: 'dcTien.congNo.hoanThuNham', giaTri: cn.hoanThuNham }] : []),
  ];

  return (
    <div className="space-y-1.5 rounded-control border border-line p-3 text-sm">
      <div className="flex items-center justify-between gap-2">
        <h3 className="font-bold text-ink">{t('dcTien.congNo.tieuDe')}</h3>
        <Pill tone={TINH_TRANG_CONG_NO_TONE[cn.tinhTrang]}>{t(`dcTien.congNo.tinhTrang.${cn.tinhTrang}`)}</Pill>
      </div>
      <dl className="space-y-0.5">
        {dong.map((d) => (
          <div key={d.khoa} className="flex justify-between gap-2">
            <dt className="text-muted">{t(d.khoa)}</dt>
            <dd className="tabular-nums">
              {d.am ? '−' : ''}
              {money(d.giaTri)}
            </dd>
          </div>
        ))}
        <div className="flex justify-between gap-2 border-t border-line pt-1 font-bold">
          <dt>{t('dcTien.congNo.conPhaiTra')}</dt>
          <dd className={cn.conPhaiTra > 0 ? 'tabular-nums text-bad' : 'tabular-nums text-ink'}>
            {money(cn.conPhaiTra)}
          </dd>
        </div>
      </dl>
      {cn.choXacMinh > 0 ? (
        <p className="text-xs text-warn">{t('dcTien.congNo.choXacMinh', { soTien: money(cn.choXacMinh) })}</p>
      ) : null}
      {cn.hoanHuyGoi > 0 ? (
        <p className="text-xs text-muted">{t('dcTien.congNo.hoanHuyGoi', { soTien: money(cn.hoanHuyGoi) })}</p>
      ) : null}
      {cn.conPhaiTra < 0 ? <p className="text-xs text-bad">{t('dcTien.congNo.thuVuot')}</p> : null}
    </div>
  );
}
