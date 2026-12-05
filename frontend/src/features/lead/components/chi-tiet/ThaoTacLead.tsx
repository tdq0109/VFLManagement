'use client';

import type { ReactNode } from 'react';
import {
  CalendarClock,
  CalendarPlus,
  CalendarX,
  CircleSlash,
  ClipboardCheck,
  Dumbbell,
  FileSignature,
  Handshake,
  MapPin,
  MoveRight,
  MessageSquarePlus,
  Pencil,
  RefreshCw,
  RotateCcw,
  Ticket,
  UserPlus,
  type LucideIcon,
} from 'lucide-react';
import { HopThoai, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { keHoachThaoTac, type LoaiThaoTac } from '../../thaoTac';
import type { DanhMucLead, LeadChiTiet } from '../../types';
import { GhiChamSocForm } from './GhiChamSocForm';
import {
  CapNhatHenForm,
  ChotForm,
  ChuyenGiaiDoanForm,
  DenClbForm,
  DongLeadForm,
  KetQuaTapThuForm,
  LichHenForm,
  TapThuForm,
} from './HanhDong';
import { HoSoKhach } from './HoSoKhach';
import { ParqPanel } from './ParqPanel';
import { CapVeForm } from '@/features/ve-trai-nghiem';

/* Hộp thoại thao tác trên một lead. Nút mở nằm ở cột "Bước tiếp theo"
   (LeadDetailSidePanel) và nút "Sửa hồ sơ" của tab Hồ sơ; mỗi thao tác có form
   mở trong MỘT hộp thoại riêng, đủ rộng, có tiêu đề rõ; xong thì tự đóng và
   toast báo kết quả. */

export interface ThaoTacDangMo {
  id: LoaiThaoTac;
  /** Sửa hồ sơ: ô cần tới ngay khi mở. */
  oDau?: string;
}

/** Biểu tượng của từng thao tác — dùng chung cho nút ở cột Bước tiếp theo. */
export const ICON_THAO_TAC: Record<LoaiThaoTac, LucideIcon> = {
  'lich-hen': CalendarPlus,
  'doi-hen': CalendarClock,
  'vang-hen': CalendarX,
  'huy-hen': CalendarX,
  'den-clb': MapPin,
  'tap-thu': Dumbbell,
  'tap-thu-pt': Dumbbell,
  'ket-qua-tap': Dumbbell,
  've-trai-nghiem': Ticket,
  chot: Handshake,
  'lap-hop-dong': FileSignature,
  dong: CircleSlash,
  'giao-sale': UserPlus,
  'ghi-cham-soc': MessageSquarePlus,
  'sua-ho-so': Pencil,
  'do-mbs': RefreshCw,
  'co-hoi-moi': RotateCcw,
  'chuyen-giai-doan': MoveRight,
  parq: ClipboardCheck,
};

/* ---------------- hộp thoại ---------------- */

interface HopProps {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  dangMo: ThaoTacDangMo | null;
  onDong: () => void;
}

export function HopThaoTac({ lead, danhMuc, dangMo, onDong }: HopProps) {
  const t = useT();
  if (!dangMo) return null;
  const { chinh, phu } = keHoachThaoTac(lead, true);
  /* Nhãn đúng ngữ cảnh (VD "Khách đã đến CLB" hay "Khách đến không hẹn") lấy
     từ chính kế hoạch thao tác; thao tác luôn có thì nhãn cố định. */
  const theoBuoc = [chinh, ...phu].find((x) => x?.id === dangMo.id);
  const tieuDe =
    dangMo.id === 'ghi-cham-soc'
      ? t('lead.thaoTac.ghiChamSoc')
      : dangMo.id === 'sua-ho-so'
        ? t('lead.thaoTac.suaHoSo')
        : dangMo.id === 'parq'
          ? t('lead.parq.title')
          : theoBuoc
          ? t(theoBuoc.nhanKhoa)
          : '';

  const fp = { lead, danhMuc, onXong: onDong };
  let noiDung: ReactNode = null;
  let moTa: string | undefined;
  switch (dangMo.id) {
    case 'ghi-cham-soc':
      moTa = t('lead.thaoTac.ghiChamSocMoTa');
      noiDung = <GhiChamSocForm lead={lead} onXong={onDong} />;
      break;
    case 'sua-ho-so':
      moTa = t('lead.thaoTac.suaHoSoMoTa');
      noiDung = <HoSoKhach lead={lead} danhMuc={danhMuc} onXong={onDong} oDau={dangMo.oDau} />;
      break;
    case 'parq':
      moTa = t('lead.parq.description', { ten: lead.khachHang.hoTen });
      noiDung = <ParqPanel lead={lead} onDone={onDong} />;
      break;
    case 'lich-hen':
      noiDung = <LichHenForm {...fp} />;
      break;
    case 'doi-hen':
    case 'vang-hen':
    case 'huy-hen':
      noiDung = lead.lichHen ? (
        <CapNhatHenForm
          {...fp}
          lichHen={lead.lichHen}
          ketQua={dangMo.id === 'doi-hen' ? 'reschedule' : dangMo.id === 'vang-hen' ? 'no_show' : 'cancelled'}
        />
      ) : null;
      break;
    case 'den-clb':
      noiDung = <DenClbForm {...fp} />;
      break;
    case 'tap-thu':
      noiDung = <TapThuForm {...fp} />;
      break;
    case 'tap-thu-pt':
      noiDung = <TapThuForm {...fp} coDinh="pt" />;
      break;
    case 'ket-qua-tap':
      noiDung = lead.tapThu ? <KetQuaTapThuForm {...fp} tapThu={lead.tapThu} /> : null;
      break;
    case 've-trai-nghiem':
      moTa = t('veTraiNghiem.capVeMoTa');
      noiDung = <CapVeForm lead={lead} onXong={onDong} />;
      break;
    case 'chot':
      noiDung = <ChotForm {...fp} />;
      break;
    case 'lap-hop-dong':
      noiDung = <ChotForm {...fp} lapNgay />;
      break;
    case 'dong':
      noiDung = <DongLeadForm {...fp} />;
      break;
    case 'chuyen-giai-doan':
      noiDung = <ChuyenGiaiDoanForm {...fp} />;
      break;
    default:
      noiDung = null;
  }
  /* Lead đổi bước ở chỗ khác khiến thao tác không còn hợp lệ → không mở. */
  if (!noiDung || !tieuDe) return null;

  return (
    <HopThoai
      open
      onOpenChange={(o) => {
        if (!o) onDong();
      }}
      title={tieuDe}
      description={moTa ?? `${lead.khachHang.hoTen} · ${lead.khachHang.maKhach}`}
      size={
        dangMo.id === 'sua-ho-so' || dangMo.id === 'chot' || dangMo.id === 'lap-hop-dong'
          ? 'xl'
          : dangMo.id === 'parq'
            ? 'lg'
            : 'md'
      }
      focusODau
    >
      <VungNhap>{noiDung}</VungNhap>
    </HopThoai>
  );
}
