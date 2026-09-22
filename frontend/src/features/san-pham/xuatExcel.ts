import { toIsoDate } from '@/lib/format';
import { bangThanhSheet, taiVeXlsx } from '@/packages/xlsx-writer';
import type { DongSanPhamMan } from './gia';
import { LOAI_SAN_PHAM_KHOA, SAN_PHAM_STATUS_KHOA } from './types';

/* Xuất danh mục ra .xlsx — kế toán và ban giám đốc vẫn làm việc trên bảng tính,
   nên màn phải nhả được đúng thứ họ đang nhìn.

   Hàm nhận sẵn `t` thay vì tự gọi useT(): đây là hàm thuần, gọi được từ trình
   xử lý sự kiện mà không kéo theo React.

   Tiêu đề cột KHÔNG chứa chữ "ngày": `bangThanhSheet` coi mọi cột có chữ đó là
   cột ngày tháng và đổi giá trị sang số serial của Excel — "Thời hạn (ngày)" mà
   để nguyên là cả cột ra ngày tháng vô nghĩa. */

type Dich = (key: string, thamSo?: Record<string, string | number>) => string;

export function xuatDanhMucXlsx(
  rows: DongSanPhamMan[],
  t: Dich,
  { hienClb }: { hienClb: boolean },
): void {
  const tieuDe = [
    t('chung.ma'),
    t('sanPham.tenSanPham'),
    t('sanPham.loaiThe'),
    t('sanPham.nhomCon'),
    t('sanPham.soThang'),
    t('sanPham.soBuoi'),
    t('sanPham.soNguoi'),
    t('sanPham.giaNiemYetChuaVat'),
    t('sanPham.giaBan'),
    t('sanPham.uuDaiToiDa'),
    t('sanPham.giaSan'),
    t('sanPham.giaTotNhat'),
    ...(hienClb ? [t('chung.clb')] : []),
    t('chung.trangThai'),
  ];

  const bang = [
    tieuDe,
    ...rows.map(({ sanPham: sp, giaTotNhat }) => {
      const thue = 1 + (sp.thueSuat ?? 0);
      const nhomCon = sp.loaiHinh
        ? t(`sanPham.loaiHinh.${sp.loaiHinh}`)
        : sp.nhomPt
          ? t(`sanPham.nhomPt.${sp.nhomPt}`)
          : '';
      return [
        sp.maSanPham,
        sp.ten,
        t(LOAI_SAN_PHAM_KHOA[sp.loai]),
        nhomCon,
        sp.soThang ?? '',
        sp.soBuoi ?? '',
        sp.soNguoi ?? '',
        sp.giaNiemYet,
        Math.round(sp.giaNiemYet * thue),
        sp.uuDaiToiDa ? `${Math.round(sp.uuDaiToiDa * 100)}%` : '',
        sp.giaSan > 0 ? sp.giaSan : '',
        Math.round(giaTotNhat * thue),
        ...(hienClb
          ? [sp.locationNames && sp.locationNames.length > 0 ? sp.locationNames.join(', ') : t('chung.moiClb')]
          : []),
        t(SAN_PHAM_STATUS_KHOA[sp.trangThai]),
      ];
    }),
  ];

  const rong = [14, 38, 12, 16, 10, 8, 8, 16, 16, 10, 16, 10, 16, ...(hienClb ? [22] : []), 14];
  taiVeXlsx(
    [bangThanhSheet(t('sanPham.danhMuc.tieuDe'), bang, rong)],
    `danh-muc-san-pham-${toIsoDate(new Date())}.xlsx`,
  );
}
