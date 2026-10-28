import { STAGES_MO } from './flow';
import type { BoLocLead, PheuLead } from './types';

/* Hàng việc của Sale/PT — dùng chung cho thẻ "Việc hôm nay" ở màn Hiệu suất
   của tôi và các tab ở Màn làm việc, để hai nơi đếm và lọc giống hệt nhau.
   Hàm thuần, không React, không t(). Nhãn: t(`lead.viec.${ma}`). */

export type ViecSale = 'hen-hom-nay' | 'lead-moi' | 'qua-han' | 'cho-chot' | 'chua-co-so' | 'tat-ca';

export const VIEC_SALE: readonly ViecSale[] = ['hen-hom-nay', 'lead-moi', 'qua-han', 'cho-chot', 'chua-co-so', 'tat-ca'];

/** Bốn việc hiện trên thẻ "Việc hôm nay" của màn Hiệu suất của tôi. */
export const VIEC_HOM_NAY: readonly ViecSale[] = ['hen-hom-nay', 'lead-moi', 'qua-han', 'cho-chot'];

export const HREF_HIEU_SUAT_CUA_TOI = '/lead/cua-toi';
export const HREF_MAN_LAM_VIEC = '/lead/cua-toi/lam-viec';

export function laViecSale(v: unknown): v is ViecSale {
  return typeof v === 'string' && (VIEC_SALE as readonly string[]).includes(v);
}

/** Bộ lọc danh sách lead ứng với một việc. */
export function boLocCuaViec(viec: ViecSale): Pick<BoLocLead, 'buoc' | 'locNhanh'> {
  switch (viec) {
    case 'hen-hom-nay':
      return { locNhanh: 'hen-hom-nay' };
    case 'lead-moi':
      return { buoc: 'assigned' };
    case 'qua-han':
      return { locNhanh: 'qua-han' };
    case 'cho-chot':
      return { buoc: 'trial' };
    case 'chua-co-so':
      return { locNhanh: 'chua-co-so' };
    case 'tat-ca':
      return {};
  }
}

/** Số lead của một việc, lấy từ phễu đã lọc theo chính người dùng. */
export function soViec(pheu: PheuLead | undefined, viec: ViecSale): number | undefined {
  if (!pheu) return undefined;
  const s = pheu.theoStage;
  switch (viec) {
    case 'hen-hom-nay':
    case 'qua-han':
    case 'chua-co-so':
      return pheu.locNhanh[viec];
    case 'lead-moi':
      return s.assigned;
    case 'cho-chot':
      return s.trial;
    case 'tat-ca':
      return STAGES_MO.reduce((a, st) => a + (s[st] ?? 0), 0);
  }
}

/** Màu số đếm: việc gấp tô đỏ, việc cần chú ý tô cam. */
export const TONG_VIEC: Record<ViecSale, 'bad' | 'warn' | 'ink'> = {
  'hen-hom-nay': 'ink',
  'lead-moi': 'warn',
  'qua-han': 'bad',
  'cho-chot': 'ink',
  'chua-co-so': 'warn',
  'tat-ca': 'ink',
};

/** Lọc "lead của tôi" khi tài khoản chưa gắn hồ sơ nhân viên: không phải id hợp lệ nên backend
    trả rỗng (lead gắn theo id NHÂN VIÊN). Không dùng '__none' — mã đó nghĩa là "chưa giao sale". */
export const KHONG_CO_NHAN_VIEN = 'khong-co-nhan-vien';
