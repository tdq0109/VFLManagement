import { money, toIsoDate } from '@/lib/format';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { rankOf, ROLE_KHOA, ROLE_RANK, type Role } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import type { Vnd } from '@/lib/api/types';
import {
  TRANG_THAI_HOP_DONG_KHOA,
  type DongHopDong,
  type HopDong,
  type KhuyenMaiApDung,
  type LyDoChan,
  type ThanhToanHopDong,
  type TrangThaiHienThi,
  type TrangThaiHopDong,
} from './types';

/* Máy trạng thái + phép tính tiền của hợp đồng — hàm thuần, không import React,
   không gọi API. Backend .NET vẫn phải kiểm lại tất cả.

   Năm chỗ đừng gỡ khi sửa: chặn nhảy cóc trạng thái (CHUYEN_TIEP là nguồn sự
   thật duy nhất, đừng rải if trong component); chặn phát hành khi chưa thu đủ;
   chặn người lập tự xác minh hợp đồng của mình, kể cả khi đủ cấp bậc; giảm giá
   tính trên tạm tính rồi làm tròn một lần chứ không làm tròn từng dòng;
   het-han suy ra từ ngayKetThuc chứ không lưu.

   Từ 26/09/2026 toàn hệ thống bán theo MỘT giá niêm yết: đơn giá mỗi dòng luôn
   là giá niêm yết, không còn giá sàn / ưu đãi tối đa để kiểm. */

/** Bảng chuyển trạng thái hợp lệ — nguồn sự thật duy nhất. Mới dựng luồng
    thuận và huỷ trước khi phát hành; các cạnh còn lại cố ý chưa có, vì mở cạnh
    trước khi có bút toán đảo là cách nhanh nhất để mất dấu tiền. */
export const CHUYEN_TIEP: Record<TrangThaiHopDong, readonly TrangThaiHopDong[]> = {
  'bao-gia': ['cho-thu-tien', 'da-huy'],
  /* `cho-xac-minh` là trạng thái SUY RA từ phiếu pending, không phải một mốc được lưu.
     Dữ liệu nhập cũ có thể đã có phiếu confirmed khi hợp đồng vẫn ở awaiting_payment;
     khi đó phải cho đi thẳng tới phát hành, nếu không màn chỉ bày nút gửi một phiếu không
     còn tồn tại và backend trả INVALID_TRANSITION. Điều kiện đủ tiền + PAYMENT_CONFIRM vẫn
     được kiểm ở viSaoKhongChuyenDuoc và kiểm lại tại backend. */
  'cho-thu-tien': ['cho-xac-minh', 'da-phat-hanh', 'da-huy'],
  'cho-xac-minh': ['da-phat-hanh', 'da-huy'],
  'da-phat-hanh': ['da-ky'],
  /* Ký xong backend tự chốt (6.12): gói hẹn ngày → 'cho-kich-hoat', gói bắt đầu hôm nay →
     'da-kich-hoat' ngay trong lệnh ký. Cạnh 'da-ky' → 'da-kich-hoat' chỉ còn cho hợp đồng ký
     khi CHƯA cấp gói (dữ liệu trước đợt C): lệnh đó cấp + kích hoạt. */
  'da-ky': ['da-kich-hoat'],
  /* "Thử kích hoạt" — cho gói còn vướng điều kiện. Backend uỷ thác cho `xacNhanDaThanhToan`
     (cấp gói và kích hoạt đều idempotent); gói chỉ hẹn ngày thì không có gì để bấm, hợp đồng
     tự sang 'da-kich-hoat' khi lượt quét kích hoạt gói tới ngày. */
  'cho-kich-hoat': ['da-kich-hoat'],
  'da-kich-hoat': [],
  'da-huy': [],
  'da-cham-dut': [],
  'tam-dung': [],
};

/**
 * Mã quyền THẬT mà backend đòi ở từng bước — khớp `HopDongCommandService.quyenCho()`.
 *
 * Đây mới là thẩm quyền. Bảng `QUYEN_CHUYEN` bên dưới chỉ còn là lưới dự phòng cho trường hợp
 * phiên đăng nhập chưa mang theo grant nào.
 *
 * Trước 24/09 màn chỉ gác bằng cấp bậc vai trò, nên một tài khoản CÓ `PAYMENT_CONFIRM` nhưng
 * mang vai trò `staff` vẫn bị nút chặn với lời nhắn "cần Kế toán trở lên" — frontend từ chối
 * đúng cái việc mà backend cho phép.
 */
export const MA_QUYEN_CHUYEN: Partial<Record<TrangThaiHopDong, readonly string[]>> = {
  /* Khớp QuyenHopDong.CHOT / TAO ở backend: có MỘT mã trong danh sách là đủ. Trước 03/11 bước ký
     chỉ nhận SALES_WRITE nên Sale giữ CONTRACT_CONFIRM bị khoá nút Ký dù backend cho phép. */
  'cho-thu-tien': ['CONTRACT_CONFIRM', 'SALES_WRITE', 'ORDER_CREATE'],
  'da-phat-hanh': ['PAYMENT_CONFIRM'],
  'da-ky': ['CONTRACT_CONFIRM', 'SALES_WRITE'],
  'da-kich-hoat': ['MEMBER_MANAGE'],
  'da-huy': ['SALES_WRITE'],
};

/**
 * Mã huỷ theo BƯỚC hiện tại (ORD-03) — khớp `QuyenHopDong.huyTheoTrangThai` ở backend:
 * báo giá → ORDER_CANCEL_DRAFT (vẫn nhận mã chốt cũ); đã chốt chưa thu → ORDER_CANCEL_CONFIRMED
 * (Quản lý CLB). Có một mã bất kỳ trong danh sách là đủ.
 */
export const MA_QUYEN_HUY: Partial<Record<TrangThaiHopDong, readonly string[]>> = {
  'bao-gia': ['ORDER_CANCEL_DRAFT', 'CONTRACT_CONFIRM', 'SALES_WRITE'],
  'cho-thu-tien': ['ORDER_CANCEL_CONFIRMED'],
  'cho-xac-minh': ['ORDER_CANCEL_CONFIRMED'],
};

/** Cấp bậc tối thiểu để thực hiện từng bước chuyển. Chỉ để chặn sớm và ẩn
    nút, backend .NET phải kiểm lại. */
export const QUYEN_CHUYEN: Record<TrangThaiHopDong, Role> = {
  'bao-gia': 'staff',
  'cho-thu-tien': 'staff',
  'cho-xac-minh': 'staff',
  /* Xác minh thu tiền là việc của kế toán trở lên. */
  'da-phat-hanh': 'accountant',
  'da-ky': 'staff',
  'cho-kich-hoat': 'staff',
  'da-kich-hoat': 'staff',
  /* Huỷ trước phát hành: trưởng nhóm. Huỷ sau phát hành là hoá đơn đã ghi,
     cần Giám đốc và một bút toán đảo — chưa làm. */
  'da-huy': 'leader',
  'da-cham-dut': 'manager',
  'tam-dung': 'manager',
};

/** Năm bước hiển thị trên thanh tiến trình. Nhiều trạng thái gộp về một bước:
    phát hành và ký là hai lần bấm nhưng với người dùng là một chặng giấy tờ. */
export const BUOC_HOP_DONG: { khoa: string; trangThai: readonly TrangThaiHopDong[] }[] = [
  { khoa: 'hopDong.buoc.baoGia', trangThai: ['bao-gia'] },
  { khoa: 'hopDong.buoc.thuTien', trangThai: ['cho-thu-tien'] },
  /* 03/11: bỏ bước kế toán xác minh — người thu xác nhận luôn. Bước chỉ còn hiện cho hợp đồng còn phiếu
     chờ xác nhận (người thu không giữ PAYMENT_CONFIRM) — xem buocHienThi(). */
  { khoa: 'hopDong.buoc.xacMinh', trangThai: ['cho-xac-minh'] },
  { khoa: 'hopDong.buoc.phatHanhKy', trangThai: ['da-phat-hanh', 'da-ky'] },
  /* QĐ10 (họp 15/10): sau ký là "Chờ kích hoạt" (gói chưa tới ngày), bước cuối là "Đã kích
     hoạt" (thay "Hoàn tất / Hiệu lực"). `cho-kich-hoat` là bước riêng: khi nó xuất hiện, người
     dùng cần thấy việc còn lại nằm ở KÍCH HOẠT GÓI, không phải ở giấy tờ. */
  { khoa: 'hopDong.buoc.kichHoat', trangThai: ['cho-kich-hoat'] },
  { khoa: 'hopDong.buoc.hieuLuc', trangThai: ['da-kich-hoat'] },
];

// Tiền

/** Thành tiền một dòng. Đơn giá đã là số nguyên đồng nên không làm tròn ở
    đây. */
/**
 * Ngày kết thúc của một gói bắt đầu `ngayBatDau` (yyyy-MM-dd), cùng luật backend tính hạn
 * (`MembershipActivationService.computeValidUntil`): cộng số tháng rồi cộng số ngày; ngày không có
 * ở tháng đích thì lùi về ngày cuối tháng (31/01 + 1 tháng = 28/02 hoặc 29/02), như Java `plusMonths`.
 * Trả `null` khi chưa có ngày bắt đầu hoặc gói không có thời hạn.
 */
export function ngayKetThucGoi(
  ngayBatDau: string | undefined,
  soThang: number | undefined,
  soNgay: number | undefined,
): string | null {
  const m = soThang ?? 0;
  const d = soNgay ?? 0;
  if (!ngayBatDau || m + d <= 0) return null;
  const [nam, thang, ngay] = ngayBatDau.split('-').map(Number);
  if (!nam || !thang || !ngay) return null;
  const thangDich = thang - 1 + m;
  const cuoiThang = new Date(Date.UTC(nam, thangDich + 1, 0)).getUTCDate();
  const kq = new Date(Date.UTC(nam, thangDich, Math.min(ngay, cuoiThang)));
  kq.setUTCDate(kq.getUTCDate() + d);
  return kq.toISOString().slice(0, 10);
}

export function thanhTienDong(dong: Pick<DongHopDong, 'donGia' | 'soLuong'>): Vnd {
  return dong.donGia * dong.soLuong;
}

export interface TongHopDong {
  tamTinh: Vnd;
  giam: Vnd;
  /** Sau giảm, CHƯA VAT (QĐ1). */
  truocThue: Vnd;
  /** VAT cộng thêm. */
  vat: Vnd;
  /** Số khách trả = truocThue + vat. */
  tong: Vnd;
}

/**
 * Tổng hợp đồng, SUY TỪ chính các dòng — không tự áp khuyến mãi lần nào.
 *
 * ════════════════════════════════════════════════════════════════════
 * Vì sao không còn nhận `khuyenMai`
 * ════════════════════════════════════════════════════════════════════
 *
 * `donGia` mà backend trả về là "đơn giá thực bán SAU MỌI khoản giảm phân bổ về dòng"
 * (`HopDongViews.DongHopDong`) — khuyến mãi cấp hợp đồng đã nằm trong đó rồi. Bản cũ nhận
 * `khuyenMai` và trừ thêm một lần nữa.
 *
 * Hậu quả đo được (kiểm thử 24/09): HD-00022 Family + KM20 có `gross_sold = 16 triệu` trong
 * DB, nhưng danh sách và chi tiết hiển thị 12,8 triệu, và "còn phải thu" cũng 12,8 triệu —
 * tức màn nói với thu ngân một con số THẤP HƠN số tiền thật phải thu.
 *
 * Nay ba con số đều suy từ dữ liệu dòng, nên không có đường nào để đếm hai lần:
 *
 *     tamTinh = Σ(giaNiemYet × soLuong)     giá trị trước mọi khoản giảm
 *     tong    = Σ(donGia     × soLuong)     đúng thứ backend đã tính
 *     giam    = tamTinh − tong              gồm CẢ giảm dòng lẫn giảm cấp hợp đồng
 *
 * `giam` vì thế rộng hơn "khuyến mãi": nó là tổng mọi khoản đã giảm, đúng như bảng giá của
 * backend (`base − totalGross`). Hợp đồng cũ chưa có `giaNiemYet` thì lùi về `donGia`, cho ra
 * giam = 0 — thà không hiện khoản giảm còn hơn hiện sai tổng.
 */
export function tinhTongHopDong(dong: readonly DongHopDong[]): TongHopDong {
  const tamTinh = dong.reduce((t, d) => t + (d.giaNiemYet || d.donGia) * d.soLuong, 0);
  /* QĐ1: dòng đã lưu mang sẵn `thanhTien` (gross) và `thue` từ backend — dùng nguyên, không tính
     lại. Dòng nháp chưa có thì ước lượng: VAT = round(sau giảm × thuế suất), đúng cách backend
     cộng thuế (ThueVat). Bảng giá của backend (BangGiaBackend) vẫn là con số chính thức. */
  let truocThue = 0;
  let vat = 0;
  for (const d of dong) {
    if (d.thanhTien !== undefined) {
      const thue = d.thue ?? 0;
      truocThue += d.thanhTien - thue;
      vat += thue;
    } else {
      const sauGiam = thanhTienDong(d);
      truocThue += sauGiam;
      vat += d.giaGomThue ? 0 : Math.round(sauGiam * (d.thueSuat ?? 0));
    }
  }
  return { tamTinh, giam: Math.max(0, tamTinh - truocThue), truocThue, vat, tong: truocThue + vat };
}

/**
 * Tiền ĐÃ VỀ — chỉ phiếu đã xác minh, phiếu đã huỷ không tính.
 *
 * Bản cũ cộng cả phiếu đang chờ xác minh. Hậu quả đo được (kiểm thử 24/09): xác minh 4 triệu
 * rồi ghi thêm phiếu 6 triệu chưa xác minh, màn tính "đã thu đủ", ẩn nút xác nhận và hiện nút
 * phát hành — còn backend chỉ thấy 4 triệu nên từ chối phát hành. Không nút nào đi tiếp được.
 *
 * Ghi phiếu KHÔNG phải nhận tiền: người bán ghi, người có PAYMENT_CONFIRM mới xác minh. Đây là
 * cùng một định nghĩa mà backend dùng để quyết định cho phát hành hay không.
 */
export function tienDaThu(hd: { thanhToan: readonly ThanhToanHopDong[] }): Vnd {
  return hd.thanhToan
    .filter((t) => !t.daHuy && t.daXacMinh)
    .reduce((tong, t) => tong + t.soTien, 0);
}

/**
 * Tiền đã ghi phiếu nhưng CHƯA ai xác minh.
 *
 * Tách riêng thay vì gộp vào `tienDaThu`: màn cần hiện được "đang chờ xác minh 6 triệu" để
 * người thu ngân biết còn việc phải làm, nhưng con số đó không được tính là đã thu.
 */
export function tienChoXacMinh(hd: { thanhToan: readonly ThanhToanHopDong[] }): Vnd {
  return hd.thanhToan
    .filter((t) => !t.daHuy && !t.daXacMinh)
    .reduce((tong, t) => tong + t.soTien, 0);
}

/** Còn phải thu. Không bao giờ âm; thu thừa chưa xử lý. */
export function conPhaiThu(
  hd: Pick<HopDong, 'dong'> & {
    khuyenMai?: KhuyenMaiApDung;
    thanhToan: readonly ThanhToanHopDong[];
  },
): Vnd {
  return Math.max(0, tinhTongHopDong(hd.dong).tong - tienDaThu(hd));
}

export function daThuDu(
  hd: Pick<HopDong, 'dong'> & {
    khuyenMai?: KhuyenMaiApDung;
    thanhToan: readonly ThanhToanHopDong[];
  },
): boolean {
  return conPhaiThu(hd) === 0;
}

// Máy trạng thái

export function chuyenTiepDuoc(tu: TrangThaiHopDong, den: TrangThaiHopDong): boolean {
  return CHUYEN_TIEP[tu].includes(den);
}

export function cacTrangThaiTiepTheo(tu: TrangThaiHopDong): TrangThaiHopDong[] {
  return [...CHUYEN_TIEP[tu]];
}

/** Bước thuận kế tiếp (bỏ qua huỷ / tạm dừng) — nút hành động chính của màn. */
export function buocKeTiep(tu: TrangThaiHopDong): TrangThaiHopDong | null {
  return CHUYEN_TIEP[tu].find((t) => t !== 'da-huy' && t !== 'tam-dung') ?? null;
}

/** Chỉ số bước trên thanh tiến trình; -1 nếu hợp đồng đã ra khỏi luồng thuận. */
export function buocHienTai(trangThai: TrangThaiHopDong): number {
  return buocHienThi(trangThai).findIndex((b) => b.trangThai.includes(trangThai));
}

/** Các bước vẽ trên thanh tiến trình. Bước "Xác minh" chỉ hiện khi hợp đồng đang thực sự ở đó
    (phiếu còn chờ người có PAYMENT_CONFIRM xác nhận); luồng bình thường đi thẳng Thu tiền →
    Phát hành & ký. */
export function buocHienThi(trangThai: TrangThaiHopDong) {
  return BUOC_HOP_DONG.filter((b) => b.khoa !== 'hopDong.buoc.xacMinh' || trangThai === 'cho-xac-minh');
}

/**
 * 03/11 — đặt cọc / trả góp: tiền tối thiểu phải thu để phát hành / ký / kích hoạt. Backend tính theo "% thu
 * tối thiểu" của từng gói (màn Sản phẩm); thiếu số này (bản backend cũ, không có quyền tiền) thì là tổng hợp đồng.
 */
export function nguongPhatHanh(hd: Pick<HopDong, 'dong'> & { nguongPhatHanh?: Vnd | null }): Vnd {
  const tong = tinhTongHopDong(hd.dong).tong;
  return hd.nguongPhatHanh == null ? tong : Math.min(tong, hd.nguongPhatHanh);
}

/** Đã thu (đã xác minh) đạt ngưỡng phát hành chưa. */
export function daDatNguong(
  hd: Pick<HopDong, 'dong'> & { nguongPhatHanh?: Vnd | null; thanhToan: readonly ThanhToanHopDong[] },
): boolean {
  return tienDaThu(hd) >= nguongPhatHanh(hd);
}

/** Trạng thái còn ghi phiếu thu được (khi còn nợ): trước và SAU phát hành — trả góp thu tiếp các kỳ sau. */
const TRANG_THAI_THU_DUOC: readonly TrangThaiHopDong[] = [
  'cho-thu-tien',
  'da-phat-hanh',
  'da-ky',
  'cho-kich-hoat',
  'da-kich-hoat',
];

export function coTheThuTien(hd: Pick<HopDong, 'trangThai'>): boolean {
  return TRANG_THAI_THU_DUOC.includes(hd.trangThai);
}

type HopDongDeKiem = Pick<HopDong, 'trangThai' | 'dong' | 'nguoiLapId'> & {
  thanhToan: readonly ThanhToanHopDong[];
  /** 03/11 — ngưỡng phát hành theo % của gói (xem nguongPhatHanh). */
  nguongPhatHanh?: Vnd | null;
  khuyenMai?: KhuyenMaiApDung;
  ngayBatDau?: string;
  /** ORD-01: yêu cầu duyệt giảm tay phải xong trước Chờ thu tiền. */
  duyetGiamTay?: HopDong['duyetGiamTay'];
  /* Quyền được kiểm TẠI CLB bán: có PAYMENT_CONFIRM ở CLB A không cho xác minh tiền của
     CLB B. Cùng phạm vi mà backend dùng. */
  locationId?: string;
};

/** Vì sao chưa chuyển được sang den — null nghĩa là chuyển được. Trả câu giải
    thích chứ không phải boolean: người vận hành cần biết còn thiếu bao nhiêu
    tiền, chứ không phải một nút xám không nói gì. */
export function viSaoKhongChuyenDuoc(
  hd: HopDongDeKiem,
  den: TrangThaiHopDong,
  actor: Pick<UserProfile, 'id' | 'role' | 'permissions' | 'branchPermissions'>,
): LyDoChan | null {
  const tu = hd.trangThai;

  if (tu === den) return { khoa: 'hopDong.chan.dangOTrangThaiNay' };

  /* Bảng chuyển tiếp là cửa đầu tiên, không ngoại lệ. */
  if (!chuyenTiepDuoc(tu, den)) {
    /* Hai tên trạng thái đi ra dưới dạng khoá; lyDoThanhChu() dịch lồng. */
    return {
      khoa: 'hopDong.chan.khongChuyenThang',
      thamSo: { tu: TRANG_THAI_HOP_DONG_KHOA[tu], den: TRANG_THAI_HOP_DONG_KHOA[den] },
    };
  }

  /* Grant THẬT trước, cấp bậc vai trò chỉ là lưới dự phòng.
  
     Có mã quyền cho bước này và phiên đăng nhập mang theo grant → quyết định bằng grant, đúng
     thứ backend sẽ kiểm. Không có grant nào trong phiên (phiên cũ, hoặc backend chưa trả) thì
     mới lùi về so cấp bậc, để không mở toang màn cho mọi người. */
  const maQuyen = MA_QUYEN_CHUYEN[den];
  const coDuLieuQuyen =
    (actor.permissions?.length ?? 0) > 0 ||
    Object.keys(actor.branchPermissions ?? {}).length > 0;
  /* Huỷ: mã theo bước hiện tại (ORD-03), không phải một mã cho mọi bước. */
  const maHuy = den === 'da-huy' ? MA_QUYEN_HUY[tu] : undefined;

  if (maHuy && coDuLieuQuyen) {
    if (!maHuy.some((m) => coQuyenTaiClb(actor, m, hd.locationId))) {
      return { khoa: 'hopDong.chan.thieuQuyen', thamSo: { quyen: maHuy[0] ?? '' } };
    }
  } else if (maQuyen && coDuLieuQuyen) {
    if (!maQuyen.some((m) => coQuyenTaiClb(actor, m, hd.locationId))) {
      return { khoa: 'hopDong.chan.thieuQuyen', thamSo: { quyen: maQuyen[0] ?? '' } };
    }
  } else {
    const canRole = QUYEN_CHUYEN[den];
    if (rankOf(actor.role) < ROLE_RANK[canRole]) {
      return { khoa: 'hopDong.chan.canVaiTro', thamSo: { vaiTro: ROLE_KHOA[canRole] } };
    }
  }

  if (den === 'cho-thu-tien') {
    /* ORD-02: yêu cầu duyệt giảm tay phải xong trước Chờ thu tiền (backend chặn lại bằng
       PENDING_DISCOUNT_APPROVAL). */
    if (hd.duyetGiamTay === 'cho-duyet') return { khoa: 'dcHopDong.chan.choDuyetGiamTay' };
    if (hd.duyetGiamTay === 'tu-choi') return { khoa: 'dcHopDong.chan.giamTayBiTuChoi' };
    if (hd.dong.length === 0) return { khoa: 'hopDong.chan.chuaCoSanPham' };
    if (hd.dong.some((d) => d.soLuong < 1)) return { khoa: 'hopDong.chan.soLuongNhoHon1' };
    if (tinhTongHopDong(hd.dong).tong <= 0) {
      return { khoa: 'hopDong.chan.tongPhaiLonHon0' };
    }
  }

  /* Chưa thu đủ ngưỡng thì không đi tiếp, chặn ở cả hai cửa. 03/11: ngưỡng = % thu tối thiểu của gói
     (đặt cọc / trả góp); gói đòi thu đủ thì như cũ. */
  if ((den === 'cho-xac-minh' || den === 'da-phat-hanh') && !daDatNguong(hd)) {
    return nguongPhatHanh(hd) >= tinhTongHopDong(hd.dong).tong
      ? { khoa: 'hopDong.chan.chuaThuDu', thamSo: { soTien: money(conPhaiThu(hd)) } }
      : { khoa: 'hopDong.chan.chuaDatNguong', thamSo: { soTien: money(nguongPhatHanh(hd) - tienDaThu(hd)) } };
  }

  /* 03/11: bỏ bước kế toán xác minh — người lập được tự phát hành (backend vốn không chặn; quyền thật là
     PAYMENT_CONFIRM tại CLB bán, nay cấp cho mọi vai trò thu tiền). Đối soát cuối tháng thay cho tách nhiệm. */

  /* Hiệu lực SINH RA lúc hoàn tất (gói kích hoạt cùng lúc, ngày bắt đầu = ngày hoàn tất), nên
     không đòi ngày bắt đầu trước khi hoàn tất. Bản cũ đòi `ngayBatDau` — trường mà backend chưa
     từng trả — nên nút Hoàn tất bị khoá vĩnh viễn với mọi hợp đồng dừng ở "Đã ký". Điều kiện
     thật là đã thu đủ; backend kiểm lại. */
  if (den === 'da-kich-hoat' && !daDatNguong(hd)) {
    return { khoa: 'hopDong.chan.chuaDatNguong', thamSo: { soTien: money(nguongPhatHanh(hd) - tienDaThu(hd)) } };
  }

  return null;
}

/** Vì sao chưa ghi được phiếu thu — null nghĩa là thu được. Thu thừa, trả góp
    và công nợ chưa làm, hiện chỉ cho thu đúng phần còn lại hoặc ít hơn. */
export function viSaoKhongThuDuoc(hd: HopDongDeKiem, soTien: number): LyDoChan | null {
  if (!coTheThuTien(hd)) return { khoa: 'hopDong.chanThu.saiBuoc' };
  if (!Number.isFinite(soTien) || soTien <= 0) {
    return { khoa: 'hopDong.chanThu.soTienPhaiLonHon0' };
  }
  const con = conPhaiThu(hd);
  if (con === 0) return { khoa: 'hopDong.chanThu.daThuDu' };
  if (soTien > con) {
    return { khoa: 'hopDong.chanThu.vuotQuaConPhaiThu', thamSo: { soTien: money(con) } };
  }
  return null;
}

// Trạng thái suy ra

/** het-han suy ra từ ngày chứ không lưu. So sánh chuỗi 'YYYY-MM-DD' nên
    không dính lệch múi giờ (dùng toIsoDate(), không toISOString()). */
export function trangThaiHienThi(
  hd: Pick<HopDong, 'trangThai'> & { ngayKetThuc?: string },
  homNay: Date = new Date(),
): TrangThaiHienThi {
  if (hd.trangThai !== 'da-kich-hoat') return hd.trangThai;
  if (hd.ngayKetThuc && toIsoDate(homNay) > hd.ngayKetThuc) return 'het-han';
  return 'da-kich-hoat';
}

/** Hợp đồng còn sửa được nội dung không. Sau khi chốt bán là chứng từ, chỉ đi
    theo máy trạng thái. */
export function suaDuocNoiDung(hd: Pick<HopDong, 'trangThai'>): boolean {
  return hd.trangThai === 'bao-gia';
}

