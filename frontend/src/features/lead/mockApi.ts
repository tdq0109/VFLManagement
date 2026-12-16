import { ApiError } from '@/lib/api/errors';
import type { Paged } from '@/lib/api/types';
import { normalize } from '@/lib/format/text';
import type { LeadApi } from './api';
import {
  chuanHoaSdt,
  chuyenDuoc,
  dangMo,
  laSau,
  khopLocNhanh,
  loiLienHe,
  loiSdt,
  STAGES,
  thuocBuoc,
  LOC_NHANH,
  SALE_CHUA_GIAO,
} from './flow';
import { DANH_MUC, LOCATION_TEN, rutGonHopDong, taoKhoMau, type KhoMau } from './mockData';
import type {
  KhachHang,
  LeadChiTiet,
  LeadListParams,
  LeadStage,
  LeadTomTat,
  LocNhanh,
  PheuLead,
  SuKienLead,
} from './types';

/* Bộ giả lập API Lead chạy trong trình duyệt, cùng hợp đồng với .NET.

   Giữ đúng những gì DB sẽ chặn — để màn được thử với lỗi thật chứ không chỉ
   đường vui:
   - ck_customers_has_contact, ux_customers_tenant_phone / facebook_psid
   - ux_leads_one_open_per_customer
   - ck_leads_stage + luật chuyển bước (flow.ts)
   - ck_leads_won_has_order, ck_leads_lost_has_reason, ck_leads_closed_at
   - hợp đồng khác chi nhánh không gắn được vào lead

   Dữ liệu sống trong bộ nhớ của tab: tải lại trang là về dữ liệu mẫu. */

let kho: KhoMau | null = null;
function db(): KhoMau {
  if (!kho) kho = taoKhoMau(new Date());
  return kho;
}

let nguoiDung = 'Bạn';
/** Tên hiện trên dòng thời gian cho thao tác của người đang đăng nhập. */
export function ganNguoiDungMock(ten: string): void {
  nguoiDung = ten;
}

const TRE_MS = 220;
function tre<T>(fn: () => T): Promise<T> {
  return new Promise((resolve, reject) => {
    setTimeout(() => {
      try {
        resolve(structuredClone(fn()));
      } catch (e) {
        reject(e);
      }
    }, TRE_MS);
  });
}

function loi(status: number, title: string, errors?: Record<string, string[]>): never {
  throw new ApiError(status, { title, status, errors });
}

function id(tienTo: string): string {
  const d = db();
  d.seq += 1;
  return `${tienTo}-${d.seq}`;
}

function bayGio(): string {
  return new Date().toISOString();
}

function timLead(leadId: string): LeadChiTiet {
  const l = db().leads.find((x) => x.id === leadId);
  if (!l) loi(404, 'Không tìm thấy lead.');
  return l;
}

function tomTat(l: LeadChiTiet): LeadTomTat {
  const rest: LeadTomTat & { suKien?: unknown } = { ...l };
  delete rest.suKien;
  return rest;
}

function themSuKien(l: LeadChiTiet, e: Omit<SuKienLead, 'id' | 'luc' | 'nguoiThucHien'> & { luc?: string }): void {
  l.suKien.push({ id: id('ev'), luc: e.luc ?? bayGio(), nguoiThucHien: nguoiDung, ...e });
}

/** Đổi stage + ghi lead_stage_history trong cùng một "transaction". */
function doiStage(l: LeadChiTiet, den: LeadStage, lyDo?: string): void {
  if (l.stage === den) return;
  if (!chuyenDuoc(l.stage, den)) {
    loi(409, `Không chuyển được từ "${l.stage}" sang "${den}".`);
  }
  themSuKien(l, { loai: 'stage', tuStage: l.stage, denStage: den, noiDung: lyDo });
  l.stage = den;
  const now = bayGio();
  l.capNhatLuc = now;
  if (den === 'won' || den === 'lost') {
    l.dongLuc = now;
    l.henChamSocLuc = undefined;
  }
}

function yeuCauDangMo(l: LeadChiTiet): void {
  if (!dangMo(l.stage)) loi(409, 'Lead đã đóng, không thao tác được nữa.');
}

function capKhachVaoLead(k: KhachHang): void {
  for (const l of db().leads) {
    if (l.khachHang.id === k.id) l.khachHang = { ...k };
  }
}

function kiemTraTrungKhach(sdt: string | undefined, psid: string | undefined, boQuaId?: string): void {
  const d = db();
  if (sdt) {
    const trung = d.khach.find((k) => k.soDienThoai === sdt && k.id !== boQuaId);
    if (trung) {
      loi(409, 'Số điện thoại đã thuộc khách khác.', {
        soDienThoai: [`Số này đã thuộc khách ${trung.maKhach} · ${trung.hoTen}.`],
      });
    }
  }
  if (psid) {
    const trung = d.khach.find((k) => k.facebookPsid === psid && k.id !== boQuaId);
    if (trung) {
      loi(409, 'Facebook đã thuộc khách khác.', {
        facebookPsid: [`PSID này đã thuộc khách ${trung.maKhach} · ${trung.hoTen}.`],
      });
    }
  }
}

function locDanhSach(p: Omit<LeadListParams, 'page' | 'pageSize'>): LeadChiTiet[] {
  const q = p.search ? normalize(p.search) : '';
  const qSo = p.search ? p.search.replace(/\D/g, '') : '';
  return db().leads.filter((l) => {
    if (p.locationId && l.locationId !== p.locationId) return false;
    if (p.maNguon && l.nguon?.ma !== p.maNguon) return false;
    if (p.saleId === SALE_CHUA_GIAO) {
      if (l.saleId) return false;
    } else if (p.saleId && l.saleId !== p.saleId) return false;
    if (q) {
      const k = l.khachHang;
      const trung =
        normalize(k.hoTen).includes(q) ||
        normalize(k.maKhach).includes(q) ||
        (qSo.length >= 3 && (k.soDienThoai ?? '').includes(qSo)) ||
        normalize(k.facebookUrl ?? '').includes(q);
      if (!trung) return false;
    }
    return true;
  });
}

/** Lý do từ chối cho các thao tác tài chính không được phép giả lập. */
const KHONG_GIA_LAP =
  'Thao tác hợp đồng/thu tiền không có dữ liệu mẫu — cần backend thật (xem src/lib/manHinh.ts).';

const THU_TU_STAGE = Object.fromEntries(STAGES.map((s, i) => [s, i])) as Record<LeadStage, number>;

/** Sự kiện chỉ đẩy tới giai đoạn phía sau (BR-41) — giống LeadCommandService.tienToi. */
function tienToi(l: LeadChiTiet, den: LeadStage): void {
  if (laSau(l.stage, den)) doiStage(l, den);
}

export const leadMockApi: LeadApi = {
  list: (p) =>
    tre((): Paged<LeadTomTat> => {
      const now = new Date();
      let ds = locDanhSach(p);
      if (p.buoc) ds = ds.filter((l) => thuocBuoc(l, p.buoc!));
      if (p.locNhanh) ds = ds.filter((l) => khopLocNhanh(l, p.locNhanh!, now));

      const sort = p.sort ?? '-capNhatLuc';
      ds = [...ds].sort((a, b) => {
        switch (sort) {
          case 'henChamSocLuc': {
            const ha = a.henChamSocLuc ? Date.parse(a.henChamSocLuc) : Infinity;
            const hb = b.henChamSocLuc ? Date.parse(b.henChamSocLuc) : Infinity;
            return ha - hb;
          }
          case 'stage':
            return THU_TU_STAGE[a.stage] - THU_TU_STAGE[b.stage];
          case '-taoLuc':
            return Date.parse(b.taoLuc) - Date.parse(a.taoLuc);
          default:
            return Date.parse(b.capNhatLuc) - Date.parse(a.capNhatLuc);
        }
      });

      const total = ds.length;
      const totalPages = Math.max(1, Math.ceil(total / p.pageSize));
      const start = (p.page - 1) * p.pageSize;
      return {
        items: ds.slice(start, start + p.pageSize).map(tomTat),
        page: p.page,
        pageSize: p.pageSize,
        total,
        totalPages,
      };
    }),

  pheu: (p) =>
    tre((): PheuLead => {
      const now = new Date();
      const ds = locDanhSach(p);
      const theoStage = Object.fromEntries(STAGES.map((s) => [s, 0])) as Record<LeadStage, number>;
      const nguon = new Map<string, { ma: string; ten: string; soLuong: number }>();
      const locNhanh = Object.fromEntries(LOC_NHANH.map((k) => [k, 0])) as Record<LocNhanh, number>;
      let daVeMbs = 0;
      for (const l of ds) {
        theoStage[l.stage] += 1;
        if (l.stage === 'won' && l.laHoiVien) daVeMbs += 1;
        if (l.nguon) {
          const cu = nguon.get(l.nguon.ma) ?? { ma: l.nguon.ma, ten: l.nguon.ten, soLuong: 0 };
          cu.soLuong += 1;
          nguon.set(l.nguon.ma, cu);
        }
        for (const k of LOC_NHANH) if (khopLocNhanh(l, k, now)) locNhanh[k] += 1;
      }
      return {
        theoStage,
        daVeMbs,
        theoNguon: [...nguon.values()].sort((a, b) => b.soLuong - a.soLuong),
        locNhanh,
      };
    }),

  danhMuc: (locationId) =>
    tre(() => ({
      ...DANH_MUC,
      sale: DANH_MUC.sale.filter((s) => !locationId || s.locationId === locationId),
      hlv: DANH_MUC.hlv.filter((s) => !locationId || s.locationId === locationId),
    })),

  timKhach: (q) =>
    tre(() => {
      const d = db();
      const sdt = q.soDienThoai ? chuanHoaSdt(q.soDienThoai) : '';
      const k = d.khach.find(
        (x) =>
          (sdt && x.soDienThoai === sdt) ||
          (q.facebookPsid && x.facebookPsid === q.facebookPsid.trim()),
      );
      if (!k) return null;
      const mo = d.leads.find((l) => l.khachHang.id === k.id && dangMo(l.stage));
      return {
        khachHang: k,
        leadDangMo: mo ? { id: mo.id, stage: mo.stage, locationTen: mo.locationTen } : undefined,
      };
    }),

  detail: (leadId) => tre(() => timLead(leadId)),

  hopDongChoChot: (leadId) =>
    tre(() => {
      const l = timLead(leadId);
      return db()
        .hopDong.filter((h) => h.khachHangId === l.khachHang.id && (!h.leadId || h.leadId === l.id))
        .map(rutGonHopDong);
    }),

  create: (input) =>
    tre(() => {
      const d = db();
      const sdt = input.soDienThoai ? chuanHoaSdt(input.soDienThoai) : undefined;
      const psid = input.facebookPsid?.trim() || undefined;
      const fb = input.facebookUrl?.trim() || undefined;

      const errors: Record<string, string[]> = {};
      if (!input.hoTen.trim()) errors.hoTen = ['Nhập họ tên khách.'];
      const lienHe = loiLienHe(sdt, fb, psid);
      if (lienHe) errors.soDienThoai = ['Cần SĐT hoặc Facebook để liên hệ được.'];
      if (loiSdt(sdt)) errors.soDienThoai = ['SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.'];
      if (!input.nguonId) errors.nguonId = ['Chọn nguồn khách.'];
      if (!input.locationId) errors.locationId = ['Chọn CLB.'];
      if (Object.keys(errors).length) loi(400, 'Thông tin chưa hợp lệ.', errors);

      let khach: KhachHang;
      if (input.khachHangId) {
        const cu = d.khach.find((k) => k.id === input.khachHangId);
        if (!cu) loi(404, 'Không tìm thấy khách.');
        kiemTraTrungKhach(sdt, psid, cu.id);
        cu.soDienThoai = cu.soDienThoai ?? sdt;
        cu.facebookUrl = cu.facebookUrl ?? fb;
        cu.facebookPsid = cu.facebookPsid ?? psid;
        cu.coSo = Boolean(cu.soDienThoai);
        khach = cu;
      } else {
        kiemTraTrungKhach(sdt, psid);
        const soKhach = d.khach.length + 1;
        khach = {
          id: id('c'),
          maKhach: `HV${String(soKhach).padStart(4, '0')}`,
          hoTen: input.hoTen.trim(),
          soDienThoai: sdt,
          facebookUrl: fb,
          facebookPsid: psid,
          coSo: Boolean(sdt),
        };
        d.khach.push(khach);
      }

      const mo = d.leads.find((l) => l.khachHang.id === khach.id && dangMo(l.stage));
      if (mo) {
        loi(409, `Khách ${khach.maKhach} đang có lead mở (${mo.stage}) tại ${mo.locationTen}.`);
      }

      const nguon = DANH_MUC.nguon.find((n) => n.id === input.nguonId);
      const ct = DANH_MUC.nguonChiTiet.find((n) => n.id === input.nguonChiTietId);
      const dv = DANH_MUC.dichVu.find((x) => x.id === input.dichVuQuanTamId);
      const sale = DANH_MUC.sale.find((s) => s.id === input.saleId);
      const now = bayGio();
      const l: LeadChiTiet = {
        id: id('l'),
        khachHang: { ...khach },
        locationId: input.locationId,
        locationTen: input.locationId ? (LOCATION_TEN[input.locationId] ?? input.locationId) : null,
        stage: 'new',
        loaiCoHoi: input.khachHangId ? 'renewal' : 'new_sale',
        nguon,
        nguonChiTiet: ct,
        nhuCau: input.nhuCau?.trim() || undefined,
        dichVuQuanTamId: dv?.id,
        dichVuQuanTamTen: dv?.ten,
        laHoiVien: false,
        taoLuc: now,
        capNhatLuc: now,
        suKien: [],
      };
      themSuKien(l, { loai: 'stage', denStage: 'new', noiDung: nguon ? `Nguồn: ${nguon.ten}` : undefined });
      d.leads.unshift(l);

      if (sale) {
        l.saleId = sale.id;
        l.saleTen = sale.hoTen;
        themSuKien(l, { loai: 'phu-trach', moTaKhoa: 'lead.sk.giaoSale', moTaThamSo: { ten: sale.hoTen } });
      }
      if (input.walkIn) {
        l.luotDen = { id: id('cv'), denLuc: now, leTanTen: nguoiDung, saleTen: sale?.hoTen };
        themSuKien(l, { loai: 'den-clb', moTaKhoa: 'lead.sk.walkIn' });
      }
      if (sale) doiStage(l, 'assigned');
      if (input.walkIn) tienToi(l, 'visited');
      return l;
    }),

  capNhatHoSo: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      const d = db();
      const k = d.khach.find((x) => x.id === l.khachHang.id);
      if (!k) loi(404, 'Không tìm thấy khách.');
      const sdt = input.soDienThoai ? chuanHoaSdt(input.soDienThoai) : undefined;
      const fb = input.facebookUrl?.trim() || undefined;
      const errors: Record<string, string[]> = {};
      if (!input.hoTen.trim()) errors.hoTen = ['Nhập họ tên khách.'];
      if (loiSdt(sdt)) errors.soDienThoai = ['SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.'];
      else if (loiLienHe(sdt, fb, k.facebookPsid)) errors.soDienThoai = ['Cần SĐT hoặc Facebook để liên hệ được.'];
      if (Object.keys(errors).length) loi(400, 'Thông tin chưa hợp lệ.', errors);
      kiemTraTrungKhach(sdt, undefined, k.id);

      const coSoTruoc = k.coSo;
      k.hoTen = input.hoTen.trim();
      k.soDienThoai = sdt;
      k.facebookUrl = fb;
      if (input.diaChi !== undefined) k.diaChi = input.diaChi.trim() || undefined;
      k.coSo = Boolean(sdt);
      capKhachVaoLead(k);

      l.nhuCau = input.nhuCau?.trim() || undefined;
      const dv = DANH_MUC.dichVu.find((x) => x.id === input.dichVuQuanTamId);
      l.dichVuQuanTamId = dv?.id;
      l.dichVuQuanTamTen = dv?.ten;
      if (input.nguonId) l.nguon = DANH_MUC.nguon.find((n) => n.id === input.nguonId);
      l.nguonChiTiet = DANH_MUC.nguonChiTiet.find((n) => n.id === input.nguonChiTietId);
      l.capNhatLuc = bayGio();
      themSuKien(l, {
        loai: 'ho-so',
        moTaKhoa: !coSoTruoc && k.coSo ? 'lead.sk.boSungSo' : 'lead.sk.suaHoSo',
      });
      return l;
    }),

  giaoSale: (input) =>
    tre(() => {
      const sale = DANH_MUC.sale.find((s) => s.id === input.saleId);
      if (!sale) loi(400, 'Chọn sale.', { saleId: ['Chọn sale.'] });
      if (!input.leadIds.length) loi(400, 'Chưa chọn lead nào.');
      for (const leadId of input.leadIds) {
        const l = timLead(leadId);
        if (!dangMo(l.stage)) continue;
        if (l.saleId === sale.id) continue;
        l.saleId = sale.id;
        l.saleTen = sale.hoTen;
        themSuKien(l, {
          loai: 'phu-trach',
          moTaKhoa: 'lead.sk.giaoSale',
          moTaThamSo: { ten: sale.hoTen },
          noiDung: input.lyDo.trim() || undefined,
        });
        if (l.stage === 'new') doiStage(l, 'assigned');
        l.capNhatLuc = bayGio();
      }
    }),

  ghiHoatDong: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      if (!input.ghiChu.trim()) loi(400, 'Nhập nội dung.', { ghiChu: ['Nhập nội dung trao đổi.'] });
      const now = bayGio();
      themSuKien(l, {
        loai: 'hoat-dong',
        loaiHoatDong: input.loai,
        ketQua: input.ketQua,
        noiDung: input.ghiChu.trim(),
      });
      if (input.loai !== 'note') {
        l.hoatDongGanNhat = { loai: input.loai, luc: now, ketQua: input.ketQua };
      }
      if (input.henLaiLuc) l.henChamSocLuc = input.henLaiLuc;
      if (input.ketQua === 'wrong_number') {
        l.henChamSocLuc = undefined;
      }
      /* Sale đã liên hệ thì lead không còn là "Lead mới". */
      if (input.loai !== 'note' && laSau(l.stage, 'contacted')) {
        if (!l.saleId) {
          const s = DANH_MUC.sale.find((x) => x.hoTen === nguoiDung) ?? DANH_MUC.sale.find((x) => x.locationId === l.locationId);
          if (s) {
            l.saleId = s.id;
            l.saleTen = s.hoTen;
          }
        }
        doiStage(l, 'contacted');
      }
      l.capNhatLuc = now;
      return l;
    }),

  datLichHen: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      const nv = DANH_MUC.sale.find((s) => s.id === input.nhanVienId);
      const errors: Record<string, string[]> = {};
      if (!input.batDau) errors.batDau = ['Chọn giờ hẹn.'];
      else if (Date.parse(input.batDau) < Date.now() - 5 * 60_000) errors.batDau = ['Giờ hẹn đã qua.'];
      if (!nv) errors.nhanVienId = ['Chọn nhân viên tư vấn.'];
      if (Object.keys(errors).length) loi(400, 'Lịch hẹn chưa hợp lệ.', errors);
      const batDau = new Date(input.batDau);
      l.lichHen = {
        id: id('ap'),
        batDau: batDau.toISOString(),
        ketThuc: new Date(batDau.getTime() + input.thoiLuongPhut * 60_000).toISOString(),
        nhanVienId: nv!.id,
        nhanVienTen: nv!.hoTen,
        trangThai: 'scheduled',
        ghiChu: input.ghiChu?.trim() || undefined,
      };
      l.henChamSocLuc = l.lichHen.batDau;
      if (!l.saleId) {
        l.saleId = nv!.id;
        l.saleTen = nv!.hoTen;
      }
      themSuKien(l, { loai: 'lich-hen', moTaKhoa: 'lead.sk.datHen', moTaThamSo: { luc: l.lichHen.batDau }, noiDung: l.lichHen.ghiChu });
      tienToi(l, 'appointment');
      return l;
    }),

  capNhatLichHen: (leadId, lichHenId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      if (!l.lichHen || l.lichHen.id !== lichHenId) loi(404, 'Không tìm thấy lịch hẹn.');
      const h = l.lichHen;
      if (input.ketQua === 'reschedule') {
        if (!input.batDauMoi) loi(400, 'Chọn giờ mới.', { batDauMoi: ['Chọn giờ mới.'] });
        const moi = new Date(input.batDauMoi);
        const dai = Date.parse(h.ketThuc) - Date.parse(h.batDau);
        h.batDau = moi.toISOString();
        h.ketThuc = new Date(moi.getTime() + dai).toISOString();
        h.trangThai = 'scheduled';
        l.henChamSocLuc = h.batDau;
        themSuKien(l, { loai: 'lich-hen', moTaKhoa: 'lead.sk.doiHen', moTaThamSo: { luc: h.batDau }, noiDung: input.ghiChu });
        l.capNhatLuc = bayGio();
        return l;
      }
      h.trangThai = input.ketQua;
      themSuKien(l, {
        loai: 'lich-hen',
        moTaKhoa: input.ketQua === 'no_show' ? 'lead.sk.vangHen' : 'lead.sk.huyHen',
        noiDung: input.ghiChu,
      });
      /* Hẹn không thành thì quay về chăm sóc; giữ lịch cũ làm lịch sử. */
      if (l.stage === 'appointment') doiStage(l, 'contacted', input.ghiChu);
      l.henChamSocLuc = new Date(Date.now() + 24 * 3600_000).toISOString();
      return l;
    }),

  ghiNhanDen: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      const sale = DANH_MUC.sale.find((s) => s.id === input.saleId);
      const pt = DANH_MUC.hlv.find((s) => s.id === input.ptId);
      l.luotDen = {
        id: id('cv'),
        denLuc: input.denLuc || bayGio(),
        leTanTen: nguoiDung,
        saleTen: sale?.hoTen ?? l.saleTen,
        ptTen: pt?.hoTen,
        ketQua: input.ghiChu?.trim() || undefined,
      };
      const theoHen = l.lichHen?.trangThai === 'scheduled';
      if (l.lichHen && theoHen) l.lichHen.trangThai = 'arrived';
      if (sale && !l.saleId) {
        l.saleId = sale.id;
        l.saleTen = sale.hoTen;
      }
      themSuKien(l, {
        loai: 'den-clb',
        moTaKhoa: theoHen ? 'lead.sk.denTheoHen' : 'lead.sk.walkIn',
        noiDung: l.luotDen.ketQua,
      });
      tienToi(l, 'visited');
      l.henChamSocLuc = new Date(Date.now() + 24 * 3600_000).toISOString();
      return l;
    }),

  datTapThu: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      if (!input.batDau) loi(400, 'Chọn giờ tập thử.', { batDau: ['Chọn giờ tập thử.'] });
      if (input.loai === 'pt' && !input.hlvId) loi(400, 'Buổi PT cần HLV.', { hlvId: ['Chọn HLV cho buổi PT.'] });
      const hlv = DANH_MUC.hlv.find((h) => h.id === input.hlvId);
      const d = db();
      d.seq += 1;
      l.tapThu = {
        id: id('tr'),
        maTapThu: `TRY-${String(d.seq).padStart(4, '0')}`,
        loai: input.loai,
        batDau: new Date(input.batDau).toISOString(),
        hlvId: hlv?.id,
        hlvTen: hlv?.hoTen,
        trangThai: 'booked',
      };
      l.henChamSocLuc = l.tapThu.batDau;
      themSuKien(l, { loai: 'tap-thu', moTaKhoa: 'lead.sk.datTapThu', moTaThamSo: { ma: l.tapThu.maTapThu } });
      tienToi(l, 'trial');
      return l;
    }),

  ketQuaTapThu: (leadId, tapThuId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      if (!l.tapThu || l.tapThu.id !== tapThuId) loi(404, 'Không tìm thấy buổi tập thử.');
      l.tapThu.trangThai = input.trangThai;
      l.tapThu.ketQua = input.trangThai === 'completed' ? input.ketQua : undefined;
      themSuKien(l, {
        loai: 'tap-thu',
        moTaKhoa: input.trangThai === 'completed' ? 'lead.sk.ketQuaTapThu' : 'lead.sk.vangTapThu',
      });
      l.henChamSocLuc = new Date(Date.now() + 4 * 3600_000).toISOString();
      l.capNhatLuc = bayGio();
      return l;
    }),

  chotDangKy: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      const d = db();
      const h = d.hopDong.find((x) => x.id === input.hopDongId);
      if (!h || h.khachHangId !== l.khachHang.id) {
        loi(400, 'Hợp đồng không thuộc khách này.', { hopDongId: ['Hợp đồng không thuộc khách này.'] });
      }
      if (h.leadId && h.leadId !== l.id) loi(409, 'Hợp đồng đã gắn với lead khác.');
      if (h.locationId !== l.locationId) {
        loi(409, `Hợp đồng ${h.maHopDong} thuộc ${LOCATION_TEN[h.locationId] ?? h.locationId}, lead ở ${l.locationTen}.`);
      }
      if (h.daThu <= 0 || !h.phieuThuId) loi(409, 'Hợp đồng chưa có phiếu thu.');

      h.leadId = l.id;
      l.hopDong = rutGonHopDong(h);
      l.wonLuc = bayGio();
      themSuKien(l, { loai: 'hop-dong', moTaKhoa: 'lead.sk.ganHopDong', moTaThamSo: { ma: h.maHopDong, phieu: h.maPhieuThu ?? '' } });
      doiStage(l, 'won');

      /* App tự đổ về MBS ngay sau khi won (không dùng trigger DB). */
      const ma = d.hoiVien[l.khachHang.id] ?? l.khachHang.maKhach;
      d.hoiVien[l.khachHang.id] = ma;
      l.laHoiVien = true;
      l.maHoiVien = ma;
      themSuKien(l, { loai: 'hoi-vien', moTaKhoa: 'lead.sk.daVeMbs', moTaThamSo: { ma } });
      return l;
    }),

  quayLai: () => tre(() => loi(409, 'Going back a step is not available with sample data.')),

  chuyenGiaiDoan: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      if (input.giaiDoan === 'won') loi(409, 'Thành công chỉ do hệ thống đặt khi khoản thu đầu tiên được xác nhận.');
      if (!laSau(l.stage, input.giaiDoan)) loi(409, 'Chỉ chuyển được tới giai đoạn phía sau.');
      if (input.giaTriDuKien !== undefined) l.giaTriDuKien = input.giaTriDuKien || null;
      if (input.ngayDuKienChot) l.ngayDuKienChot = input.ngayDuKienChot;
      doiStage(l, input.giaiDoan, input.lyDo);
      return l;
    }),

  dongLead: (leadId, input) =>
    tre(() => {
      const l = timLead(leadId);
      yeuCauDangMo(l);
      if (!input.lyDo.trim()) loi(400, 'Cần lý do.', { lyDo: ['Chọn hoặc nhập lý do không đăng ký.'] });
      l.lyDoKhongDangKy = input.lyDo.trim();
      if (l.lichHen?.trangThai === 'scheduled') l.lichHen.trangThai = 'cancelled';
      if (l.tapThu?.trangThai === 'booked') l.tapThu.trangThai = 'cancelled';
      doiStage(l, 'lost', l.lyDoKhongDangKy);
      return l;
    }),

  doVeMbs: (leadId) =>
    tre(() => {
      const l = timLead(leadId);
      if (l.stage !== 'won') loi(409, 'Chỉ lead đã chốt mới đổ về MBS.');
      if (l.laHoiVien) return l;
      const d = db();
      const ma = d.hoiVien[l.khachHang.id] ?? l.khachHang.maKhach;
      d.hoiVien[l.khachHang.id] = ma;
      l.laHoiVien = true;
      l.maHoiVien = ma;
      l.capNhatLuc = bayGio();
      themSuKien(l, { loai: 'hoi-vien', moTaKhoa: 'lead.sk.daVeMbs', moTaThamSo: { ma } });
      return l;
    }),

  moCoHoiMoi: (leadId) =>
    tre(() => {
      const cu = timLead(leadId);
      const d = db();
      if (dangMo(cu.stage)) loi(409, 'Lead này vẫn đang mở.');
      const mo = d.leads.find((l) => l.khachHang.id === cu.khachHang.id && dangMo(l.stage));
      if (mo) loi(409, `Khách đã có lead mở tại ${mo.locationTen}.`);
      const now = bayGio();
      const l: LeadChiTiet = {
        ...structuredClone(cu),
        id: id('l'),
        stage: 'new',
        loaiCoHoi: cu.stage === 'won' ? 'renewal' : 'new_sale',
        lichHen: undefined,
        luotDen: undefined,
        tapThu: undefined,
        hopDong: undefined,
        wonLuc: undefined,
        lyDoKhongDangKy: undefined,
        dongLuc: undefined,
        henChamSocLuc: undefined,
        hoatDongGanNhat: undefined,
        taoLuc: now,
        capNhatLuc: now,
        suKien: [],
      };
      themSuKien(l, { loai: 'stage', denStage: 'new', moTaKhoa: 'lead.sk.coHoiMoi', moTaThamSo: { id: cu.id } });
      if (l.saleId) doiStage(l, 'assigned');
      d.leads.unshift(l);
      return l;
    }),

  /* ─────────────────────────────────────────────────────────────────────────
     Lập hợp đồng và thu tiền từ Lead KHÔNG có bản giả lập — cố ý.

     Ba thao tác dưới đây tính tiền, áp khuyến mãi, kiểm trần giảm 30%, ghi
     phiếu thu và cấp gói. Một bản mô phỏng ở trình duyệt sẽ cho ra những con số
     trông như thật mà không đi qua một luật nào của backend, và ca nghiệm thu
     chạy trên đó là ca nghiệm thu vô nghĩa. Backend là nguồn duy nhất.

     Chúng ném lỗi rõ ràng thay vì trả dữ liệu bịa: màn hiện lỗi, người dùng
     biết phải chạy backend thật.
     ───────────────────────────────────────────────────────────────────────── */

  sanPhamBanDuoc: () => Promise.reject(new Error(KHONG_GIA_LAP)),
  lapHopDong: () => Promise.reject(new Error(KHONG_GIA_LAP)),
  thuTienHopDong: () => Promise.reject(new Error(KHONG_GIA_LAP)),
};
