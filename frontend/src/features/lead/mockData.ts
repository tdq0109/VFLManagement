import { chuanHoaStage } from './flow';
import type {
  DanhMucLead,
  HopDongRutGon,
  KhachHang,
  LeadChiTiet,
  LeadStageLichSu,
  NguonChiTiet,
  NguonLead,
  SuKienLead,
} from './types';

/* Dữ liệu mẫu cho bộ giả lập (mockApi.ts). Đây là DỮ LIỆU, không phải giao
   diện, nên tên người / lý do viết thẳng tiếng Việt.

   Mốc thời gian tính tương đối theo lúc nạp trang để các bộ lọc "Hẹn hôm nay",
   "Quá hạn chăm sóc" lúc nào mở ra cũng có dữ liệu. Ba lead đầu khớp ba lead
   thật trên DB Dev (#1 An, #2 Bình, #3 Cường) như tài liệu Lead Flow mô tả. */

export const LOCATION_TEN: Record<string, string> = {
  q1: 'VFL Quận 1',
  q7: 'VFL Quận 7',
};

const NGUON: NguonLead[] = [
  { id: 's-page', ma: 'PAGE', ten: 'Facebook Page' },
  { id: 's-data', ma: 'DATA_REPORT', ten: 'Báo cáo Data' },
  { id: 's-walk', ma: 'WALK_IN', ten: 'Khách vãng lai' },
  { id: 's-ref', ma: 'REFERRAL', ten: 'Hội viên giới thiệu' },
];

const NGUON_CT: NguonChiTiet[] = [
  { id: 'sd-1', nguonId: 's-page', ma: 'ADS-GIAMCAN-T9', ten: 'Ads Giảm cân T9' },
  { id: 'sd-2', nguonId: 's-page', ma: 'INBOX', ten: 'Inbox tự nhiên' },
  { id: 'sd-3', nguonId: 's-data', ma: 'EVT-CRESCENT', ten: 'Data sự kiện Crescent Mall' },
  { id: 'sd-4', nguonId: 's-data', ma: 'LP-PT', ten: 'Data landing page PT' },
];

export const DANH_MUC: DanhMucLead = {
  nguon: NGUON,
  nguonChiTiet: NGUON_CT,
  sale: [
    { id: 'u-sale', hoTen: 'Trần Sales', vaiTro: 'staff', locationId: 'q1' },
    { id: 'nv8', hoTen: 'Phan Minh Thư', vaiTro: 'staff', locationId: 'q1' },
    { id: 'nv5', hoTen: 'Đỗ Trưởng Nhóm', vaiTro: 'leader', locationId: 'q7' },
    { id: 'nv7', hoTen: 'Ngô Tư Vấn', vaiTro: 'staff', locationId: 'q7' },
  ],
  hlv: [
    { id: 'nv4', hoTen: 'Võ Huấn Luyện', vaiTro: 'coach', locationId: 'q1' },
    { id: 'nv9', hoTen: 'Lý PT Hào', vaiTro: 'coach', locationId: 'q7' },
  ],
  dichVu: [
    { id: 'dv-gym', ten: 'Gym / Club' },
    { id: 'dv-pt', ten: 'PT 1-1' },
    { id: 'dv-yoga', ten: 'Yoga' },
    { id: 'dv-group', ten: 'Lớp nhóm' },
  ],
  lyDoKhongDangKy: [
    'Giá cao so với ngân sách',
    'Nhà / nơi làm xa CLB',
    'Đã chọn phòng tập khác',
    'Chưa sắp xếp được thời gian',
    'Không liên lạc được',
    'Chỉ hỏi tham khảo',
  ],
};

export interface HopDongMau extends HopDongRutGon {
  khachHangId: string;
  leadId?: string;
}

/** Bỏ hai cột nội bộ của kho mẫu, còn đúng hình HopDongRutGon trả ra API. */
export function rutGonHopDong(h: HopDongMau): HopDongRutGon {
  return {
    id: h.id,
    maHopDong: h.maHopDong,
    tenGoi: h.tenGoi,
    tongTien: h.tongTien,
    daThu: h.daThu,
    locationId: h.locationId,
    phieuThuId: h.phieuThuId,
    maPhieuThu: h.maPhieuThu,
  };
}

export interface KhoMau {
  khach: KhachHang[];
  leads: LeadChiTiet[];
  hopDong: HopDongMau[];
  /** khachHangId → mã hội viên (members.member_code). */
  hoiVien: Record<string, string>;
  seq: number;
}

/* ------------------------------------------------------------------------- */

export function taoKhoMau(now: Date): KhoMau {
  /** Mốc = hôm nay + `ngay` ngày, lúc `gio`:`phut`. */
  const luc = (ngay: number, gio: number, phut = 0): string => {
    const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + ngay, gio, phut);
    return d.toISOString();
  };
  /** Mốc = bây giờ + `phut` phút. */
  const sau = (phut: number): string => new Date(now.getTime() + phut * 60_000).toISOString();

  const nguon = (ma: string) => NGUON.find((n) => n.ma === ma);
  const ct = (id: string) => NGUON_CT.find((n) => n.id === id);
  const sale = (id: string) => DANH_MUC.sale.find((s) => s.id === id);
  const dv = (id: string) => DANH_MUC.dichVu.find((d) => d.id === id);

  let evSeq = 0;
  const ev = (e: Omit<SuKienLead, 'id'>): SuKienLead => {
    evSeq += 1;
    return { id: `ev-${evSeq}`, ...e };
  };
  const stageEv = (tu: LeadStageLichSu | undefined, den: LeadStageLichSu, at: string, ai: string, noiDung?: string) =>
    ev({ loai: 'stage', luc: at, tuStage: tu, denStage: den, nguoiThucHien: ai, noiDung });

  const kh = (
    id: string,
    ma: string,
    hoTen: string,
    lh: { sdt?: string; fb?: string; psid?: string },
  ): KhachHang => ({
    id,
    maKhach: ma,
    hoTen,
    soDienThoai: lh.sdt,
    facebookUrl: lh.fb,
    facebookPsid: lh.psid,
    coSo: Boolean(lh.sdt),
  });

  const khach: KhachHang[] = [
    kh('c1', 'HV0001', 'Nguyễn Văn An', { sdt: '0901234567' }),
    kh('c2', 'HV0002', 'Trần Thị Bình', { sdt: '0912345678', fb: 'facebook.com/binh.tran' }),
    kh('c3', 'HV0003', 'Lê Minh Cường', { sdt: '0987654321' }),
    kh('c4', 'HV0004', 'Phạm Thu Hà', { psid: '7765123400981', fb: 'facebook.com/thuha.pham' }),
    kh('c5', 'HV0005', 'Hoàng Gia Bảo', { sdt: '0938112233', fb: 'facebook.com/giabao.hg', psid: '7765123400982' }),
    kh('c6', 'HV0006', 'Đặng Mỹ Linh', { sdt: '0976554433' }),
    kh('c7', 'HV0007', 'Vũ Quốc Khánh', { sdt: '0908776655', psid: '7765123400983' }),
    kh('c8', 'HV0008', 'Bùi Thanh Tâm', { sdt: '0919001122' }),
    kh('c9', 'HV0009', 'Mai Anh Tuấn', { sdt: '0945667788', psid: '7765123400984' }),
    kh('c10', 'HV0010', 'Trịnh Ngọc Ánh', { sdt: '0961223344' }),
    kh('c11', 'HV0011', 'Lý Hải Đăng', { sdt: '0932445566', psid: '7765123400985' }),
    kh('c12', 'HV0012', 'Ngô Phương Thảo', { sdt: '0983667788' }),
    kh('c13', 'HV0013', 'Đỗ Minh Nhật', { sdt: '0907889900', psid: '7765123400986' }),
    kh('c14', 'HV0014', 'Chu Văn Long', { sdt: '0918990011' }),
    kh('c15', 'HV0015', 'Kiều Thị Nga', { fb: 'facebook.com/nga.kieu.96', psid: '7765123400987' }),
    kh('c16', 'HV0016', 'Tạ Quang Huy', { sdt: '0935001199' }),
    kh('c17', 'HV0017', 'Hồ Bảo Ngọc', { sdt: '0977113355', psid: '7765123400988' }),
    kh('c18', 'HV0018', 'Lâm Tuấn Kiệt', { sdt: '0922668844' }),
  ];
  const khOf = (id: string): KhachHang => {
    const k = khach.find((x) => x.id === id);
    if (!k) throw new Error(`Thiếu khách mẫu ${id}`);
    return k;
  };

  const hopDong: HopDongMau[] = [
    /* HD0003 thuộc Q1 trong khi lead #3 ở Q7 — đúng mâu thuẫn tài liệu ghi lại. */
    { id: 'o3', maHopDong: 'HD0003', tenGoi: 'PT 10 buổi', tongTien: 5_000_000, daThu: 5_000_000, locationId: 'q1', khachHangId: 'c3', phieuThuId: 'p2', maPhieuThu: 'PT0002' },
    { id: 'o10', maHopDong: 'HD0010', tenGoi: 'PT 10 buổi', tongTien: 5_000_000, daThu: 2_500_000, locationId: 'q1', khachHangId: 'c9', phieuThuId: 'p10', maPhieuThu: 'PT0010' },
    { id: 'o11', maHopDong: 'HD0011', tenGoi: 'Gói tập 12 tháng', tongTien: 12_000_000, daThu: 12_000_000, locationId: 'q1', khachHangId: 'c10', phieuThuId: 'p11', maPhieuThu: 'PT0011' },
    { id: 'o12', maHopDong: 'HD0012', tenGoi: 'Gói tập 12 tháng', tongTien: 11_400_000, daThu: 11_400_000, locationId: 'q7', khachHangId: 'c11', phieuThuId: 'p12', maPhieuThu: 'PT0012', leadId: 'l11' },
    { id: 'o2', maHopDong: 'HD0002', tenGoi: '3 × Gói tập 1 tháng', tongTien: 3_600_000, daThu: 3_600_000, locationId: 'q1', khachHangId: 'c12', phieuThuId: 'p1', maPhieuThu: 'PT0001', leadId: 'l12' },
  ];
  const hd = (id: string): HopDongRutGon => {
    const h = hopDong.find((x) => x.id === id);
    if (!h) throw new Error(`Thiếu hợp đồng mẫu ${id}`);
    return rutGonHopDong(h);
  };

  const base = (
    id: string,
    khId: string,
    loc: 'q1' | 'q7',
    /* Dữ liệu mẫu viết theo bộ cũ; quy về 9 giai đoạn SRS như migration V31. */
    stage: LeadStageLichSu,
    o: {
      nguon: string;
      ct?: string;
      nhuCau?: string;
      dv?: string;
      sale?: string;
      tao: string;
      capNhat?: string;
      hen?: string;
    },
  ): LeadChiTiet => {
    const s = o.sale ? sale(o.sale) : undefined;
    const d = o.dv ? dv(o.dv) : undefined;
    return {
      id,
      khachHang: khOf(khId),
      locationId: loc,
      locationTen: LOCATION_TEN[loc] ?? loc,
      stage: chuanHoaStage(stage),
      loaiCoHoi: 'new_sale',
      nguon: nguon(o.nguon),
      nguonChiTiet: o.ct ? ct(o.ct) : undefined,
      nhuCau: o.nhuCau,
      dichVuQuanTamId: d?.id,
      dichVuQuanTamTen: d?.ten,
      saleId: s?.id,
      saleTen: s?.hoTen,
      henChamSocLuc: o.hen,
      laHoiVien: false,
      taoLuc: o.tao,
      capNhatLuc: o.capNhat ?? o.tao,
      suKien: [],
    };
  };

  const HT = 'Hệ thống';
  const leads: LeadChiTiet[] = [];

  /* 1 · Lead mới — Báo cáo Data, chưa giao sale */
  {
    const l = base('l1', 'c1', 'q1', 'new', {
      nguon: 'DATA_REPORT', ct: 'sd-3', nhuCau: 'Muốn giảm 5kg trước Tết, tập buổi tối', dv: 'dv-gym', tao: sau(-120),
    });
    l.suKien = [stageEv(undefined, 'new', l.taoLuc, HT, 'Nhập từ Báo cáo Data')];
    leads.push(l);
  }

  /* 2 · Sale take care — quá hạn gọi lại */
  {
    const l = base('l2', 'c2', 'q1', 'caring', {
      nguon: 'PAGE', ct: 'sd-1', nhuCau: 'Hỏi lớp Yoga buổi sáng', dv: 'dv-yoga', sale: 'u-sale', tao: luc(-3, 9, 15), capNhat: luc(-1, 17, 40), hen: sau(-60),
    });
    l.hoatDongGanNhat = { loai: 'call', luc: luc(-1, 17, 40), ketQua: 'no_answer' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-3, 9, 15), HT, 'Khách nhắn Page'),
      ev({ loai: 'phu-trach', luc: luc(-3, 9, 30), nguoiThucHien: 'Đỗ Trưởng Nhóm', moTaKhoa: 'lead.sk.giaoSale', moTaThamSo: { ten: 'Trần Sales' } }),
      stageEv('new', 'caring', luc(-3, 9, 30), 'Trần Sales'),
      ev({ loai: 'hoat-dong', luc: luc(-2, 10, 5), nguoiThucHien: 'Trần Sales', loaiHoatDong: 'message', ketQua: 'interested', noiDung: 'Gửi lịch Yoga 6h sáng, khách hỏi thêm giá gói 3 tháng.' }),
      ev({ loai: 'hoat-dong', luc: luc(-1, 17, 40), nguoiThucHien: 'Trần Sales', loaiHoatDong: 'call', ketQua: 'no_answer', noiDung: 'Gọi 2 lần không nghe máy.' }),
    ];
    leads.push(l);
  }

  /* 3 · Trial Club — lead #3 thật, cần xác nhận có phải trial_pt */
  {
    const l = base('l3', 'c3', 'q7', 'trial_club', {
      nguon: 'DATA_REPORT', ct: 'sd-4', nhuCau: 'Muốn tập PT giảm mỡ bụng', dv: 'dv-pt', sale: 'nv5', tao: luc(-6, 14, 0), capNhat: luc(-1, 19, 30), hen: luc(1, 10, 0),
    });
    l.lichHen = { id: 'ap3', batDau: luc(-4, 18, 0), ketThuc: luc(-4, 18, 45), nhanVienId: 'nv5', nhanVienTen: 'Đỗ Trưởng Nhóm', trangThai: 'arrived' };
    l.luotDen = { id: 'cv3', denLuc: luc(-4, 18, 5), roiLuc: luc(-4, 19, 0), leTanTen: 'Lễ tân Q7', saleTen: 'Đỗ Trưởng Nhóm', ketQua: 'Đo InBody, tư vấn gói PT' };
    l.tapThu = { id: 'tr3', maTapThu: 'TRY-0003', loai: 'club', batDau: luc(-1, 18, 0), hlvId: 'nv9', hlvTen: 'Lý PT Hào', trangThai: 'completed', ketQua: 'can-nhac' };
    l.hoatDongGanNhat = { loai: 'call', luc: luc(-1, 19, 30), ketQua: 'callback' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-6, 14, 0), HT),
      stageEv('new', 'caring', luc(-6, 15, 0), 'Đỗ Trưởng Nhóm', 'Đổi từ stage cũ "contacted"'),
      ev({ loai: 'lich-hen', luc: luc(-5, 11, 0), nguoiThucHien: 'Đỗ Trưởng Nhóm', moTaKhoa: 'lead.sk.datHen', moTaThamSo: { luc: luc(-4, 18, 0) } }),
      stageEv('caring', 'booked', luc(-5, 11, 0), 'Đỗ Trưởng Nhóm'),
      ev({ loai: 'den-clb', luc: luc(-4, 18, 5), nguoiThucHien: 'Lễ tân Q7', noiDung: 'Đo InBody, tư vấn gói PT' }),
      stageEv('booked', 'visited', luc(-4, 18, 5), 'Lễ tân Q7'),
      ev({ loai: 'tap-thu', luc: luc(-2, 9, 0), nguoiThucHien: 'Đỗ Trưởng Nhóm', moTaKhoa: 'lead.sk.datTapThu', moTaThamSo: { ma: 'TRY-0003' } }),
      stageEv('visited', 'trial_club', luc(-2, 9, 0), 'Đỗ Trưởng Nhóm', 'Đổi từ stage cũ "trial" — cần xác nhận có phải trial_pt'),
      ev({ loai: 'tap-thu', luc: luc(-1, 19, 0), nguoiThucHien: 'Lý PT Hào', moTaKhoa: 'lead.sk.ketQuaTapThu', noiDung: 'Khách còn cân nhắc giá gói PT.' }),
      ev({ loai: 'hoat-dong', luc: luc(-1, 19, 30), nguoiThucHien: 'Đỗ Trưởng Nhóm', loaiHoatDong: 'call', ketQua: 'callback', noiDung: 'Khách hẹn mai trả lời.' }),
    ];
    leads.push(l);
  }

  /* 4 · Lead mới từ Page, chưa có số */
  {
    const l = base('l4', 'c4', 'q1', 'new', {
      nguon: 'PAGE', ct: 'sd-1', nhuCau: 'Hỏi giá gói 3 tháng, chưa để lại số', dv: 'dv-gym', tao: sau(-35),
    });
    l.suKien = [stageEv(undefined, 'new', l.taoLuc, HT, 'Khách nhắn Page, chưa để lại số')];
    leads.push(l);
  }

  /* 5 · Sale take care — hẹn gọi lại ngày mai */
  {
    const l = base('l5', 'c5', 'q7', 'caring', {
      nguon: 'PAGE', ct: 'sd-2', nhuCau: 'Tập tăng cơ, muốn có PT kèm 2 tuần đầu', dv: 'dv-pt', sale: 'nv7', tao: luc(-1, 20, 10), capNhat: luc(0, 9, 0), hen: luc(1, 9, 30),
    });
    l.hoatDongGanNhat = { loai: 'call', luc: luc(0, 9, 0), ketQua: 'answered' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-1, 20, 10), HT),
      stageEv('new', 'caring', luc(-1, 20, 30), 'Ngô Tư Vấn'),
      ev({ loai: 'hoat-dong', luc: luc(0, 9, 0), nguoiThucHien: 'Ngô Tư Vấn', loaiHoatDong: 'call', ketQua: 'answered', noiDung: 'Khách bận, hẹn sáng mai gọi lại để chốt lịch qua CLB.' }),
    ];
    leads.push(l);
  }

  /* 6 · Đã book hẹn — hẹn hôm nay */
  {
    const batDau = sau(180);
    const l = base('l6', 'c6', 'q1', 'booked', {
      nguon: 'DATA_REPORT', ct: 'sd-4', nhuCau: 'Đau lưng, cần PT nữ', dv: 'dv-pt', sale: 'nv8', tao: luc(-2, 10, 0), capNhat: luc(-1, 15, 0), hen: batDau,
    });
    l.lichHen = { id: 'ap6', batDau, ketThuc: new Date(new Date(batDau).getTime() + 45 * 60_000).toISOString(), nhanVienId: 'nv8', nhanVienTen: 'Phan Minh Thư', trangThai: 'scheduled', ghiChu: 'Chuẩn bị HLV nữ' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-2, 10, 0), HT),
      stageEv('new', 'caring', luc(-2, 10, 20), 'Phan Minh Thư'),
      ev({ loai: 'lich-hen', luc: luc(-1, 15, 0), nguoiThucHien: 'Phan Minh Thư', moTaKhoa: 'lead.sk.datHen', moTaThamSo: { luc: batDau } }),
      stageEv('caring', 'booked', luc(-1, 15, 0), 'Phan Minh Thư'),
    ];
    leads.push(l);
  }

  /* 7 · Đã book hẹn — ngày mai */
  {
    const batDau = luc(1, 18, 0);
    const l = base('l7', 'c7', 'q7', 'booked', {
      nguon: 'PAGE', ct: 'sd-1', nhuCau: 'Giảm cân sau sinh cho vợ, đi cùng', dv: 'dv-group', sale: 'nv7', tao: luc(-2, 21, 0), capNhat: luc(0, 8, 30), hen: batDau,
    });
    l.lichHen = { id: 'ap7', batDau, ketThuc: luc(1, 18, 45), nhanVienId: 'nv7', nhanVienTen: 'Ngô Tư Vấn', trangThai: 'scheduled' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-2, 21, 0), HT),
      stageEv('new', 'caring', luc(-1, 8, 0), 'Ngô Tư Vấn'),
      ev({ loai: 'lich-hen', luc: luc(0, 8, 30), nguoiThucHien: 'Ngô Tư Vấn', moTaKhoa: 'lead.sk.datHen', moTaThamSo: { luc: batDau } }),
      stageEv('caring', 'booked', luc(0, 8, 30), 'Ngô Tư Vấn'),
    ];
    leads.push(l);
  }

  /* 8 · Đã lên CLB — walk-in đi thẳng new → visited */
  {
    const l = base('l8', 'c8', 'q1', 'visited', {
      nguon: 'WALK_IN', nhuCau: 'Ghé quầy hỏi gói gym + bơi', dv: 'dv-gym', sale: 'u-sale', tao: luc(0, 8, 10), capNhat: luc(0, 8, 40), hen: sau(120),
    });
    l.luotDen = { id: 'cv8', denLuc: luc(0, 8, 10), roiLuc: luc(0, 8, 40), leTanTen: 'Lễ tân Q1', saleTen: 'Trần Sales', ketQua: 'Tham quan CLB, nhận bảng giá' };
    l.suKien = [
      stageEv(undefined, 'new', luc(0, 8, 10), 'Lễ tân Q1', 'Khách walk-in'),
      ev({ loai: 'den-clb', luc: luc(0, 8, 10), nguoiThucHien: 'Lễ tân Q1', noiDung: 'Tham quan CLB, nhận bảng giá' }),
      stageEv('new', 'visited', luc(0, 8, 10), 'Lễ tân Q1'),
    ];
    leads.push(l);
  }

  /* 9 · Trial PT — buổi tập thử hôm nay, đã có HD0010 chờ chốt */
  {
    const batDau = sau(300);
    const l = base('l9', 'c9', 'q1', 'trial_pt', {
      nguon: 'PAGE', ct: 'sd-1', nhuCau: 'PT giảm mỡ, 3 buổi/tuần', dv: 'dv-pt', sale: 'u-sale', tao: luc(-5, 11, 0), capNhat: luc(-1, 16, 0), hen: batDau,
    });
    l.lichHen = { id: 'ap9', batDau: luc(-3, 17, 0), ketThuc: luc(-3, 17, 45), nhanVienId: 'u-sale', nhanVienTen: 'Trần Sales', trangThai: 'arrived' };
    l.luotDen = { id: 'cv9', denLuc: luc(-3, 17, 5), leTanTen: 'Lễ tân Q1', saleTen: 'Trần Sales', ptTen: 'Võ Huấn Luyện' };
    l.tapThu = { id: 'tr9', maTapThu: 'TRY-0009', loai: 'pt', batDau, hlvId: 'nv4', hlvTen: 'Võ Huấn Luyện', trangThai: 'booked' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-5, 11, 0), HT),
      stageEv('new', 'caring', luc(-5, 11, 30), 'Trần Sales'),
      stageEv('caring', 'booked', luc(-4, 9, 0), 'Trần Sales'),
      stageEv('booked', 'visited', luc(-3, 17, 5), 'Lễ tân Q1'),
      ev({ loai: 'tap-thu', luc: luc(-1, 16, 0), nguoiThucHien: 'Trần Sales', moTaKhoa: 'lead.sk.datTapThu', moTaThamSo: { ma: 'TRY-0009' } }),
      stageEv('visited', 'trial_pt', luc(-1, 16, 0), 'Trần Sales'),
      ev({ loai: 'hop-dong', luc: luc(-1, 16, 30), nguoiThucHien: 'Trần Sales', noiDung: 'Khách đặt cọc 50% gói PT 10 buổi (HD0010).' }),
    ];
    leads.push(l);
  }

  /* 10 · Trial Club xong, hài lòng — HD0011 đã thu đủ, chờ chốt */
  {
    const l = base('l10', 'c10', 'q1', 'trial_club', {
      nguon: 'DATA_REPORT', ct: 'sd-3', nhuCau: 'Gói năm, tập giờ trưa', dv: 'dv-gym', sale: 'nv8', tao: luc(-7, 10, 0), capNhat: luc(0, 7, 30), hen: sau(30),
    });
    l.lichHen = { id: 'ap10', batDau: luc(-5, 12, 0), ketThuc: luc(-5, 12, 45), nhanVienId: 'nv8', nhanVienTen: 'Phan Minh Thư', trangThai: 'arrived' };
    l.luotDen = { id: 'cv10', denLuc: luc(-5, 12, 0), leTanTen: 'Lễ tân Q1', saleTen: 'Phan Minh Thư' };
    l.tapThu = { id: 'tr10', maTapThu: 'TRY-0010', loai: 'club', batDau: luc(-1, 12, 0), trangThai: 'completed', ketQua: 'hai-long' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-7, 10, 0), HT),
      stageEv('new', 'caring', luc(-7, 10, 30), 'Phan Minh Thư'),
      stageEv('caring', 'booked', luc(-6, 9, 0), 'Phan Minh Thư'),
      stageEv('booked', 'visited', luc(-5, 12, 0), 'Lễ tân Q1'),
      stageEv('visited', 'trial_club', luc(-2, 15, 0), 'Phan Minh Thư'),
      ev({ loai: 'tap-thu', luc: luc(-1, 13, 0), nguoiThucHien: 'Phan Minh Thư', moTaKhoa: 'lead.sk.ketQuaTapThu', noiDung: 'Khách hài lòng, đồng ý gói 12 tháng.' }),
      ev({ loai: 'hop-dong', luc: luc(0, 7, 30), nguoiThucHien: 'Thu ngân Q1', noiDung: 'Thu đủ HD0011 — chờ sale chốt lead.' }),
    ];
    leads.push(l);
  }

  /* 11 · Done MBS — đã đổ về hội viên */
  {
    const l = base('l11', 'c11', 'q7', 'won', {
      nguon: 'PAGE', ct: 'sd-2', nhuCau: 'Gói năm', dv: 'dv-gym', sale: 'nv5', tao: luc(-12, 9, 0), capNhat: luc(-3, 18, 0),
    });
    l.lichHen = { id: 'ap11', batDau: luc(-10, 18, 0), ketThuc: luc(-10, 18, 45), nhanVienId: 'nv5', nhanVienTen: 'Đỗ Trưởng Nhóm', trangThai: 'arrived' };
    l.luotDen = { id: 'cv11', denLuc: luc(-10, 18, 0), saleTen: 'Đỗ Trưởng Nhóm' };
    l.tapThu = { id: 'tr11', maTapThu: 'TRY-0011', loai: 'club', batDau: luc(-8, 18, 0), trangThai: 'completed', ketQua: 'hai-long' };
    l.hopDong = hd('o12');
    l.wonLuc = luc(-3, 18, 0);
    l.dongLuc = l.wonLuc;
    l.laHoiVien = true;
    l.maHoiVien = 'HV0011';
    l.suKien = [
      stageEv(undefined, 'new', luc(-12, 9, 0), HT),
      stageEv('new', 'caring', luc(-12, 9, 20), 'Đỗ Trưởng Nhóm'),
      stageEv('caring', 'booked', luc(-11, 10, 0), 'Đỗ Trưởng Nhóm'),
      stageEv('booked', 'visited', luc(-10, 18, 0), 'Lễ tân Q7'),
      stageEv('visited', 'trial_club', luc(-9, 10, 0), 'Đỗ Trưởng Nhóm'),
      ev({ loai: 'hop-dong', luc: luc(-3, 17, 50), nguoiThucHien: 'Đỗ Trưởng Nhóm', moTaKhoa: 'lead.sk.ganHopDong', moTaThamSo: { ma: 'HD0012', phieu: 'PT0012' } }),
      stageEv('trial_club', 'won', luc(-3, 18, 0), 'Đỗ Trưởng Nhóm'),
      ev({ loai: 'hoi-vien', luc: luc(-3, 18, 0), nguoiThucHien: HT, moTaKhoa: 'lead.sk.daVeMbs', moTaThamSo: { ma: 'HV0011' } }),
    ];
    leads.push(l);
  }

  /* 12 · Done nhưng CHƯA đổ về MBS — lệch cần xử lý (HD0002 phải sinh 3 gói) */
  {
    const l = base('l12', 'c12', 'q1', 'won', {
      nguon: 'DATA_REPORT', ct: 'sd-3', nhuCau: 'Mua 3 gói tháng cho gia đình', dv: 'dv-gym', sale: 'u-sale', tao: luc(-9, 9, 0), capNhat: luc(-2, 11, 0),
    });
    l.lichHen = { id: 'ap12', batDau: luc(-8, 18, 0), ketThuc: luc(-8, 18, 45), nhanVienId: 'u-sale', nhanVienTen: 'Trần Sales', trangThai: 'arrived' };
    l.luotDen = { id: 'cv12', denLuc: luc(-8, 18, 0), saleTen: 'Trần Sales' };
    l.hopDong = hd('o2');
    l.wonLuc = luc(-2, 11, 0);
    l.dongLuc = l.wonLuc;
    l.suKien = [
      stageEv(undefined, 'new', luc(-9, 9, 0), HT),
      stageEv('new', 'caring', luc(-9, 9, 30), 'Trần Sales'),
      stageEv('caring', 'booked', luc(-9, 14, 0), 'Trần Sales'),
      stageEv('booked', 'visited', luc(-8, 18, 0), 'Lễ tân Q1'),
      ev({ loai: 'hop-dong', luc: luc(-2, 10, 50), nguoiThucHien: 'Trần Sales', moTaKhoa: 'lead.sk.ganHopDong', moTaThamSo: { ma: 'HD0002', phieu: 'PT0001' } }),
      stageEv('visited', 'won', luc(-2, 11, 0), 'Trần Sales', 'Đăng ký ngay sau khi tham quan'),
    ];
    leads.push(l);
  }

  /* 13 · Không đăng ký sau tập thử */
  {
    const l = base('l13', 'c13', 'q1', 'lost', {
      nguon: 'PAGE', ct: 'sd-1', nhuCau: 'Gói gym sinh viên', dv: 'dv-gym', sale: 'nv8', tao: luc(-10, 20, 0), capNhat: luc(-2, 10, 0),
    });
    l.lichHen = { id: 'ap13', batDau: luc(-8, 19, 0), ketThuc: luc(-8, 19, 45), nhanVienId: 'nv8', nhanVienTen: 'Phan Minh Thư', trangThai: 'arrived' };
    l.luotDen = { id: 'cv13', denLuc: luc(-8, 19, 0) };
    l.tapThu = { id: 'tr13', maTapThu: 'TRY-0013', loai: 'club', batDau: luc(-6, 19, 0), trangThai: 'completed', ketQua: 'khong-phu-hop' };
    l.lyDoKhongDangKy = 'Giá cao so với ngân sách';
    l.dongLuc = luc(-2, 10, 0);
    l.suKien = [
      stageEv(undefined, 'new', luc(-10, 20, 0), HT),
      stageEv('new', 'caring', luc(-10, 20, 30), 'Phan Minh Thư'),
      stageEv('caring', 'booked', luc(-9, 9, 0), 'Phan Minh Thư'),
      stageEv('booked', 'visited', luc(-8, 19, 0), 'Lễ tân Q1'),
      stageEv('visited', 'trial_club', luc(-7, 9, 0), 'Phan Minh Thư'),
      stageEv('trial_club', 'lost', luc(-2, 10, 0), 'Phan Minh Thư', 'Giá cao so với ngân sách'),
    ];
    leads.push(l);
  }

  /* 14 · Không đăng ký từ bước chăm sóc */
  {
    const l = base('l14', 'c14', 'q7', 'lost', {
      nguon: 'DATA_REPORT', ct: 'sd-3', dv: 'dv-gym', sale: 'nv7', tao: luc(-15, 9, 0), capNhat: luc(-5, 9, 0),
    });
    l.lyDoKhongDangKy = 'Không liên lạc được';
    l.dongLuc = luc(-5, 9, 0);
    l.suKien = [
      stageEv(undefined, 'new', luc(-15, 9, 0), HT),
      stageEv('new', 'caring', luc(-15, 10, 0), 'Ngô Tư Vấn'),
      ev({ loai: 'hoat-dong', luc: luc(-8, 10, 0), nguoiThucHien: 'Ngô Tư Vấn', loaiHoatDong: 'call', ketQua: 'wrong_number', noiDung: 'Số thuê bao không đúng.' }),
      stageEv('caring', 'lost', luc(-5, 9, 0), 'Ngô Tư Vấn', 'Không liên lạc được'),
    ];
    leads.push(l);
  }

  /* 15 · Lead mới Q7, chưa có số */
  {
    const l = base('l15', 'c15', 'q7', 'new', {
      nguon: 'PAGE', ct: 'sd-2', nhuCau: 'Hỏi lớp nhóm cuối tuần', dv: 'dv-group', tao: sau(-300),
    });
    l.suKien = [stageEv(undefined, 'new', l.taoLuc, HT, 'Khách nhắn Page')];
    leads.push(l);
  }

  /* 16 · Sale take care — khách được giới thiệu */
  {
    const l = base('l16', 'c16', 'q1', 'caring', {
      nguon: 'REFERRAL', nhuCau: 'Bạn là hội viên HV0001 giới thiệu', dv: 'dv-gym', sale: 'nv8', tao: luc(-1, 11, 0), capNhat: luc(-1, 11, 30), hen: luc(2, 10, 0),
    });
    l.hoatDongGanNhat = { loai: 'message', luc: luc(-1, 11, 30), ketQua: 'interested' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-1, 11, 0), 'Phan Minh Thư'),
      stageEv('new', 'caring', luc(-1, 11, 5), 'Phan Minh Thư'),
      ev({ loai: 'hoat-dong', luc: luc(-1, 11, 30), nguoiThucHien: 'Phan Minh Thư', loaiHoatDong: 'message', ketQua: 'interested', noiDung: 'Gửi ưu đãi giới thiệu qua Zalo.' }),
    ];
    leads.push(l);
  }

  /* 17 · booked nhưng không có lịch hẹn — dữ liệu cũ, lệch */
  {
    const l = base('l17', 'c17', 'q1', 'booked', {
      nguon: 'PAGE', ct: 'sd-1', nhuCau: 'Trải nghiệm miễn phí 1 buổi', dv: 'dv-gym', sale: 'u-sale', tao: luc(-4, 13, 0), capNhat: luc(-4, 13, 0),
    });
    l.suKien = [
      stageEv(undefined, 'new', luc(-4, 13, 0), HT),
      stageEv('new', 'booked', luc(-4, 13, 0), HT, 'Chuyển từ hệ cũ ("hẹn trải nghiệm") — chưa có lịch hẹn'),
    ];
    leads.push(l);
  }

  /* 18 · Đã lên CLB, quá hạn chăm sóc */
  {
    const l = base('l18', 'c18', 'q7', 'visited', {
      nguon: 'DATA_REPORT', ct: 'sd-4', nhuCau: 'PT online + offline', dv: 'dv-pt', sale: 'nv5', tao: luc(-4, 9, 0), capNhat: luc(-1, 19, 0), hen: luc(-1, 20, 0),
    });
    l.lichHen = { id: 'ap18', batDau: luc(-1, 18, 30), ketThuc: luc(-1, 19, 15), nhanVienId: 'nv5', nhanVienTen: 'Đỗ Trưởng Nhóm', trangThai: 'arrived' };
    l.luotDen = { id: 'cv18', denLuc: luc(-1, 18, 35), roiLuc: luc(-1, 19, 0), saleTen: 'Đỗ Trưởng Nhóm', ptTen: 'Lý PT Hào', ketQua: 'Đo InBody' };
    l.suKien = [
      stageEv(undefined, 'new', luc(-4, 9, 0), HT),
      stageEv('new', 'caring', luc(-4, 9, 10), 'Đỗ Trưởng Nhóm'),
      stageEv('caring', 'booked', luc(-3, 9, 0), 'Đỗ Trưởng Nhóm'),
      ev({ loai: 'den-clb', luc: luc(-1, 18, 35), nguoiThucHien: 'Lễ tân Q7', noiDung: 'Đo InBody' }),
      stageEv('booked', 'visited', luc(-1, 18, 35), 'Lễ tân Q7'),
    ];
    leads.push(l);
  }

  return {
    khach,
    leads,
    hopDong,
    hoiVien: { c11: 'HV0011' },
    seq: 100,
  };
}
