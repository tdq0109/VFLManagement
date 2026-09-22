'use client';

import { AlertTriangle, Lock, MoveDown, PauseCircle } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { donGiaMoiBuoi, giaBanCua, giaMoiNguoi } from '../gia';
import {
  LOAI_HINH_KHOA,
  LOAI_SAN_PHAM_KHOA,
  NHOM_PT_KHOA,
  type CanhBaoSanPham,
  type SanPham,
} from '../types';

/* Những mẩu hiển thị lặp ở bảng, thẻ, ngăn chi tiết và bảng giá. Gom về một chỗ
   để ba nơi không mô tả cùng một con số theo ba kiểu khác nhau. */

/** Quy cách gói: kỳ hạn tháng, số buổi, số người. Món không có gì trong ba thứ
    đó thì không hiện gì — vé ngày lẻ không có quy cách, viết "—" chỉ thêm rác. */
export function QuyCach({ sanPham, className }: { sanPham: SanPham; className?: string }) {
  const t = useT();
  const phan: string[] = [];
  if (sanPham.soThang) phan.push(t('sanPham.soThangGiaTri', { so: sanPham.soThang }));
  if (sanPham.soBuoi) phan.push(t('sanPham.soBuoiGiaTri', { so: sanPham.soBuoi }));
  if (sanPham.soNguoi && sanPham.soNguoi > 1) {
    phan.push(t('sanPham.soNguoiGiaTri', { so: sanPham.soNguoi }));
  }
  if (phan.length === 0 && sanPham.thoiHanNgay) {
    phan.push(t('sanPham.soNgayGiaTri', { so: sanPham.thoiHanNgay }));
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

const ICON_CANH_BAO: Record<CanhBaoSanPham, LucideIcon> = {
  'chua-gia-san': Lock,
  'km-pha-san': AlertTriangle,
  'bien-mong': MoveDown,
  'ngung-ban': PauseCircle,
};

const TONE_CANH_BAO: Record<CanhBaoSanPham, 'bad' | 'warn' | 'default'> = {
  'chua-gia-san': 'bad',
  'km-pha-san': 'bad',
  'bien-mong': 'warn',
  'ngung-ban': 'default',
};

/** Pill cảnh báo. `chiIcon` dùng trong bảng cho đỡ chật; chữ đầy đủ vẫn nằm ở
    `title` nên vẫn đọc được bằng chuột và bằng trình đọc màn hình. */
export function CanhBaoPills({
  canhBao,
  chiIcon = false,
  bo,
}: {
  canhBao: CanhBaoSanPham[];
  chiIcon?: boolean;
  /** Mã không cần hiện lại ở chỗ đã có cột riêng, ví dụ "ngừng bán" cạnh cột trạng thái. */
  bo?: CanhBaoSanPham[];
}) {
  const t = useT();
  const ds = bo ? canhBao.filter((c) => !bo.includes(c)) : canhBao;
  if (ds.length === 0) return null;

  return (
    <span className="inline-flex flex-wrap items-center gap-1">
      {ds.map((c) => {
        const Icon = ICON_CANH_BAO[c];
        const nhan = t(`sanPham.canhBao.${c}`);
        return (
          <Pill key={c} tone={TONE_CANH_BAO[c]} title={nhan} className="gap-1">
            <Icon className="h-3 w-3" aria-hidden />
            {chiIcon ? <span className="sr-only">{nhan}</span> : nhan}
          </Pill>
        );
      })}
    </span>
  );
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

/** Giá tốt nhất còn bán được, kèm mã chương trình kéo nó xuống. Bằng giá niêm
    yết thì chỉ hiện một gạch — không có khuyến mãi nào áp.

    `giaTotNhat` là số CHƯA VAT (mọi phép tính chạy trên giá chưa thuế), nên
    quy về giá khách trả trước khi hiện. */
export function GiaTotNhat({
  sanPham,
  giaTotNhat,
  maKhuyenMai,
}: {
  sanPham: SanPham;
  giaTotNhat: number;
  maKhuyenMai?: string;
}) {
  if (giaTotNhat >= sanPham.giaNiemYet) return <span className="text-muted">—</span>;
  const gomVat = Math.round(giaTotNhat * (1 + (sanPham.thueSuat ?? 0)));
  return (
    <span className="inline-flex flex-col items-end leading-tight">
      <span className="font-semibold tabular-nums text-ok">{money(gomVat)}</span>
      {maKhuyenMai ? <span className="font-mono text-[11px] text-muted">{maKhuyenMai}</span> : null}
    </span>
  );
}
