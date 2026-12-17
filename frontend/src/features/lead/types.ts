import type { PageQuery, Vnd } from '@/lib/api/types';

/* Kiểu dữ liệu của màn Khách tiềm năng, khớp schema SAU migration
   V31__lead_9_giai_doan_srs (9 giai đoạn SRS v1.0).

   Giá trị stage giữ nguyên chuỗi của DB (leads.stage, ck_leads_stage) — không
   dịch sang tên tiếng Việt ở tầng dữ liệu, để .NET và frontend nói cùng một
   thứ tiếng. Nhãn hiện lên màn lấy từ i18n: t(`lead.stage.${stage}`). */

/** leads.stage — đúng 9 giá trị ck_leads_stage cho phép (SRS v1.0 mục 6.4). */
export type LeadStage =
  | 'new'
  | 'assigned'
  | 'contacted'
  | 'appointment'
  | 'visited'
  | 'trial'
  | 'consulting'
  | 'won'
  | 'lost';

/** Giá trị cũ (trước V31) chỉ còn trong lead_stage_history. */
export type LeadStageCu = 'caring' | 'booked' | 'trial_club' | 'trial_pt';

/** Giá trị có thể gặp trên dòng thời gian. */
export type LeadStageLichSu = LeadStage | LeadStageCu;

/** leads.opportunity_type */
/** leads.opportunity_type — upsell = Bán thêm (khách đang là hội viên, RV-Q26). */
export type LoaiCoHoi = 'new_sale' | 'upsell' | 'renewal';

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

/** Who can own a lead: a Sale or a PT coach. One row per employee and club. */
export interface NguoiPhuTrach extends NhanVienRutGon {
  nhom: 'sale' | 'pt';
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
  /** customers.email */
  email?: string;
  /** customers.address — in lên Bên B của hợp đồng. */
  diaChi?: string;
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

/** Loại buổi tập thử: sessions.session_kind = 'pt' → PT, còn lại → Club. */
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
  /** orders.status — 'draft' means still a quote: sell it on the Contracts screen before collecting. */
  status?: string;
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
  /** Quan tâm — chọn nhiều, mã theo danhMuc.quanTam (hoặc id dịch vụ). */
  quanTam?: string[];
  /** Mục tiêu tập luyện — chọn nhiều, mã theo danhMuc.mucTieu. */
  mucTieu?: string[];
  /** Ngân sách khách sẵn sàng đầu tư cho sức khoẻ, đồng / tháng. */
  nganSachThang?: Vnd | null;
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
  /** CRM-10: giá trị dự kiến (đồng) và ngày dự kiến chốt 'YYYY-MM-DD'. */
  giaTriDuKien?: Vnd | null;
  ngayDuKienChot?: string | null;
  /** Có vé trải nghiệm chưa hủy — bằng chứng của bước Trải nghiệm (CRM-08). */
  coVeTraiNghiem?: boolean;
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
  | 'ho-so'
  | 'viec';

/** Một dòng trên dòng thời gian — gộp lead_stage_history, lead_activities,
    lead_owner_history và các bảng bằng chứng. */
export interface SuKienLead {
  id: string;
  loai: LoaiSuKien;
  luc: string;
  nguoiThucHien?: string;
  tuStage?: LeadStageLichSu;
  denStage?: LeadStageLichSu;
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
  /** Hồ sơ mở rộng theo bước — của KHÁCH, dùng lại ở mọi cơ hội sau. */
  hoSoMoRong?: HoSoMoRong;
  /** 4 số cuối CCCD của khách; null = chưa có. Số đầy đủ chỉ in lên hợp đồng. */
  cccdCuoi4?: string | null;
  /** Ngày cấp CCCD, yyyy-MM-dd. */
  ngayCapCccd?: string | null;
  /** Latest PAR-Q form of the customer; absent / null when never signed. */
  parq?: ParqSummary | null;
}

/* ---------- PAR-Q ---------- */

export interface ParqSummary {
  valid: boolean;
  hasRisk: boolean;
  confirmedAt: string;
  expiresAt: string;
}

/** All fields null when the customer has never signed a form. */
export interface ParqForm {
  summary?: ParqSummary | null;
  /** Seven items in question order, true = "Có". */
  answers?: boolean[] | null;
  signature?: string | null;
  recordedByName?: string | null;
}

export interface ParqInput {
  answers: boolean[];
  confirmed: boolean;
  riskAcknowledged: boolean;
  signature: string;
}

/* ---------- Hồ sơ mở rộng, việc cần làm, lịch sử (theo CRM v14) ---------- */

/** Giá trị một ô hồ sơ mở rộng. Ô đồng ý (consent) lưu mốc ISO lúc khách đồng ý. */
export type GiaTriHoSo = string | number;

export interface HoSoMoRong {
  /** Khoá ô → giá trị (xem hoSoMoRong.ts). Ô trống không có trong map. */
  giaTri: Record<string, GiaTriHoSo>;
  /** Khoá ô → lý do "Không áp dụng". */
  khongApDung: Record<string, string>;
}

/** Chỉ gửi các ô đổi. giaTri[key] = null / '' là xoá; consent gửi true / false.
    khongApDung[key] = '' là gỡ đánh dấu. */
export interface HoSoMoRongInput {
  giaTri?: Record<string, GiaTriHoSo | boolean | null>;
  khongApDung?: Record<string, string>;
}

export type TrangThaiViec = 'open' | 'done' | 'cancelled';

/** lead_tasks */
export interface ViecLead {
  id: string;
  leadId: string;
  khachTen: string;
  tieuDe: string;
  ghiChu?: string;
  hanLuc?: string;
  nguoiLamId?: string;
  nguoiLamTen?: string;
  trangThai: TrangThaiViec;
  /** Đang mở và đã qua hạn, tính ở backend lúc trả về. */
  quaHan: boolean;
  xongLuc?: string;
  nguoiTaoTen?: string;
  taoLuc: string;
}

/** Việc đang mở giao cho chính người gọi. sapToi gồm cả việc chưa đặt hạn. */
export interface ViecCuaToi {
  quaHan: ViecLead[];
  homNay: ViecLead[];
  sapToi: ViecLead[];
}

export interface TaoViecInput {
  tieuDe: string;
  /** ISO. Bỏ trống = không đặt hạn. */
  hanLuc?: string;
  /** Bỏ trống = người đang thao tác. */
  nguoiLamId?: string;
  ghiChu?: string;
}

/** Chỉ ô nào gửi mới đổi. hanLuc / nguoiLamId gửi '' là bỏ trống. */
export interface CapNhatViecInput {
  trangThai?: TrangThaiViec;
  tieuDe?: string;
  hanLuc?: string;
  nguoiLamId?: string;
  ghiChu?: string;
}

/** Một ô hồ sơ đổi giá trị — cu / moi đã là chữ đọc được. */
export interface ThayDoiTruong {
  id: string;
  luc: string;
  nguoiThucHien?: string;
  /** Khoá ô: hoTen, soDienThoai, email, clb, quanTam… hoặc khoá hồ sơ mở rộng. */
  truong: string;
  cu?: string;
  moi?: string;
}

/* ---------- Truy vấn ---------- */

/** Nhóm bước trên phễu: mỗi giai đoạn một bước; mbs = won đã là hội viên. */
export type BuocPheu = LeadStage | 'mbs';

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
  /** Khoảng NGÀY TẠO lead, 'YYYY-MM-DD', hai đầu tính cả. Trống = không giới hạn. */
  tuNgay?: string;
  denNgay?: string;
}

export type SapXepLead = '-capNhatLuc' | 'henChamSocLuc' | '-taoLuc' | 'stage';

export type CheDoXem = 'bang' | 'kanban';

export interface LeadListParams extends PageQuery {
  buoc?: BuocPheu;
  maNguon?: string;
  saleId?: string;
  locNhanh?: LocNhanh;
  locationId?: string;
  tuNgay?: string;
  denNgay?: string;
}

export interface PheuLead {
  theoStage: Record<LeadStage, number>;
  daVeMbs: number;
  theoNguon: { ma: string; ten: string; soLuong: number }[];
  locNhanh: Record<LocNhanh, number>;
}

/* ---------- Hiệu suất bán hàng (Quản lý trở lên) ---------- */

/** Sale và PT dùng chung một bộ chỉ số — cả hai đều bán sản phẩm. */
export type VaiTroBan = 'SALE' | 'PT';

/** Số đếm thô của một người hoặc cả đội trong kỳ. Backend chỉ trả số đếm,
    frontend tự chia ra tỉ lệ (xem tiLe() ở hieuSuat.ts). */
export interface ChiSoHieuSuat {
  /** Lead được giao trong kỳ, theo ngày giao. */
  leadNhan: number;
  /** Trong số lead nhận: đã có ít nhất một lần liên hệ. */
  daLienHe: number;
  daBookHen: number;
  daLenClb: number;
  tapThu: number;
  /** Lead chốt (won) — có hợp đồng đã thu tiền. */
  chot: number;
  /** TB phút từ lúc giao tới lần liên hệ đầu. null = chưa có dữ liệu. */
  phanHoiTbPhut: number | null;
  /** Tổng tiền đã thu của hợp đồng gắn lead, theo ngày thu. */
  doanhSoDaThu: Vnd;
  soHopDong: number;
  /** Chỉ tiêu tháng. null = chưa đặt. */
  chiTieu: Vnd | null;
  /** Lead đang mở quá hạn chăm sóc, tại thời điểm gọi. */
  quaHanChamSoc: number;
}

export interface HieuSuatNguoiBan extends ChiSoHieuSuat {
  nguoiBanId: string;
  hoTen: string;
  vaiTro: VaiTroBan;
  locationId: string;
}

/** GET /lead/hieu-suat */
export interface HieuSuatLead {
  /** 'YYYY-MM' */
  ky: string;
  kyTruoc: string;
  soNgayConLai: number;
  tongDoi: ChiSoHieuSuat;
  tongDoiKyTruoc: ChiSoHieuSuat;
  nguoiBan: HieuSuatNguoiBan[];
  /** true khi số liệu do bộ giả lập trong trình duyệt sinh ra. */
  duLieuMau?: boolean;
}

/** Doanh số một tuần trong kỳ (tuần 1 = ngày 1–7, tuần cuối gồm phần còn lại). */
export interface DoanhSoTuan {
  tuan: number;
  tuNgay: string;
  denNgay: string;
  doanhSo: Vnd;
  /** Tuần đang diễn ra — vẽ nhạt hơn. */
  dangDienRa: boolean;
}

/** GET /lead/hieu-suat/cua-toi — số của chính người gọi (Sale/PT). Không có
    số từng người khác, chỉ trung bình đội và thứ hạng. */
export interface HieuSuatCuaToi {
  ky: string;
  kyTruoc: string;
  soNgayConLai: number;
  cuaToi: HieuSuatNguoiBan;
  cuaToiKyTruoc: ChiSoHieuSuat;
  /** Trung bình một người trong đội cùng CLB, cùng kỳ. */
  trungBinhDoi: ChiSoHieuSuat;
  theoTuan: DoanhSoTuan[];
  /** Hạng theo % chỉ tiêu trong CLB. */
  /** Hạng theo % chỉ tiêu trong CLB; người chưa có chỉ tiêu xếp theo doanh số. */
  hang: { viTri: number; tongSo: number } | null;
  duLieuMau?: boolean;
}

/* ---------- Báo cáo theo nguồn (Quản lý trở lên) ---------- */

/** Đường đi của các lead TẠO trong kỳ, tính tới hôm nay. doanhSoDaThu = tiền
    đã thu (tới hôm nay) của hợp đồng gắn các lead đó. */
export interface ChiSoNguon {
  leadMoi: number;
  daLienHe: number;
  daBookHen: number;
  daLenClb: number;
  tapThu: number;
  chot: number;
  doanhSoDaThu: Vnd;
}

/** Mã của dòng "không ghi nguồn / không ghi nguồn chi tiết". */
export const MA_KHONG_GHI = '__none';

export interface DongNguonChiTiet extends ChiSoNguon {
  /** Thiếu = lead không ghi nguồn chi tiết. */
  id?: string;
  ma: string;
  ten?: string;
}

export interface DongNguon extends ChiSoNguon {
  /** Thiếu = lead không ghi nguồn. */
  id?: string;
  ma: string;
  ten?: string;
  chiTiet: DongNguonChiTiet[];
}

/** GET /lead/hieu-suat/theo-nguon */
export interface HieuSuatTheoNguon {
  ky: string;
  tong: ChiSoNguon;
  nguon: DongNguon[];
}

/** PUT /lead/hieu-suat/chi-tieu — chiTieu null hoặc 0 = xoá chỉ tiêu tháng. */
export interface DatChiTieuInput {
  nguoiBanId: string;
  ky: string;
  chiTieu: Vnd | null;
}

/* ---------- Danh mục nguồn (Quản lý trở lên) ---------- */

export interface ChiTietQuanLy {
  id: string;
  /** Thiếu = chưa gắn nguồn cha. */
  nguonId?: string;
  ma: string;
  ten: string;
  dangDung: boolean;
  /** Số lead (mọi thời điểm) đang ghi nguồn chi tiết này. */
  soLead: number;
}

export interface NguonQuanLy {
  id: string;
  ma: string;
  ten: string;
  dangDung: boolean;
  /** PAGE, DATA_REPORT — nguồn của Lead Flow, không ẩn được. */
  coDinh: boolean;
  soLead: number;
  chiTiet: ChiTietQuanLy[];
}

/** GET /lead/nguon */
export interface DanhMucNguon {
  nguon: NguonQuanLy[];
  /** Nguồn chi tiết chưa gắn nguồn cha — không hiện ở form thêm lead. */
  chiTietMoCoi: ChiTietQuanLy[];
}

/** Bỏ trống mã thì backend sinh từ tên. Mã không đổi được sau khi tạo. */
export interface TaoNguonInput {
  ma?: string;
  ten: string;
}

export interface SuaNguonInput {
  ten?: string;
  dangDung?: boolean;
}

export interface SuaChiTietInput {
  ten?: string;
  /** Chuyển sang nguồn cha khác. */
  nguonId?: string;
  dangDung?: boolean;
}

export interface HieuSuatParams {
  /** 'YYYY-MM' */
  ky: string;
  locationId?: string;
  vaiTro?: VaiTroBan;
}

export interface DanhMucLead {
  nguon: NguonLead[];
  nguonChiTiet: NguonChiTiet[];
  sale: NhanVienRutGon[];
  hlv: NhanVienRutGon[];
  /** Sale + PT coaches in one list for the owner picker. Older servers and mock data omit it. */
  phuTrach?: NguoiPhuTrach[];
  dichVu: DichVu[];
  lyDoKhongDangKy: string[];
  /** Danh mục Quan tâm / Mục tiêu của hồ sơ (tenant ghi đè được qua
      settings.lead). Chưa tải xong thì màn dùng danh sách dựng sẵn ở hoSoLead.ts. */
  quanTam?: { ma: string; ten: string }[];
  mucTieu?: { ma: string; ten: string }[];
}

/** Kết quả dò khách cũ trước khi tạo lead (ux_customers_tenant_phone /
    ux_customers_tenant_facebook_psid / ux_leads_one_open_per_customer). */
export interface KetQuaTimKhach {
  khachHang: KhachHang;
  /** SYS-10: khách ngoài CLB của người tra — chỉ họ tên và SĐT che. */
  daChe?: boolean;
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
  /** SYS-01: SĐT trùng hồ sơ khác, người tạo xác nhận là NGƯỜI KHÁC (kèm lý do). */
  nguoiKhac?: boolean;
  lyDoNguoiKhac?: string;
  /** F13 — nhập hồ sơ ngay khi tiếp nhận (đều tuỳ chọn, cùng kiểm tra với Sửa hồ sơ). */
  email?: string;
  quanTam?: string[];
  mucTieu?: string[];
  nganSachThang?: Vnd | null;
  hoSoMoRong?: HoSoMoRongInput;
}

export interface HoSoInput {
  hoTen: string;
  soDienThoai?: string;
  email?: string;
  /** CLB khách muốn tập. Chỉ đổi được khi lead chưa chốt. */
  locationId?: string;
  quanTam?: string[];
  mucTieu?: string[];
  /** null = xoá ngân sách đã ghi. */
  nganSachThang?: Vnd | null;
  facebookUrl?: string;
  nhuCau?: string;
  dichVuQuanTamId?: string;
  nguonId?: string;
  nguonChiTietId?: string;
  /** customers.notes. Bỏ trống/không gửi = giữ nguyên ghi chú cũ — khác
      nhuCau (ghi đè toàn phần). */
  ghiChuKhach?: string;
  /** Hồ sơ mở rộng — chỉ các ô đổi, lưu cùng lệnh. Không gửi = không đụng tới. */
  hoSoMoRong?: HoSoMoRongInput;
  /** SYS-06: lý do khi đổi SĐT / email / địa chỉ đang có, hoặc đổi họ tên đã khoá. */
  lyDoSua?: string;
  /** customers.address. Không gửi = giữ nguyên; chuỗi rỗng = xoá. */
  diaChi?: string;
  /** Số CCCD hoặc hộ chiếu; bỏ trống = giữ nguyên. Lưu mã hoá. */
  cccd?: string;
  /** Ngày cấp CCCD, yyyy-MM-dd. Chuỗi rỗng = xoá; không gửi = giữ nguyên. */
  ngayCapCccd?: string;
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
  /** Vé trải nghiệm PT / lớp dùng cho buổi này (CRM-08) — hoàn thành buổi thì trừ buổi. */
  veTraiNghiemId?: string;
  /** SRS v2.2: f0 = buổi thử thứ nhất, fa = buổi thử thứ hai của lead. Bỏ trống = tự xếp. */
  lanThu?: 'f0' | 'fa';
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
  /** Giá bán duy nhất của sản phẩm — hợp đồng luôn lấy đúng số này. */
  giaNiemYet: Vnd;
  /** 0.08 = 8%. Chỉ dùng để hiện giá gồm VAT, không đổi số tiền lưu. */
  thueSuat: number;
  thoiHanThang: number;
  thoiHanNgay: number;
}

export type PhuongThucThu = 'tien-mat' | 'chuyen-khoan' | 'the';

export interface DongHopDongInput {
  sanPhamId: string;
  soLuong: number;
  /** Giá niêm yết một đơn vị, CHƯA VAT. Chỉ gửi cho tương thích ngược —
      backend bỏ qua và tự lấy giá niêm yết. */
  donGia: Vnd;
}

export interface ThuTienInput {
  soTien: Vnd;
  phuongThuc: PhuongThucThu;
  ghiChu?: string;
  /** Khoá chống lặp do client sinh, giữ nguyên khi bấm lại — backend bắt buộc. */
  idempotencyKey: string;
}

/** Lập hợp đồng ngay trong màn Lead — khách chưa là hội viên nên màn Hợp đồng
    (chọn người mua từ danh sách hội viên) không lập cho họ được. */
export interface LapHopDongInput {
  /** Bỏ trống = CLB của lead, rồi tới CLB của lượt gần nhất. */
  locationId?: string;
  dong: DongHopDongInput[];
  ghiChu?: string;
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

/** S-30B: quay lại bước trước; lý do bắt buộc. Lỗi 409 ROLLBACK_BLOCKED_BY_PAYMENT khi đã có phiếu thu / hợp đồng phát hành. */
export interface QuayLaiInput {
  lyDo: string;
}

/** S-30B: số lần quay lại bước trước, theo người thực hiện (Quản lý trở lên). */
export interface BaoCaoQuayLai {
  ky: string;
  tong: number;
  nguoi: { nguoiId: string; hoTen: string; soLan: number; lanCuoi: string }[];
}

/** CRM-10: sale chuyển giai đoạn (chỉ tiến, không gồm Thành công / Không thành công). */
export interface ChuyenGiaiDoanInput {
  giaiDoan: LeadStage;
  lyDo?: string;
  /** 0 = xoá ước tính. */
  giaTriDuKien?: Vnd;
  ngayDuKienChot?: string;
}
