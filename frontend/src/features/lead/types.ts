import type { PageQuery, Vnd } from '@/lib/api/types';

/* Kiểu dữ liệu của màn Khách tiềm năng, khớp schema SAU migration
   20260916_lead_flow_alignment (Lead Flow 8 stage).

   Giá trị stage giữ nguyên chuỗi của DB (leads.stage, ck_leads_stage) — không
   dịch sang tên tiếng Việt ở tầng dữ liệu, để .NET và frontend nói cùng một
   thứ tiếng. Nhãn hiện lên màn lấy từ i18n: t(`lead.stage.${stage}`). */

/** leads.stage — đúng 8 giá trị ck_leads_stage cho phép. */
export type LeadStage =
  | 'new'
  | 'caring'
  | 'booked'
  | 'visited'
  | 'trial_club'
  | 'trial_pt'
  | 'won'
  | 'lost';

/** leads.opportunity_type */
export type LoaiCoHoi = 'new_sale' | 'renewal';

/** lead_sources.code. PAGE và DATA_REPORT là hai nguồn của flow, migration tạo
    sẵn; các mã khác do vận hành thêm nên để string. */
export type MaNguon = 'PAGE' | 'DATA_REPORT' | (string & {});

export interface NguonLead {
  id: string;
  ma: MaNguon;
  ten: string;
}

/** source_details — nguồn cấp 2 (chiến dịch, file data…). */
export interface NguonChiTiet {
  id: string;
  nguonId: string;
  ma: string;
  ten: string;
}

export interface NhanVienRutGon {
  id: string;
  hoTen: string;
  /** staff | leader | coach… */
  vaiTro: string;
  locationId: string;
}

export interface DichVu {
  id: string;
  ten: string;
}

/** customers — phần màn Lead cần. */
export interface KhachHang {
  id: string;
  /** customer_code, DB tự sinh (HV0004…). */
  maKhach: string;
  hoTen: string;
  soDienThoai?: string;
  facebookUrl?: string;
  /** ID theo Facebook Page, lấy từ inbox — dùng chống trùng. */
  facebookPsid?: string;
  /** has_phone, cột tự tính: true = "Có số", false = "Chưa có số". */
  coSo: boolean;
  /** customers.notes — ghi chú theo khách (dùng chung mọi màn), khác nhuCau
      của riêng cơ hội này. */
  ghiChu?: string;
}

/* ---------- Bằng chứng thực tế cho từng stage (v_lead_funnel) ---------- */

/** consultation_appointments.status */
export type TrangThaiLichHen = 'scheduled' | 'arrived' | 'no_show' | 'cancelled';

export interface LichHen {
  id: string;
  batDau: string;
  ketThuc: string;
  nhanVienId: string;
  nhanVienTen: string;
  trangThai: TrangThaiLichHen;
  ghiChu?: string;
}

/** club_visits */
export interface LuotDen {
  id: string;
  denLuc: string;
  roiLuc?: string;
  leTanTen?: string;
  saleTen?: string;
  ptTen?: string;
  ketQua?: string;
}

/** Loại buổi tập thử: sessions.session_kind = 'pt' → trial_pt, còn lại → trial_club. */
export type LoaiTapThu = 'club' | 'pt';

/** bookings.status của buổi tập thử. */
export type TrangThaiTapThu = 'booked' | 'checked_in' | 'completed' | 'no_show' | 'cancelled';

/** trial_outcomes */
export type KetQuaTapThu = 'hai-long' | 'can-nhac' | 'khong-phu-hop';

export interface BuoiTapThu {
  id: string;
  /** bookings.trial_code */
  maTapThu: string;
  loai: LoaiTapThu;
  batDau: string;
  hlvId?: string;
  hlvTen?: string;
  trangThai: TrangThaiTapThu;
  ketQua?: KetQuaTapThu;
}

/** orders gắn lead — điều kiện ck_leads_won_has_order. */
export interface HopDongRutGon {
  id: string;
  maHopDong: string;
  tenGoi: string;
  tongTien: Vnd;
  daThu: Vnd;
  locationId: string;
  /** payments.id của phiếu thu làm lead chuyển won. */
  phieuThuId?: string;
  maPhieuThu?: string;
}

/* ---------- Lead ---------- */

/** Một dòng của danh sách. */
export interface LeadTomTat {
  id: string;
  khachHang: KhachHang;
  /** null = chưa gắn CLB (kho chung). Lead gắn CLB khi chốt hợp đồng. */
  locationId?: string | null;
  locationTen?: string | null;
  stage: LeadStage;
  loaiCoHoi: LoaiCoHoi;
  nguon?: NguonLead;
  nguonChiTiet?: NguonChiTiet;
  /** need_note */
  nhuCau?: string;
  dichVuQuanTamId?: string;
  dichVuQuanTamTen?: string;
  saleId?: string;
  saleTen?: string;
  /** next_follow_up_at */
  henChamSocLuc?: string;
  /** Hoạt động gần nhất, để sale biết đã làm gì mà không mở chi tiết. */
  hoatDongGanNhat?: { loai: LoaiHoatDong; luc: string; ketQua?: KetQuaHoatDong };
  lichHen?: LichHen;
  luotDen?: LuotDen;
  tapThu?: BuoiTapThu;
  hopDong?: HopDongRutGon;
  wonLuc?: string;
  lyDoKhongDangKy?: string;
  dongLuc?: string;
  /** v_lead_funnel.is_member — đã đổ về MBS. */
  laHoiVien: boolean;
  maHoiVien?: string;
  taoLuc: string;
  capNhatLuc: string;
}

/** lead_activities.activity_type */
export type LoaiHoatDong = 'call' | 'message' | 'meeting' | 'note';

/** lead_activities.outcome */
export type KetQuaHoatDong =
  | 'answered'
  | 'no_answer'
  | 'busy'
  | 'wrong_number'
  | 'callback'
  | 'interested'
  | 'rejected';

export type LoaiSuKien =
  | 'stage'
  | 'hoat-dong'
  | 'phu-trach'
  | 'lich-hen'
  | 'den-clb'
  | 'tap-thu'
  | 'hop-dong'
  | 'hoi-vien'
  | 'ho-so';

/** Một dòng trên dòng thời gian — gộp lead_stage_history, lead_activities,
    lead_owner_history và các bảng bằng chứng. */
export interface SuKienLead {
  id: string;
  loai: LoaiSuKien;
  luc: string;
  nguoiThucHien?: string;
  tuStage?: LeadStage;
  denStage?: LeadStage;
  loaiHoatDong?: LoaiHoatDong;
  ketQua?: KetQuaHoatDong;
  /** Nội dung đã là chữ người dùng nhập (ghi chú, lý do) — hiện nguyên văn. */
  noiDung?: string;
  /** Khoá i18n + tham số cho câu mô tả do hệ thống sinh. */
  moTaKhoa?: string;
  moTaThamSo?: Record<string, string | number>;
}

export interface LeadChiTiet extends LeadTomTat {
  suKien: SuKienLead[];
}

/* ---------- Truy vấn ---------- */

/** Nhóm bước trên phễu. trial gộp trial_club + trial_pt; mbs = won đã là hội viên. */
export type BuocPheu =
  | 'new'
  | 'caring'
  | 'booked'
  | 'visited'
  | 'trial'
  | 'won'
  | 'lost'
  | 'mbs';

export type LocNhanh =
  | 'chua-co-so'
  | 'chua-giao-sale'
  | 'qua-han'
  | 'hen-hom-nay'
  | 'lech-du-lieu';

export interface BoLocLead {
  search: string;
  buoc?: BuocPheu;
  maNguon?: string;
  saleId?: string;
  locNhanh?: LocNhanh;
}

export type SapXepLead = '-capNhatLuc' | 'henChamSocLuc' | '-taoLuc' | 'stage';

export type CheDoXem = 'bang' | 'kanban';

export interface LeadListParams extends PageQuery {
  buoc?: BuocPheu;
  maNguon?: string;
  saleId?: string;
  locNhanh?: LocNhanh;
  locationId?: string;
}

export interface PheuLead {
  theoStage: Record<LeadStage, number>;
  daVeMbs: number;
  theoNguon: { ma: string; ten: string; soLuong: number }[];
  locNhanh: Record<LocNhanh, number>;
}

export interface DanhMucLead {
  nguon: NguonLead[];
  nguonChiTiet: NguonChiTiet[];
  sale: NhanVienRutGon[];
  hlv: NhanVienRutGon[];
  dichVu: DichVu[];
  lyDoKhongDangKy: string[];
}

/** Kết quả dò khách cũ trước khi tạo lead (ux_customers_tenant_phone /
    ux_customers_tenant_facebook_psid / ux_leads_one_open_per_customer). */
export interface KetQuaTimKhach {
  khachHang: KhachHang;
  leadDangMo?: { id: string; stage: LeadStage; locationTen?: string | null };
}

/* ---------- Lệnh ghi ---------- */

export interface TaoLeadInput {
  hoTen: string;
  soDienThoai?: string;
  facebookUrl?: string;
  facebookPsid?: string;
  nguonId: string;
  nguonChiTietId?: string;
  nhuCau?: string;
  dichVuQuanTamId?: string;
  /** Bỏ trống = kho chung. Bắt buộc khi walk-in. */
  locationId?: string;
  saleId?: string;
  /** Khách đang có mặt ở CLB: tạo thẳng ở visited (new → visited). */
  walkIn?: boolean;
  /** Dùng lại khách cũ tìm được thay vì tạo customers mới. */
  khachHangId?: string;
}

export interface HoSoInput {
  hoTen: string;
  soDienThoai?: string;
  facebookUrl?: string;
  nhuCau?: string;
  dichVuQuanTamId?: string;
  nguonId?: string;
  nguonChiTietId?: string;
  /** customers.notes. Bỏ trống/không gửi = giữ nguyên ghi chú cũ — khác
      nhuCau (ghi đè toàn phần). */
  ghiChuKhach?: string;
}

export interface GiaoSaleInput {
  leadIds: string[];
  saleId: string;
  lyDo: string;
}

export interface HoatDongInput {
  loai: LoaiHoatDong;
  ketQua?: KetQuaHoatDong;
  ghiChu: string;
  /** Hẹn chăm sóc lần tới → leads.next_follow_up_at. */
  henLaiLuc?: string;
}

export interface LichHenInput {
  batDau: string;
  thoiLuongPhut: number;
  nhanVienId: string;
  ghiChu?: string;
  /** CLB hẹn khách tới. */
  locationId?: string;
}

export type KetQuaLichHen = 'arrived' | 'no_show' | 'cancelled' | 'reschedule';

export interface CapNhatLichHenInput {
  ketQua: Exclude<KetQuaLichHen, 'arrived'>;
  /** Bắt buộc khi dời lịch. */
  batDauMoi?: string;
  ghiChu?: string;
}

export interface DenClbInput {
  denLuc: string;
  saleId?: string;
  ptId?: string;
  ghiChu?: string;
  locationId?: string;
}

export interface TapThuInput {
  loai: LoaiTapThu;
  batDau: string;
  hlvId?: string;
  locationId?: string;
}

export interface KetQuaTapThuInput {
  trangThai: Extract<TrangThaiTapThu, 'completed' | 'no_show'>;
  ketQua?: KetQuaTapThu;
}

/** Sản phẩm bán được ở bước chốt (GET /lead/san-pham-ban-duoc). Giá CHƯA VAT. */
export interface SanPhamBan {
  id: string;
  phienBanId: string;
  ma: string;
  ten: string;
  loai: 'mbs' | 'pt' | 'ban-le';
  giaNiemYet: Vnd;
  /** Bỏ trống = chưa đặt giá sàn, bán giá nào cũng được. */
  giaSan?: Vnd;
  /** 0.08 = 8%. Chỉ dùng để hiện giá gồm VAT, không đổi số tiền lưu. */
  thueSuat: number;
  thoiHanThang: number;
  thoiHanNgay: number;
}

export type PhuongThucThu = 'tien-mat' | 'chuyen-khoan' | 'the';

export interface DongHopDongInput {
  sanPhamId: string;
  soLuong: number;
  /** Giá bán một đơn vị, CHƯA VAT. Dưới giá sàn thì phải có duyetPhaSan. */
  donGia: Vnd;
}

export interface ThuTienInput {
  soTien: Vnd;
  phuongThuc: PhuongThucThu;
  ghiChu?: string;
}

/** Lập hợp đồng ngay trong màn Lead — khách chưa là hội viên nên màn Hợp đồng
    (chọn người mua từ danh sách hội viên) không lập cho họ được. */
export interface LapHopDongInput {
  /** Bỏ trống = CLB của lead, rồi tới CLB của lượt gần nhất. */
  locationId?: string;
  dong: DongHopDongInput[];
  ghiChu?: string;
  /** Chỉ Giám đốc trở lên bật được; backend kiểm lại. */
  duyetPhaSan?: boolean;
  thuTien?: ThuTienInput;
}

/** Trả về của lệnh lập hợp đồng / thu tiền: hợp đồng vừa ghi + lead đã cập nhật. */
export interface KetQuaLapHopDong {
  hopDong: HopDongRutGon;
  lead: LeadChiTiet;
}

export interface ChotDangKyInput {
  hopDongId: string;
}

export interface DongLeadInput {
  lyDo: string;
}
