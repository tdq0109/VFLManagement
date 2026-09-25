'use client';

import { useT } from '@/components/shell/NgonNguProvider';
import { SALE_CHUA_GIAO } from '../flow';
import type { BoLocLead, DanhMucLead, SapXepLead } from '../types';

/* Ba ô chọn phụ: nguồn, sale phụ trách, sắp xếp. CLB lấy từ thanh trên cùng
   (LocationProvider), không lặp ở đây. */

const SAP_XEP: readonly SapXepLead[] = ['henChamSocLuc', '-capNhatLuc', '-taoLuc', 'stage'];

interface Props {
  value: BoLocLead;
  onChange: (next: BoLocLead) => void;
  danhMuc?: DanhMucLead;
  sapXep: SapXepLead;
  onSapXep: (s: SapXepLead) => void;
  /** Ẩn ô chọn sale — màn Việc của tôi luôn lọc theo chính người dùng. */
  anSale?: boolean;
}

export function LeadFilters({ value, onChange, danhMuc, sapXep, onSapXep, anSale = false }: Props) {
  const t = useT();
  const oChon = 'field h-9 py-1.5 text-sm';

  return (
    <>
      <label className="min-w-[150px] flex-1 sm:flex-none">
        <span className="sr-only">{t('lead.boLoc.nguon')}</span>
        <select
          className={oChon}
          value={value.maNguon ?? ''}
          onChange={(e) => onChange({ ...value, maNguon: e.target.value || undefined })}
        >
          <option value="">{t('lead.boLoc.moiNguon')}</option>
          {danhMuc?.nguon.map((n) => (
            <option key={n.id} value={n.ma}>
              {n.ma === 'PAGE' ? t('lead.nguon.page') : n.ma === 'DATA_REPORT' ? t('lead.nguon.data') : n.ten}
            </option>
          ))}
        </select>
      </label>

      {anSale ? null : (
      <label className="min-w-[150px] flex-1 sm:flex-none">
        <span className="sr-only">{t('lead.boLoc.sale')}</span>
        <select
          className={oChon}
          value={value.saleId ?? ''}
          onChange={(e) => onChange({ ...value, saleId: e.target.value || undefined })}
        >
          <option value="">{t('lead.boLoc.moiSale')}</option>
          <option value={SALE_CHUA_GIAO}>{t('lead.chuaGiaoSale')}</option>
          {danhMuc?.sale.map((s) => (
            <option key={s.id} value={s.id}>
              {s.hoTen}
            </option>
          ))}
        </select>
      </label>
      )}

      <label className="min-w-[160px] flex-1 sm:flex-none">
        <span className="sr-only">{t('lead.boLoc.sapXep')}</span>
        <select className={oChon} value={sapXep} onChange={(e) => onSapXep(e.target.value as SapXepLead)}>
          {SAP_XEP.map((s) => (
            <option key={s} value={s}>
              {t(`lead.sapXep.${s}`)}
            </option>
          ))}
        </select>
      </label>
    </>
  );
}
