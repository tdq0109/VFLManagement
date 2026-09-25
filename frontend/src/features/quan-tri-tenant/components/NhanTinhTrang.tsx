'use client';

import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ngayConLai, tinhTrang, type TenantTomTat } from '../types';

/* Nhãn trạng thái một doanh nghiệp: Nền tảng · Dùng thử (còn N ngày) ·
   Hết hạn · Tạm ngưng · Đang hoạt động. */
export function NhanTinhTrang({ tenant }: { tenant: Pick<TenantTomTat, 'trangThai' | 'hetHan' | 'nenTang' | 'dungThu' | 'dungThuDen'> }) {
  const t = useT();
  const tt = tinhTrang(tenant);
  const con = tenant.dungThu ? ngayConLai(tenant.dungThuDen) : null;
  return (
    <span className="inline-flex flex-wrap items-center gap-1">
      {tenant.nenTang ? <Pill>{t('tenant.nhan.nenTang')}</Pill> : null}
      {tt === 'tam-ngung' ? (
        <Pill tone="bad">{t('tenant.nhan.tamNgung')}</Pill>
      ) : tt === 'het-han' ? (
        <Pill tone="bad">{t('tenant.nhan.hetHan')}</Pill>
      ) : tenant.dungThu ? (
        <Pill tone="warn">{con === null ? t('tenant.nhan.dungThu') : t('tenant.nhan.dungThuCon', { so: Math.max(con, 0) })}</Pill>
      ) : (
        <Pill tone="ok">{t('tenant.nhan.hoatDong')}</Pill>
      )}
    </span>
  );
}
