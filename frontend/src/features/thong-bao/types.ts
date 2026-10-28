/* SYS-05 — thông báo / việc nội bộ. Khớp `ThongBaoService.ThongBao` / `HopThu`. */

export type MucDoThongBao = 'info' | 'warning' | 'critical';

export interface ThongBao {
  id: string;
  /** Mã sự kiện, vd `lead.sla`, `duyet.hoan_tien`, `lich_pt.tu_huy`. */
  suKien: string;
  doiTuong: string;
  doiTuongId: string;
  locationId?: string | null;
  mucDo: MucDoThongBao;
  /** Tiêu đề và nội dung do backend soạn sẵn (tiếng Việt). */
  tieuDe: string;
  noiDung?: string | null;
  /** 'YYYY-MM-DD HH:mm' giờ VN. */
  hanXuLy?: string | null;
  taoLuc: string;
  daDoc: boolean;
  /** Điều kiện đã hết (đã giao Lead, đã duyệt…) — job tự đóng. */
  daXuLy: boolean;
}

export interface HopThu {
  chuaDoc: number;
  dangMo: number;
  items: ThongBao[];
}
