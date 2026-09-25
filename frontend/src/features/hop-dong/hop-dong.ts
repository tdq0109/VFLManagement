/* Nhập thẳng module hàm thuần, không qua cửa công khai '@/features/san-pham':
   cửa đó kéo theo cả màn hình .tsx, tức là kéo React vào tầng hàm thuần. */
import { viPhamGiaSan } from '@/features/san-pham/gia';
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

   Sáu chỗ đừng gỡ khi sửa: chặn nhảy cóc trạng thái (CHUYEN_TIEP là nguồn sự
   thật duy nhất, đừng rải if trong component); chặn phát hành khi chưa thu đủ;
   chặn người lập tự xác minh hợp đồng của mình, kể cả khi đủ cấp bậc; chặn bán
   dưới giá sàn bằng viPhamGiaSan() của san-pham; giảm giá tính trên tạm tính
   rồi làm tròn một lần chứ không làm tròn từng dòng; het-han suy ra từ
   ngayKetThuc chứ không lưu. */

/** Bảng chuyển trạng thái hợp lệ — nguồn sự thật duy nhất. Mới dựng luồng
    thuận và huỷ trước khi phát hành; các cạnh còn lại cố ý chưa có, vì mở cạnh
    trước khi có bút toán đảo là cách nhanh nhất để mất dấu tiền. */
export const CHUYEN_TIEP: Record<TrangThaiHopDong, readonly TrangThaiHopDong[]> = {
  'bao-gia': ['cho-thu-tien', 'da-huy'],
  'cho-thu-tien': ['cho-xac-minh', 'da-huy'],
  'cho-xac-minh': ['da-phat-hanh', 'da-huy'],
  'da-phat-hanh': ['da-ky'],
  'da-ky': ['dang-hieu-luc'],
  /* Kích hoạt tay xong thì bấm "Đang hiệu lực" để đóng hợp đồng. Backend uỷ thác lệnh này
     cho chính `xacNhanDaThanhToan`, mà cấp gói và kích hoạt đều idempotent — nên nó chỉ còn
     việc đóng hợp đồng, không cấp thêm gói nào. */
  'cho-kich-hoat': ['dang-hieu-luc'],
  'dang-hieu-luc': [],
  'da-huy': [],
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
export const MA_QUYEN_CHUYEN: Partial<Record<TrangThaiHopDong, string>> = {
  'cho-thu-tien': 'ORDER_CREATE',
  'da-phat-hanh': 'PAYMENT_CONFIRM',
  'da-ky': 'SALES_WRITE',
  'dang-hieu-luc': 'MEMBER_MANAGE',
  'da-huy': 'SALES_WRITE',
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
  'dang-hieu-luc': 'staff',
  /* Huỷ trước phát hành: trưởng nhóm. Huỷ sau phát hành là hoá đơn đã ghi,
     cần Giám đốc và một bút toán đảo — chưa làm. */
  'da-huy': 'leader',
  'tam-dung': 'manager',
};

/** Năm bước hiển thị trên thanh tiến trình. Nhiều trạng thái gộp về một bước:
    phát hành và ký là hai lần bấm nhưng với người dùng là một chặng giấy tờ. */
export const BUOC_HOP_DONG: { khoa: string; trangThai: readonly TrangThaiHopDong[] }[] = [
  { khoa: 'hopDong.buoc.baoGia', trangThai: ['bao-gia'] },
  { khoa: 'hopDong.buoc.thuTien', trangThai: ['cho-thu-tien'] },
  { khoa: 'hopDong.buoc.xacMinh', trangThai: ['cho-xac-minh'] },
  { khoa: 'hopDong.buoc.phatHanhKy', trangThai: ['da-phat-hanh', 'da-ky'] },
  /* Năm bước theo §16.1 của thiết kế: Báo giá → Thu tiền → Xác minh → Kích hoạt → Hoàn tất.
     `cho-kich-hoat` tách thành bước riêng chứ không gộp vào bước cuối nữa: khi nó xuất hiện,
     người dùng cần thấy rõ việc còn lại nằm ở KÍCH HOẠT, không phải ở hợp đồng. */
  { khoa: 'hopDong.buoc.kichHoat', trangThai: ['cho-kich-hoat'] },
  { khoa: 'hopDong.buoc.hieuLuc', trangThai: ['dang-hieu-luc'] },
];

// Tiền

/** Thành tiền một dòng. Đơn giá đã là số nguyên đồng nên không làm tròn ở
    đây. */
export function thanhTienDong(dong: Pick<DongHopDong, 'donGia' | 'soLuong'>): Vnd {
  return dong.donGia * dong.soLuong;
}

export interface TongHopDong {
  tamTinh: Vnd;
  giam: Vnd;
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
  const tong = dong.reduce((t, d) => t + thanhTienDong(d), 0);
  return { tamTinh, giam: Math.max(0, tamTinh - tong), tong };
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

// Giá sàn

/**
 * Các dòng bán dưới giá sàn.
 *
 * `donGia` ĐÃ là giá bán cuối của dòng — khuyến mãi cấp hợp đồng đã được backend phân bổ vào
 * đó. So thẳng với giá sàn là đủ, và là đúng.
 *
 * Bản cũ truyền `donGia` vào chỗ tham số `giaNiemYet` của `viPhamGiaSan()` rồi để hàm đó giảm
 * tiếp một lần nữa. Với HD-00022 (donGia 16 triệu, sàn 14 triệu, KM20) nó tính ra 12,8 triệu
 * và báo vi phạm — trong khi câu cảnh báo lại in ra "16 triệu < sàn 14 triệu", một câu tự mâu
 * thuẫn. Cùng gốc với lỗi cộng tiền hai lần ở `tinhTongHopDong`.
 */
export function dongViPhamGiaSan(dong: readonly DongHopDong[]): DongHopDong[] {
  return dong.filter((d) => d.donGia < d.giaSan);
}

/**
 * Như trên, nhưng cho DÒNG ĐANG SOẠN trong form — nơi `donGia` là giá sales vừa nhập và
 * khuyến mãi cấp hợp đồng CHƯA được áp.
 *
 * Hai hàm chứ không một, vì `donGia` mang hai nghĩa khác nhau ở hai nơi:
 *
 *   · từ API  → giá bán cuối, khuyến mãi đã nằm trong đó   → `dongViPhamGiaSan`
 *   · trong form → giá trước khuyến mãi toàn hợp đồng      → hàm này
 *
 * Gộp chúng lại chính là cái bẫy đã sinh ra cảnh báo "16 triệu < sàn 14 triệu". Giảm 20% trên
 * một dòng đã sát sàn là đủ để thủng, nên lúc soạn vẫn phải xét khuyến mãi.
 */
export function dongViPhamGiaSanKhiSoan(
  dong: readonly DongHopDong[],
  khuyenMai?: KhuyenMaiApDung,
): DongHopDong[] {
  return dong.filter((d) => {
    if (d.donGia < d.giaSan) return true;
    if (!khuyenMai || khuyenMai.giaTri <= 0) return false;
    return viPhamGiaSan({ giaNiemYet: d.donGia, giaSan: d.giaSan }, khuyenMai);
  });
}

function lyDoGiaSan(pham: DongHopDong[]): LyDoChan | null {
  if (pham.length === 0) return null;
  return {
    khoa: 'hopDong.chan.duoiGiaSan',
    thamSo: { so: pham.length },
    dongViPham: pham,
  };
}

/**
 * Cảnh báo phá giá sàn trên hợp đồng ĐÃ LƯU (dữ liệu từ API).
 *
 * `donGia` ở đây đã là giá bán cuối, nên so thẳng với giá sàn. Trả lý do (khoá + tham số +
 * danh sách dòng vi phạm) chứ không trả câu dựng sẵn; ghép ra chữ bằng lyDoThanhChu().
 *
 * <p>HẬU TỐ LÀ CÓ CHỦ Ý. Cặp hàm này đi liền với cặp `dongViPhamGiaSan` /
 * `dongViPhamGiaSanKhiSoan`: tên KHÔNG hậu tố luôn là bản dùng cho dữ liệu từ API, tên CÓ hậu
 * tố `KhiSoan` là bản dùng trong form. Lần sửa trước tôi tách ở tầng dưới nhưng để tầng này
 * giữ nguyên tên cũ mà gọi vào bản form, nên luồng chuyển trạng thái vẫn áp khuyến mãi thêm
 * lần nữa và chi tiết HD-00022 báo "16.000.000 < sàn 14.000.000" — một câu tự mâu thuẫn, vì
 * 16 triệu vốn lớn hơn sàn 14 triệu.
 */
export function canhBaoGiaSan(dong: readonly DongHopDong[]): LyDoChan | null {
  return lyDoGiaSan(dongViPhamGiaSan(dong));
}

/**
 * Như trên, nhưng cho DÒNG ĐANG SOẠN trong form — `donGia` chưa áp khuyến mãi toàn hợp đồng,
 * nên phải xét thêm nó: giảm 20% trên một dòng đã sát sàn là đủ để thủng.
 */
export function canhBaoGiaSanKhiSoan(
  dong: readonly DongHopDong[],
  khuyenMai?: KhuyenMaiApDung,
): LyDoChan | null {
  return lyDoGiaSan(dongViPhamGiaSanKhiSoan(dong, khuyenMai));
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
  return BUOC_HOP_DONG.findIndex((b) => b.trangThai.includes(trangThai));
}

type HopDongDeKiem = Pick<HopDong, 'trangThai' | 'dong' | 'nguoiLapId'> & {
  thanhToan: readonly ThanhToanHopDong[];
  khuyenMai?: KhuyenMaiApDung;
  ngayBatDau?: string;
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

  if (maQuyen && coDuLieuQuyen) {
    if (!coQuyenTaiClb(actor, maQuyen, hd.locationId)) {
      return { khoa: 'hopDong.chan.thieuQuyen', thamSo: { quyen: maQuyen } };
    }
  } else {
    const canRole = QUYEN_CHUYEN[den];
    if (rankOf(actor.role) < ROLE_RANK[canRole]) {
      return { khoa: 'hopDong.chan.canVaiTro', thamSo: { vaiTro: ROLE_KHOA[canRole] } };
    }
  }

  if (den === 'cho-thu-tien') {
    if (hd.dong.length === 0) return { khoa: 'hopDong.chan.chuaCoSanPham' };
    if (hd.dong.some((d) => d.soLuong < 1)) return { khoa: 'hopDong.chan.soLuongNhoHon1' };
    if (tinhTongHopDong(hd.dong).tong <= 0) {
      return { khoa: 'hopDong.chan.tongPhaiLonHon0' };
    }
    /* Chặn tại đây thay vì lúc phát hành: sửa báo giá còn dễ, sửa hợp đồng
       đã thu tiền thì phải hoàn tiền. */
    /* `hd.dong` đến từ API: donGia đã là giá bán cuối, KHÔNG áp khuyến mãi lần nữa. */
    const canhBao = canhBaoGiaSan(hd.dong);
    if (canhBao) return canhBao;
  }

  /* Chưa thu đủ thì không đi tiếp, chặn ở cả hai cửa. */
  if ((den === 'cho-xac-minh' || den === 'da-phat-hanh') && !daThuDu(hd)) {
    return { khoa: 'hopDong.chan.chuaThuDu', thamSo: { soTien: money(conPhaiThu(hd)) } };
  }

  /* Tách nhiệm. Kiểm sau cấp bậc để câu thông báo nói đúng nguyên nhân. */
  /* actor.id là số (hợp đồng /auth/* cũ), nguoiLapId là chuỗi thập phân theo
     convention ID bigint của module hội viên. So sánh phải đi qua String(),
     nếu không điều kiện luôn sai và người lập tự phát hành được. */
  if (den === 'da-phat-hanh' && String(actor.id) === hd.nguoiLapId) {
    return { khoa: 'hopDong.chan.tuXacMinh' };
  }

  /* Hiệu lực SINH RA lúc hoàn tất (gói kích hoạt cùng lúc, ngày bắt đầu = ngày hoàn tất), nên
     không đòi ngày bắt đầu trước khi hoàn tất. Bản cũ đòi `ngayBatDau` — trường mà backend chưa
     từng trả — nên nút Hoàn tất bị khoá vĩnh viễn với mọi hợp đồng dừng ở "Đã ký". Điều kiện
     thật là đã thu đủ; backend kiểm lại. */
  if (den === 'dang-hieu-luc' && !daThuDu(hd)) {
    return { khoa: 'hopDong.chan.chuaThuDu', thamSo: { soTien: money(conPhaiThu(hd)) } };
  }

  return null;
}

/** Vì sao chưa ghi được phiếu thu — null nghĩa là thu được. Thu thừa, trả góp
    và công nợ chưa làm, hiện chỉ cho thu đúng phần còn lại hoặc ít hơn. */
export function viSaoKhongThuDuoc(hd: HopDongDeKiem, soTien: number): LyDoChan | null {
  if (hd.trangThai !== 'cho-thu-tien') return { khoa: 'hopDong.chanThu.saiBuoc' };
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
  if (hd.trangThai !== 'dang-hieu-luc') return hd.trangThai;
  if (hd.ngayKetThuc && toIsoDate(homNay) > hd.ngayKetThuc) return 'het-han';
  return 'dang-hieu-luc';
}

/** Hợp đồng còn sửa được nội dung không. Sau khi chốt bán là chứng từ, chỉ đi
    theo máy trạng thái. */
export function suaDuocNoiDung(hd: Pick<HopDong, 'trangThai'>): boolean {
  return hd.trangThai === 'bao-gia';
}

