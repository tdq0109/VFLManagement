import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  ChuyenTrangThaiInput,
  HopDong,
  HopDongInput,
  HopDongListParams,
  KyTraGopNhap,
  OnlinePayment,
  OnlinePaymentStatus,
  OnlineProvider,
  PhuLucHopDong,
  TaiLieuHopDong,
  ThanhToanInput,
  LeadDangMoCuaKhach,
  SuggestedSeller,
} from './types';
import type { KetQuaXacNhanThanhToan, PreviewGia, PreviewGiaInput } from './giaHopDong';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Hợp đồng. Cố ý chưa có endpoint
   sửa hay huỷ phiếu thu đã ghi, huỷ hoá đơn đã phát hành hay trả góp — những
   việc đó phải làm bằng bút toán đảo. */

/* Màn Hợp đồng nói chuyện với root /v1/contracts, không phải /v1/orders.

   Một hợp đồng CÓ một đơn hàng; nó không LÀ một đơn hàng. /v1/orders là API đơn hàng cấp
   thấp (POS cũng dùng), còn tiến trình hợp đồng — chốt bán, phát hành, ký, hoàn tất — sống ở
   /v1/contracts theo TK03.

   Trước đây màn này gọi /v1/orders cho cả sáu thao tác, và ba trong số đó (PUT, /transition,
   /thanh-toan) chưa từng tồn tại ở backend. */
const BASE = '/v1/contracts';

/* Xem trước giá KHÔNG nằm dưới /v1/orders: nó không tạo đơn, không giữ chỗ, và màn lập hợp
   đồng cần thấy tiền ngay khi vừa chọn gói đầu tiên — trước khi có đơn nào tồn tại.
   Đối chiếu: crm ContractPricingController @RequestMapping("/api/v1/contracts"). */
const BASE_GIA = BASE;


/**
 * `HopDongInput` (hình dạng form) → `CreateOrderRequest` (hình dạng backend).
 *
 * Giữ ở đây, cạnh nơi gọi API, chứ không rải trong component: đây là chỗ duy nhất biết
 * backend mong đợi gì.
 */
/**
 * `yyyy-MM-dd` → mốc ISO đầu ngày theo múi giờ trình duyệt.
 *
 * Không ghép `'T00:00:00Z'`: đó là đầu ngày theo UTC, tức 07:00 sáng giờ Việt Nam của cùng
 * ngày — hoặc, với các múi giờ âm, ngày HÔM TRƯỚC. Người bán chọn ngày trên lịch của họ và phải
 * nhận lại đúng ngày đó.
 */
function dauNgay(ngay: string): string {
  const [nam, thang, ngayTrongThang] = ngay.split('-').map(Number);
  if (!nam || !thang || !ngayTrongThang) {
    throw new Error(`Ngày bắt đầu '${ngay}' không hợp lệ.`);
  }
  return new Date(nam, thang - 1, ngayTrongThang, 0, 0, 0, 0).toISOString();
}

function sangDonHang(input: HopDongInput): Record<string, unknown> {
  const moi = input.khachMoi;
  if (!input.customerId && !moi) {
    throw new Error(
      'Thiếu customerId của hội viên. Hợp đồng gắn vào khách hàng, không gắn vào hồ sơ hội viên.',
    );
  }
  return {
    branchId: Number(input.locationId),
    /* Khách mới: KHÔNG gửi customerId — backend tạo khách + lead trong cùng transaction với
       hợp đồng rồi tự điền. */
    ...(moi
      ? {
          newCustomer: {
            fullName: moi.hoTen,
            phone: moi.soDienThoai,
            email: moi.email || undefined,
            gender: moi.gioiTinh || undefined,
            dateOfBirth: moi.ngaySinh || undefined,
            address: moi.diaChi || undefined,
            cccd: moi.cccd || undefined,
            ngayCapCccd: moi.ngayCapCccd || undefined,
            guardianName: moi.giamHoHoTen || undefined,
            guardianRelation: moi.giamHoQuanHe || undefined,
            guardianPhone: moi.giamHoSdt || undefined,
            guardianIdNumber: moi.giamHoCccd || undefined,
            sourceId: moi.nguonId,
            sourceDetailId: moi.nguonChiTietId || undefined,
          },
        }
      : { customerId: Number(input.customerId) }),
    ...(input.leadId ? { leadId: Number(input.leadId) } : {}),
    channel: 'contract',
    /* Loại hợp đồng. Backend nhận new|renew|upgrade|extension và TỪ CHỐI giá trị lạ — gõ sai mà
       được lưu thành `new` là một hợp đồng sai loại không ai biết. */
    contractType: input.loaiHopDong ?? 'new',
    notes: input.ghiChu,
    items: input.dong.map((d) => {
      if (!d.phienBanId) {
        // Không đoán phiên bản giá: bán sai phiên bản là bán sai giá và sai quyền lợi.
        throw new Error(`Dòng "${d.ten}" chưa có phiên bản giá (phienBanId).`);
      }
      /* Giảm ở TỪNG DÒNG phải đi cùng payload.
      
         Bản cũ chỉ gửi productVersionId + quantity, nên hạ đơn giá trên form không bao giờ tới
         backend: backend tính lại theo giá niêm yết, ra một tổng khác với preview, và trả
         QUOTE_CHANGED. Hạ giá 20% xem trước đúng 8 triệu nhưng KHÔNG lưu được (kiểm thử
         24/09).
      
         Backend KHÔNG nhận đơn giá — `OrderItemRequest` chỉ có discountRate / discountAmount,
         và `unitPriceGross` luôn lấy từ giá niêm yết trong DB (ck_order_items_7). Nên chênh
         lệch được gửi dưới dạng SỐ TIỀN TUYỆT ĐỐI của cả dòng:
      
             discountAmount = (giaNiemYet − donGia) × soLuong
      
         Dùng số tuyệt đối chứ không dùng tỷ lệ: tỷ lệ phải làm tròn hai lần (ra tỷ lệ, rồi
         nhân lại) và chênh vài đồng so với con số người dùng vừa nhìn thấy — đủ để digest lệch
         và lệnh lưu bị từ chối.
      
         `giaNiemYet` ở đây là số FE đang giữ. Nếu nó đã cũ so với DB thì digest sẽ lệch và
         backend từ chối — đúng như thiết kế: thà không lưu còn hơn lưu một giá không ai nhìn
         thấy. */
      const chenh = Math.max(0, (d.giaNiemYet ?? 0) - (d.donGia ?? 0)) * d.soLuong;
      return {
        productVersionId: Number(d.phienBanId),
        quantity: d.soLuong,
        saleType: 'new',
        ...(d.soNguoiToiDa && d.soNguoiToiDa > 1
          ? {
              /* Người mua là chỗ ngồi đầu. Khách mới chưa có id: chỉ gửi người đi kèm, backend
                 thêm người mua vào đầu sau khi tạo khách. */
              participants: [
                ...(moi ? [] : [{ customerId: input.customerId }]),
                ...(d.nguoiThamGia ?? [])
                  .filter((n) => n.customerId !== input.customerId)
                  .map((n) =>
                    /* Người mới: gửi thông tin để backend tạo hồ sơ, KHÔNG gửi id tạm. */
                    n.moi
                      ? {
                          newCustomer: {
                            fullName: n.hoTen,
                            phone: n.soDienThoai || undefined,
                            dateOfBirth: n.moi.ngaySinh || undefined,
                            gender: n.moi.gioiTinh || undefined,
                          },
                          relationshipLabel: n.relationshipLabel,
                        }
                      : { customerId: n.customerId, relationshipLabel: n.relationshipLabel },
                  ),
              ],
            }
          : {}),
        ...(chenh > 0 ? { discountAmount: chenh } : {}),
        /* Bug log #12 — gifts typed by hand on the line; programme gifts are added by the backend. */
        ...(d.tangTayThang ? { bonusMonths: d.tangTayThang } : {}),
        ...(d.tangTayNgay ? { bonusDays: d.tangTayNgay } : {}),
        ...(d.tangTayBuoi ? { bonusSessions: d.tangTayBuoi } : {}),
        /* Ngày bắt đầu hiệu lực đi kèm TỪNG DÒNG, vì mỗi dòng sinh ra một gói và ngày bắt đầu
           là thuộc tính của gói (`order_items.requested_start_at`, V16).

           Form cho mỗi dòng một ô ngày (`d.ngayBatDau`); `input.ngayBatDau` chỉ còn là giá trị chung
           dự phòng cho bên gọi cũ.

           Trước đây ô này nhận giá trị rồi bỏ đi: không trường nào trong payload mang nó, nên
           gói luôn kích hoạt ngay hôm nay và trạng thái `scheduled` không thể đạt tới từ giao
           diện (F-02/F-04, kiểm thử UI 25/09).

           `ngayBatDau` là ngày (yyyy-MM-dd); backend nhận OffsetDateTime, nên gửi mốc đầu ngày
           theo múi giờ của trình duyệt — cùng múi giờ mà người bán vừa nhìn thấy trên lịch. */
        ...((d.ngayBatDau ?? input.ngayBatDau)
          ? { requestedStartAt: dauNgay((d.ngayBatDau ?? input.ngayBatDau) as string) }
          : {}),
      };
    }),
    /* Nguồn giảm đi thẳng lên backend; backend TÍNH LẠI rồi so quoteDigest. Con số tiền ở
       đây không được dùng làm nguồn — FE chỉ nói "người dùng đã chọn gì". */
    discountSource: input.discountSource ?? 'none',
    promotionId: input.promotionIds?.[0] ?? input.promotionId,
    promotionIds: input.promotionIds && input.promotionIds.length > 0 ? input.promotionIds : undefined,
    manualAmount: input.manualAmount,
    manualReason: input.manualReason,
    quoteDigest: input.quoteDigest,
    /* 30/10: sale bán (tối đa 2). Backend kiểm sale phụ trách lead có trong danh sách. */
    /* 15/12/2026: an empty list is sent on purpose — no seller (the customer came on their own). */
    ...(input.saleBanIds ? { saleBanIds: input.saleBanIds } : {}),
  };
}

/* Khoá chống lặp cho lệnh TẠO hợp đồng.

   Các lệnh khác khoá được theo id hợp đồng, nhưng lúc tạo thì chưa có id — nên khoá phải suy
   từ chính nội dung sắp gửi. Cùng một form bấm hai lần cho ra cùng khoá (backend trả lại hợp
   đồng đã tạo); sửa một dòng rồi lưu lại cho ra khoá khác (một hợp đồng mới, đúng ý người
   dùng).

   Chỉ lấy những trường quyết định hợp đồng ra sao — khớp đúng bộ trường mà backend băm để so
   vân tay. Ghi chú không nằm trong đó: sửa ghi chú rồi bấm lại vẫn là cùng một hợp đồng. */
function khoaTaoHopDong(input: HopDongInput, phien?: string): string {
  const dong = (input.dong ?? [])
    .map((d) => [
      d.phienBanId ?? d.sanPhamId,
      d.soLuong,
      d.donGia,
      /* Ngày bắt đầu khác = hợp đồng khác: không để lần bấm sau (đã sửa ngày) nhận lại hợp đồng cũ. */
      d.ngayBatDau ?? '',
      (d.nguoiThamGia ?? []).map((n) => n.customerId).join(','),
      `${d.tangTayThang ?? 0}/${d.tangTayNgay ?? 0}/${d.tangTayBuoi ?? 0}`,
    ].join(':'))
    .join(';');
  const phan = [
    /* Mốc của LẦN MỞ FORM. Thiếu nó thì hai hợp đồng giống hệt nhau — việc có thật khi một
       khách mua hai gói như nhau — dùng chung khoá và cái thứ hai chỉ nhận lại cái thứ nhất. */
    phien ?? '',
    /* Theo customerId, không theo hoiVienId: khách chưa có hồ sơ hội viên thì hoiVienId rỗng,
       và hai khách mới khác nhau sẽ cho ra CÙNG một khoá — hợp đồng thứ hai chỉ nhận lại hợp
       đồng thứ nhất. */
    input.customerId ?? '',
    /* Khách mới chưa có id: phân biệt bằng SĐT + tên, nếu không hai khách mới khác nhau trong
       cùng một phiên form sẽ trùng khoá. */
    input.khachMoi ? `moi:${input.khachMoi.soDienThoai}:${input.khachMoi.hoTen}` : '',
    input.loaiHopDong ?? 'new',
    input.locationId ?? '',
    dong,
    input.discountSource ?? '',
    (input.promotionIds && input.promotionIds.length > 0 ? input.promotionIds.join(',') : input.promotionId) ?? '',
    input.manualAmount ?? '',
  ].join('|');

  /* Băm gọn 32-bit rồi in hệ 36: khoá chỉ cần ổn định và ngắn (backend giới hạn 150 ký tự),
     không cần chống va chạm kiểu mật mã — nó chỉ phân biệt hai lần bấm của cùng một người
     trong vài giây. */
  let h = 0;
  for (let i = 0; i < phan.length; i += 1) {
    h = (h * 31 + phan.charCodeAt(i)) | 0;
  }
  return `hd-tao:${(h >>> 0).toString(36)}`;
}

export const hopDongApi = {
  list(params: HopDongListParams): Promise<Paged<HopDong>> {
    return api.get<Paged<HopDong>>(BASE, {
      query: {
        page: params.page,
        pageSize: params.pageSize,
        search: params.search,
        trangThai: params.trangThai,
        locationId: params.locationId,
        theo: params.theo,
        tuNgay: params.tuNgay,
        denNgay: params.denNgay,
        tuGio: params.tuGio,
        denGio: params.denGio,
        loaiGoi: params.loaiGoi,
        saleId: params.saleId,
        thanhToan: params.thanhToan,
      },
    });
  },

  detail(id: string): Promise<HopDong> {
    return api.get<HopDong>(`${BASE}/${id}`);
  },

  /** PDF đã lưu. Bỏ `loai` = bản mới nhất (đã ký nếu có). */
  taiLieu(id: string, loai?: TaiLieuHopDong['loai']): Promise<Blob> {
    return api.getBlob(`${BASE}/${id}/document`, { query: { loai } });
  },

  /** Tạo và LƯU các bản PDF còn thiếu (bấm "Xem hợp đồng" lần đầu); trả hợp đồng với
      `taiLieu` mới. Bản đã có giữ nguyên, gọi lại không sinh thêm. */
  taoPdf(id: string): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/document`);
  },

  /** Chỉ admin: in lại và GHI ĐÈ bản PDF đã lưu bằng thông tin khách mới nhất. */
  phatHanhLai(id: string): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/document/phat-hanh-lai`);
  },

  /** Phụ lục của một hợp đồng hoặc của một yêu cầu thay đổi gói. */
  phuLuc(q: { contractId?: string; changeRequestId?: string }): Promise<PhuLucHopDong[]> {
    return api.get<PhuLucHopDong[]>('/v1/contract-addenda', { query: q });
  },

  /** Ký phụ lục đã duyệt: `chuKy` = ảnh PNG base64, null = ký giấy. */
  kyPhuLuc(id: string, chuKy: string | null): Promise<PhuLucHopDong> {
    return api.post<PhuLucHopDong>(`/v1/contract-addenda/${id}/sign`, { chuKy });
  },

  /** PDF phụ lục: bản đã ký (tạo + lưu ở lần xem đầu) hoặc bản xem trước khi chưa ký. */
  pdfPhuLuc(id: string): Promise<Blob> {
    return api.getBlob(`/v1/contract-addenda/${id}/document`);
  },

  /** PDF in thử từ dữ liệu hiện tại, có chữ chìm "BẢN XEM TRƯỚC". Không lưu gì. */
  xemTruocPdf(id: string): Promise<Blob> {
    return api.getBlob(`${BASE}/${id}/document/preview`);
  },

  /**
   * Tạo hợp đồng.
   *
   * <h3>Vì sao phải đổi hình dạng payload ở đây</h3>
   *
   * `HopDongInput` là hình dạng của FORM (`hoiVienId`, `locationId`, `dong[]`);
   * `CreateOrderRequest` của backend là hình dạng của ĐƠN HÀNG (`customerId`, `branchId`,
   * `items[]`). Hai contract khác nhau vì form được dựng trước khi endpoint có thật.
   *
   * Gửi thẳng `input` như trước đây thì backend nhận đủ `null` ở các trường bắt buộc và từ
   * chối — hoặc tệ hơn, Jackson bỏ qua im lặng những trường nó không biết và hợp đồng được
   * tạo thiếu dữ liệu.
   *
   * <h3>customerId, KHÔNG phải hoiVienId</h3>
   *
   * Đơn hàng gắn vào KHÁCH HÀNG. `hoiVienId` là id HỒ SƠ hội viên — một thực thể khác. Gửi
   * nhầm id này vào chỗ `customerId` là lỗi dữ liệu im lặng: nếu hai bảng tình cờ có cùng id
   * thì request vẫn 200 và hợp đồng gắn vào nhầm người. Nên khi thiếu `customerId` thì dừng
   * lại thay vì đoán.
   */
  /** Lead chưa đóng của khách; null khi không có (backend trả 204). */
  /**
   * 31/10 — id các chương trình khuyến mãi ÁP ĐƯỢC cho hợp đồng đang soạn: đang chạy, đúng CLB bán, đúng loại
   * hợp đồng, và (nếu chương trình giới hạn sản phẩm) có ít nhất một sản phẩm đã chọn nằm trong phạm vi.
   */
  async khuyenMaiApDung(p: { locationId?: string; loaiHopDong?: string; sanPhamIds: string[] }): Promise<string[]> {
    const q = new URLSearchParams();
    if (p.locationId) q.set('locationId', p.locationId);
    if (p.loaiHopDong) q.set('loaiHopDong', p.loaiHopDong);
    for (const id of p.sanPhamIds) q.append('sanPhamIds', id);
    return (await api.get<string[] | undefined>(`/v1/khuyen-mai/ap-dung?${q}`)) ?? [];
  },

  /** 15/12/2026: seller pre-filled for a customer's new contract (take-care Sale, else latest seller). */
  suggestedSeller(customerId: string, locationId?: string): Promise<SuggestedSeller> {
    return api.get<SuggestedSeller>(`${BASE}/suggested-seller`, { query: { customerId, locationId } });
  },

  async leadDangMo(customerId: string, locationId?: string): Promise<LeadDangMoCuaKhach | null> {
    const q = new URLSearchParams({ customerId });
    if (locationId) q.set('locationId', locationId);
    return (await api.get<LeadDangMoCuaKhach | undefined>(`${BASE}/lead-dang-mo?${q}`)) ?? null;
  },

  create(input: HopDongInput, phien?: string): Promise<HopDong> {
    /* POST /v1/contracts, KHÔNG phải /v1/orders.
    
       Chú thích cũ ở đây ("root /contracts chưa có POST tạo mới") đã lỗi thời từ khi
       HopDongController có endpoint tạo. Hậu quả đo được (kiểm thử 23/09): lưu xong thì DB có
       `orders` nhưng KHÔNG có `contracts`, frontend đọc vỏ ApiResponse như thể nó là HopDong,
       rồi điều hướng tới /contracts/undefined và người dùng nhận
       "Invalid value for parameter id".
    
       /v1/contracts tạo CẢ đơn lẫn chứng từ trong một transaction và trả thẳng hình dạng
       HopDong — không vỏ bọc, không bước map ở giữa. */
    return api.post<HopDong>(BASE, sangDonHang(input), {
      /* Lưu hợp đồng là lệnh dễ bị bấm lại nhất: mạng chậm, người dùng bấm "Lưu" lần nữa.
         Khoá theo nội dung form nên cùng một form bấm hai lần là MỘT hợp đồng, còn sửa rồi
         lưu lại là một hợp đồng khác — backend so vân tay nội dung và từ chối nếu khoá trùng
         mà nội dung khác. */
      headers: { 'Idempotency-Key': khoaTaoHopDong(input, phien) },
    });
  },

  /**
   * Sửa báo giá — chỉ ở bước `bao-gia` (workflow `draft`).
   *
   * Backend thay toàn bộ dòng và TÍNH LẠI tiền như lệnh tạo, kể cả so `quoteDigest`. Sau chốt
   * bán máy trạng thái cấm sửa (FL07) → 409 `INVALID_TRANSITION`; đã có phiếu thu → 409
   * `BLOCK_WHILE_OPEN`. Không tạo khách mua mới: hợp đồng nháp đã gắn vào một khách.
   */
  update(id: string, input: HopDongInput): Promise<HopDong> {
    return api.put<HopDong>(`${BASE}/${id}`, sangDonHang(input));
  },

  /** 31/10: gán / đổi người bán (nhân viên tư vấn, tối đa 2) ở mọi bước còn hiệu lực. */
  ganNguoiBan(id: string, saleBanIds: string[]): Promise<HopDong> {
    return api.put<HopDong>(`${BASE}/${id}/nguoi-ban`, { saleBanIds });
  },

  /** Một cửa duy nhất cho MỌI bước của máy trạng thái. Backend kiểm lại bảng
      chuyển tiếp, cấp bậc, tách nhiệm và điều kiện thu đủ — frontend chỉ chặn
      sớm. Trùng trạng thái / sai điều kiện: trả 409 kèm ProblemDetails. */
  chuyenTrangThai(id: string, input: ChuyenTrangThaiInput): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/transition`, input, {
      /* Khoá ổn định theo hợp đồng + bước: bấm lại sau khi mất mạng là cùng một lệnh. Bước
         `dang-hieu-luc` cấp gói, nên một khoá mới mỗi lần bấm sẽ là một lần cấp gói nữa. */
      headers: { 'Idempotency-Key': `transition:${id}:${input.den}` },
    });
  },

  /** Ghi một phiếu thu. Trả về hợp đồng đã cập nhật để màn tính lại còn phải thu. */
  /** 03/11 — lưu lịch kỳ góp (thay toàn bộ; rỗng = bỏ lịch). */
  luuLichTraGop(id: string, ky: KyTraGopNhap[]): Promise<HopDong> {
    return api.put<HopDong>(`${BASE}/${id}/lich-tra-gop`, { ky });
  },

  /**
   * `khoaLanThu`: khoá của MỘT lần thu (một phiên form "Ghi phiếu thu"), giữ nguyên khi bấm lại sau lỗi mạng,
   * đổi khi mở phiếu thu mới. 04/11: trước đây khoá dựng từ số tiền + phương thức + số biên nhận, nên kỳ 2 và
   * kỳ 3 cùng 11.308.000 tiền mặt trùng khoá — lần thu thứ ba nhận lại kết quả lần hai, báo "đã ghi" mà không
   * có phiếu nào.
   */
  thanhToan(id: string, input: ThanhToanInput, khoaLanThu: string): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/thanh-toan`, input, {
      headers: { 'Idempotency-Key': `thu-tien:${id}:${khoaLanThu}` },
    });
  },

  /** Tạo link + QR để khách trả qua VNPAY / MoMo (V82). */
  createOnlinePayment(id: string, amount: number, provider: OnlineProvider): Promise<OnlinePayment> {
    return api.post<OnlinePayment>(`${BASE}/${id}/online-payments`, { amount, provider });
  },

  onlinePaymentStatus(id: string, txnRef: string): Promise<OnlinePaymentStatus> {
    return api.get<OnlinePaymentStatus>(`${BASE}/${id}/online-payments/${encodeURIComponent(txnRef)}`);
  },

  /** Cổng đã báo tiền về → ghi phiếu thu BN-. Gọi lại an toàn (khoá = mã giao dịch). */
  recordOnlineReceipt(id: string, txnRef: string): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/online-payments/${encodeURIComponent(txnRef)}/receipt`, {});
  },

  /**
   * Nút "Xác nhận đã thanh toán" — một lệnh, gói trọn phần còn lại của quy trình.
   *
   * Backend xác nhận các phiếu thu đang chờ, đặt mốc Won, và nếu đã thu ĐỦ thì cấp gói rồi
   * đóng hợp đồng. Thu một phần: tiền vào sổ, lead chuyển Won, nhưng gói CHƯA cấp — cấp quyền
   * lợi khi mới thu một phần là trao hàng trước khi có tiền.
   *
   * `idempotencyKey` giữ nguyên khi bấm lại. Hợp đồng đã hoàn tất trả về kết quả cũ kèm
   * `idempotentReplay: true` thay vì cấp gói lần hai — nên mất mạng sau submit thì cứ bấm lại,
   * không cần biết server đã commit hay chưa.
   *
   * Quyền `PAYMENT_CONFIRM` tại CLB bán. Sale và PT được cấp mã này.
   */
  async xacNhanDaThanhToan(id: string, idempotencyKey: string): Promise<KetQuaXacNhanThanhToan> {
    const wire = await api.post<{ success: boolean; data: KetQuaXacNhanThanhToan; message?: string }>(
      `${BASE_GIA}/${id}/confirm-payment`,
      undefined,
      { headers: { 'Idempotency-Key': idempotencyKey } },
    );
    if (!wire.success) throw new Error(wire.message || 'Không xác nhận được thanh toán');
    return wire.data;
  },

  /**
   * Xem trước giá — NGUỒN TIỀN CHÍNH THỨC.
   *
   * Backend tính base theo giá niêm yết, cộng mọi khoản giảm (hạ đơn giá + chương trình
   * hoặc nhập tay) rồi kiểm trần 30%. Trả về cả `pricingFingerprint`; lệnh xác nhận gửi
   * lại giá trị đó và backend tính lại từ đầu — preview cũ thì nhận 409.
   *
   * Lỗi không phải chuyện bất thường mà là một phần hợp đồng: 409 khi vượt trần hoặc
   * chương trình hết hiệu lực, 403 khi thiếu quyền giảm tay, 422 khi thiếu lý do. Màn phải
   * hiện đúng thông điệp chứ không nuốt lỗi.
   *
   * `signal` để bỏ kết quả của lượt gõ trước: người dùng đổi số lượng liên tục thì chỉ lượt
   * cuối được phép ghi đè bảng tổng tiền.
   */
  async previewGia(input: PreviewGiaInput, signal?: AbortSignal): Promise<PreviewGia> {
    /* Endpoint này dùng envelope ApiResponse<T> (`{ success, data, message, timestamp }`),
       giống nhóm gói hội viên và khác nhóm hồ sơ. Bóc ở đây chứ KHÔNG sửa lib/api/client.ts
       để tự bóc — client bóc tự động sẽ làm hỏng các endpoint trả thẳng. Xem
       crm/docs/contracts/membership-decisions.md §8. */
    const wire = await api.post<{ success: boolean; data: PreviewGia; message?: string }>(
      `${BASE_GIA}/preview`,
      input,
      { signal },
    );
    if (!wire.success) throw new Error(wire.message || 'Không tính được giá hợp đồng');
    return wire.data;
  },
};
