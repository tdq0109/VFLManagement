import type { LyDo } from '@/lib/i18n';
import { quaHanChamSoc } from './flow';
import { mocLich, quaHan } from './thoiGian';
import type { LeadTomTat } from './types';

/* "Việc kế tiếp" của một lead — câu ngắn hiện ở bảng và thẻ Kanban để sale
   biết phải làm gì mà không mở chi tiết. Hàm thuần: trả khoá + mốc thời gian
   (cũng là khoá) để màn tự dịch. */

export type TongViec = 'binh-thuong' | 'gap' | 'canh-bao' | 'xong' | 'tat';

export interface ViecKeTiep {
  khoa: string;
  thamSo?: Record<string, string | number>;
  /** Mốc thời gian đi kèm, điền vào chỗ {luc} sau khi dịch. */
  luc?: LyDo;
  tong: TongViec;
}

export function viecKeTiep(l: LeadTomTat, now: Date): ViecKeTiep {
  switch (l.stage) {
    case 'lost':
      return { khoa: 'lead.viec.daDong', thamSo: { lyDo: l.lyDoKhongDangKy ?? '—' }, tong: 'tat' };
    case 'won':
      return l.laHoiVien
        ? { khoa: 'lead.viec.laHoiVien', thamSo: { ma: l.maHoiVien ?? '' }, tong: 'xong' }
        : { khoa: 'lead.viec.chuaVeMbs', tong: 'gap' };
    default:
      break;
  }

  if (!l.saleId) return { khoa: 'lead.viec.giaoSale', tong: 'canh-bao' };

  if (l.stage === 'booked' && l.lichHen?.trangThai === 'scheduled') {
    const qua = Date.parse(l.lichHen.batDau) < now.getTime();
    return qua
      ? { khoa: 'lead.viec.henQuaGio', luc: mocLich(l.lichHen.batDau, now), tong: 'gap' }
      : { khoa: 'lead.viec.henTuVan', luc: mocLich(l.lichHen.batDau, now), tong: 'binh-thuong' };
  }

  if ((l.stage === 'trial_club' || l.stage === 'trial_pt') && l.tapThu) {
    if (l.tapThu.trangThai === 'booked') {
      const qua = Date.parse(l.tapThu.batDau) < now.getTime();
      return {
        khoa: qua ? 'lead.viec.tapThuQuaGio' : 'lead.viec.tapThu',
        luc: mocLich(l.tapThu.batDau, now),
        tong: qua ? 'gap' : 'binh-thuong',
      };
    }
    if (l.tapThu.trangThai === 'completed') {
      return { khoa: 'lead.viec.chotSauTapThu', tong: quaHanChamSoc(l, now) ? 'gap' : 'binh-thuong' };
    }
  }

  if (quaHanChamSoc(l, now) && l.henChamSocLuc) {
    return { khoa: 'lead.viec.quaHan', luc: quaHan(l.henChamSocLuc, now), tong: 'gap' };
  }

  switch (l.stage) {
    case 'new':
      return { khoa: 'lead.viec.lienHeDau', tong: 'canh-bao' };
    case 'caring':
      return l.henChamSocLuc
        ? { khoa: 'lead.viec.goiLai', luc: mocLich(l.henChamSocLuc, now), tong: 'binh-thuong' }
        : { khoa: 'lead.viec.chuaHen', tong: 'canh-bao' };
    case 'booked':
      return { khoa: 'lead.viec.thieuLichHen', tong: 'gap' };
    case 'visited':
      return { khoa: 'lead.viec.moiTapThu', tong: 'binh-thuong' };
    default:
      return l.henChamSocLuc
        ? { khoa: 'lead.viec.goiLai', luc: mocLich(l.henChamSocLuc, now), tong: 'binh-thuong' }
        : { khoa: 'lead.viec.theoDoi', tong: 'binh-thuong' };
  }
}
