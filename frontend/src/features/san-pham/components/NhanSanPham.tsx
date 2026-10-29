'use client';

import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { donGiaMoiBuoi, giaBanCua, giaGomVat, giaMoiNguoi, thueSuatCua } from '../gia';
import {
  LOAI_HINH_KHOA,
  LOAI_SAN_PHAM_KHOA,
  NHOM_PT_KHOA,
  type GiaTheoKhuyenMai,
  type SanPham,
} from '../types';

/* Những mẩu hiển thị lặp ở bảng, thẻ, ngăn chi tiết và bảng giá. Gom về một chỗ
   để ba nơi không mô tả cùng một con số theo ba kiểu khác nhau. */

/** Quy cách gói: hạn dùng (tháng, và ngày nếu có), số buổi, số người — MỘT chỗ duy nhất nói về thời
    hạn (ngăn chi tiết không có dòng "Hạn dùng" riêng nữa, phản hồi 29/10). Món không có gì trong
    các thứ đó thì không hiện gì — viết "—" chỉ thêm rác. */
export function QuyCach({ sanPham, className }: { sanPham: SanPham; className?: string }) {
  const t = useT();
  const phan: string[] = [];
  if (sanPham.soThang) phan.push(t('sanPham.soThangGiaTri', { so: sanPham.soThang }));
  if (sanPham.thoiHanNgay) phan.push(t('sanPham.soNgayGiaTri', { so: sanPham.thoiHanNgay }));
  if (sanPham.soBuoi) phan.push(t('sanPham.soBuoiGiaTri', { so: sanPham.soBuoi }));
  if (sanPham.soNguoi && sanPham.soNguoi > 1) {
    phan.push(t('sanPham.soNguoiGiaTri', { so: sanPham.soNguoi }));
  }
  if (phan.length === 0) return null;
  return <span className={className}>{phan.join(' · ')}</span>;
}

/** Nhóm con của sản phẩm: loại hình tập với thẻ hội viên, nhóm gói với PT.
    Đây là thứ phân biệt MBS03 với MBSC03 và MBSG03, nên đừng bỏ khi bảng chật. */
export function NhomCon({ sanPham, className }: { sanPham: SanPham; className?: string }) {
  const t = useT();
  const khoa = sanPham.loaiHinh
    ? LOAI_HINH_KHOA[sanPham.loaiHinh]
    : sanPham.nhomPt
      ? NHOM_PT_KHOA[sanPham.nhomPt]
      : null;
  if (!khoa) return <span className={className}>{t(LOAI_SAN_PHAM_KHOA[sanPham.loai])}</span>;
  return <span className={className}>{t(khoa)}</span>;
}

/** Phạm vi CLB. Danh sách rỗng = bán ở mọi CLB, và câu đó phải viết ra chứ
    không để trống ô — ô trống đọc thành "chưa gán CLB nào nên chưa bán ở đâu". */
export function PhamViClb({ sanPham, className }: { sanPham: SanPham; className?: string }) {
  const t = useT();
  const ten = sanPham.locationNames ?? [];
  const so = sanPham.locationIds?.length ?? 0;
  if (so === 0) return <span className={className}>{t('chung.moiClb')}</span>;
  if (ten.length > 0) {
    return (
      <span className={className} title={ten.join(', ')}>
        {ten.length <= 2 ? ten.join(', ') : t('sanPham.soClb', { so: ten.length })}
      </span>
    );
  }
  return <span className={className}>{t('sanPham.soClb', { so })}</span>;
}

/** Giá khách trả (đã gồm VAT) đặt trên, giá chưa thuế đặt dưới.

    Thứ tự này cố ý: người bán đọc con số khách trả, kế toán mới cần số chưa
    thuế. Đảo lại là tư vấn viên đọc nhầm giá thấp hơn 8%. */
export function GiaHaiDong({ sanPham, className }: { sanPham: SanPham; className?: string }) {
  const t = useT();
  const gomVat = giaBanCua(sanPham);
  const coThue = (sanPham.thueSuat ?? 0) > 0;
  return (
    <span className={cn('inline-flex flex-col items-end leading-tight', className)}>
      <span className="font-semibold tabular-nums text-ink">{money(gomVat)}</span>
      <span className="text-[11px] text-muted">
        {coThue
          ? t('sanPham.chuaVatLa', { soTien: money(sanPham.giaNiemYet) })
          : t('sanPham.khongChiuThue')}
      </span>
    </span>
  );
}

/** Đơn giá một buổi / một người — con số sale đọc khi so gói. Không có thì
    không hiện gì. */
export function DonGiaPhu({ sanPham, className }: { sanPham: SanPham; className?: string }) {
  const t = useT();
  const buoi = donGiaMoiBuoi(sanPham);
  const nguoi = giaMoiNguoi(sanPham);
  const phan: string[] = [];
  if (buoi !== null) phan.push(t('sanPham.moiBuoiLa', { soTien: money(buoi) }));
  if (nguoi !== null) phan.push(t('sanPham.moiNguoiLa', { soTien: money(nguoi) }));
  if (phan.length === 0) return null;
  return <span className={className}>{phan.join(' · ')}</span>;
}

/** Mã các khuyến mãi đang áp lên sản phẩm. Giá ra (đã gồm VAT) của từng
    chương trình nằm ở `title`; bảng đầy đủ là tab Bảng giá. Không có chương
    trình nào thì hiện một gạch. */
export function KhuyenMaiDangAp({
  sanPham,
  ap,
  className,
}: {
  sanPham: SanPham;
  ap: GiaTheoKhuyenMai[];
  className?: string;
}) {
  if (ap.length === 0) return <span className={cn('text-muted', className)}>—</span>;
  const thue = thueSuatCua(sanPham);
  const title = ap
    .map((x) => `${x.khuyenMai.ma}: ${money(giaGomVat(x.giaSauGiam, thue))}`)
    .join('\n');
  return (
    <span className={cn('inline-flex flex-wrap gap-1', className)} title={title}>
      {ap.map((x) => (
        <span
          key={x.khuyenMai.id}
          className="rounded-[4px] border border-line px-1 font-mono text-[11px] text-ink"
        >
          {x.khuyenMai.ma}
        </span>
      ))}
    </span>
  );
}
