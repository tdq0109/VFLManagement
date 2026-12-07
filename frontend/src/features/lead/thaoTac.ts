import { dangMo, giaiDoanChuyenTay } from './flow';
import type { LeadChiTiet } from './types';

/* Thao tác làm được trên MỘT lead, theo đúng bước hiện tại — hàm thuần.

   Màn chi tiết lead chỉ để XEM; mọi thao tác gom về thanh thao tác ở chân
   ngăn kéo (ThanhThaoTac) và mở trong hộp thoại riêng (HopThaoTac):

     [Sửa hồ sơ] [Ghi chăm sóc] [Thao tác khác ▾]            [ BƯỚC CHÍNH ]

   - chinh: bước kế tiếp trên flow — một nút đậm duy nhất, bên phải.
   - phu:   đường rẽ hợp lệ (walk-in, dời hẹn, đăng ký không tập thử…),
            đổi/giao sale và "Không đăng ký" (tách riêng, màu đỏ) — nằm trong
            menu để thanh thao tác không rối.
   Ghi chăm sóc và Sửa hồ sơ luôn có (trừ khi Ghi chăm sóc đã là nút chính). */

export type LoaiThaoTac =
  | 'lich-hen'
  | 'doi-hen'
  | 'vang-hen'
  | 'huy-hen'
  | 'den-clb'
  | 'tap-thu'
  | 'tap-thu-pt'
  | 'ket-qua-tap'
  | 've-trai-nghiem'
  | 'chot'
  /* 30/10: lập hợp đồng ngay từ bất kỳ bước nào còn mở — bỏ qua các bước giữa. Cùng hộp thoại với
     "Chốt đăng ký" nhưng mở thẳng form lập hợp đồng. */
  | 'lap-hop-dong'
  | 'dong'
  | 'giao-sale'
  | 'ghi-cham-soc'
  | 'sua-ho-so'
  | 'do-mbs'
  | 'co-hoi-moi'
  | 'chuyen-giai-doan'
  | 'parq';

export interface ThaoTac {
  id: LoaiThaoTac;
  nhanKhoa: string;
  nguyHiem?: boolean;
}

export interface KeHoachThaoTac {
  /** Câu giải thích bước tiếp theo (khoá i18n); null = không cần. */
  goiYKhoa: string | null;
  chinh: ThaoTac | null;
  phu: ThaoTac[];
}

/** Thao tác mở hộp thoại có form; còn lại chạy thẳng (giao sale, đổ MBS, cơ hội mới). */
export const CO_FORM: ReadonlySet<LoaiThaoTac> = new Set<LoaiThaoTac>([
  'lich-hen',
  'doi-hen',
  'vang-hen',
  'huy-hen',
  'den-clb',
  'tap-thu',
  'tap-thu-pt',
  'ket-qua-tap',
  've-trai-nghiem',
  'chot',
  'lap-hop-dong',
  'dong',
  'ghi-cham-soc',
  'sua-ho-so',
  'chuyen-giai-doan',
  'parq',
]);

/** Actions the server rejects without a valid PAR-Q; the screen opens the form first. */
export const NEEDS_PARQ: ReadonlySet<LoaiThaoTac> = new Set<LoaiThaoTac>([
  'tap-thu',
  'tap-thu-pt',
  've-trai-nghiem',
  'chot',
  'lap-hop-dong',
]);

const tt = (id: LoaiThaoTac, nhanKhoa: string, nguyHiem?: boolean): ThaoTac => ({ id, nhanKhoa, nguyHiem });

/**
 * @param coGiaoSale người xem giao / đổi sale được (màn quản lý). Màn Việc
 *                   của tôi không có.
 */
export function keHoachThaoTac(
  lead: Pick<LeadChiTiet, 'stage' | 'saleId' | 'lichHen' | 'tapThu' | 'laHoiVien'>,
  coGiaoSale: boolean,
): KeHoachThaoTac {
  let chinh: ThaoTac | null = null;
  const phu: ThaoTac[] = [];
  let goiYKhoa: string | null = null;
  const tapThuCho = lead.tapThu?.trangThai === 'booked';

  switch (lead.stage) {
    case 'new':
      if (!lead.saleId && coGiaoSale) {
        chinh = tt('giao-sale', 'lead.hanhDong.giaoSale');
        goiYKhoa = 'lead.buocTiep.newChuaSale';
      } else {
        chinh = tt('ghi-cham-soc', 'lead.thaoTac.goiCuocDau');
        goiYKhoa = 'lead.buocTiep.newCoSale';
      }
      phu.push(tt('den-clb', 'lead.hanhDong.walkIn'));
      break;
    case 'assigned':
      chinh = tt('ghi-cham-soc', 'lead.thaoTac.goiCuocDau');
      goiYKhoa = 'lead.buocTiep.assigned';
      phu.push(tt('lich-hen', 'lead.hanhDong.datHen'), tt('den-clb', 'lead.hanhDong.denKhongHen'));
      break;
    case 'contacted':
      chinh = tt('lich-hen', 'lead.hanhDong.datHen');
      goiYKhoa = 'lead.buocTiep.contacted';
      phu.push(tt('den-clb', 'lead.hanhDong.denKhongHen'));
      break;
    case 'appointment':
      if (lead.lichHen?.trangThai === 'scheduled') {
        chinh = tt('den-clb', 'lead.hanhDong.daDen');
        goiYKhoa = 'lead.buocTiep.appointment';
        phu.push(
          tt('doi-hen', 'lead.hanhDong.doiHen'),
          tt('vang-hen', 'lead.hanhDong.vangHen', true),
          tt('huy-hen', 'lead.hanhDong.huyHen', true),
        );
      } else {
        chinh = tt('lich-hen', 'lead.hanhDong.taoHenBu');
        goiYKhoa = 'lead.buocTiep.appointmentThieuHen';
        phu.push(tt('den-clb', 'lead.hanhDong.daDen'));
      }
      break;
    case 'visited':
      chinh = tt('tap-thu', 'lead.hanhDong.datTapThu');
      goiYKhoa = 'lead.buocTiep.visited';
      // "Đăng ký luôn" nay là nút "Lập hợp đồng ngay" chung cho mọi bước (thêm ở dưới).
      break;
    case 'trial':
      if (tapThuCho) {
        chinh = tt('ket-qua-tap', 'lead.hanhDong.ketQuaTapThu');
        goiYKhoa = 'lead.buocTiep.trialCho';
        phu.push(tt('chot', 'lead.hanhDong.chot'));
      } else {
        chinh = tt('chot', 'lead.hanhDong.chot');
        goiYKhoa = 'lead.buocTiep.trialXong';
        if (lead.tapThu?.trangThai === 'no_show' || lead.tapThu?.trangThai === 'cancelled') {
          phu.push(tt('tap-thu', 'lead.hanhDong.datLaiTapThu'));
        }
      }
      if (lead.tapThu?.loai === 'club') phu.push(tt('tap-thu-pt', 'lead.hanhDong.themBuoiPt'));
      break;
    case 'consulting':
      chinh = tt('chot', 'lead.hanhDong.chot');
      goiYKhoa = 'lead.buocTiep.consulting';
      if (!lead.tapThu) phu.push(tt('tap-thu', 'lead.hanhDong.datTapThu'));
      break;
    case 'won':
      if (!lead.laHoiVien) chinh = tt('do-mbs', 'lead.mbs.doNut');
      /* 30/10: màn Hợp đồng không lập hợp đồng mới nữa — khách đã chốt mua thêm thì mở cơ hội mới
         (lead "bán thêm", giữ sale cũ) rồi lập hợp đồng trên lead đó. */
      phu.push(tt('co-hoi-moi', 'lead.hanhDong.khachMuaThem'));
      break;
    case 'lost':
      chinh = tt('co-hoi-moi', 'lead.hanhDong.coHoiMoi');
      break;
    default:
      break;
  }

  const mo = dangMo(lead.stage);
  /* 30/10: mọi bước còn mở đều nhảy thẳng được tới lập hợp đồng (đứng ĐẦU các nút phụ). Bước mà nút
     chính đã là "Chốt đăng ký" thì thôi — hộp đó đã có sẵn "Lập hợp đồng mới". */
  if (mo && chinh?.id !== 'chot') {
    phu.unshift(tt('lap-hop-dong', 'lead.hanhDong.lapHopDongNgay'));
  }
  // CRM-10: sale tự chuyển tới giai đoạn phía sau (vd. Đang tư vấn) khi không có sự kiện nào đẩy.
  if (mo && giaiDoanChuyenTay(lead.stage).length > 0) {
    phu.push(tt('chuyen-giai-doan', 'lead.hanhDong.chuyenGiaiDoan'));
  }
  /* CRM-08: khách đã lên CLB thì cấp được vé trải nghiệm (0đ hoặc có phí); cấp vé đưa lead tới
     bước Trải nghiệm nếu chưa tới. */
  if (mo && ['visited', 'trial', 'consulting'].includes(lead.stage)) {
    phu.push(tt('ve-trai-nghiem', 'lead.hanhDong.capVeTraiNghiem'));
  }
  if (mo && coGiaoSale && chinh?.id !== 'giao-sale') {
    phu.push(tt('giao-sale', lead.saleId ? 'lead.hanhDong.doiSale' : 'lead.hanhDong.giaoSale'));
  }
  if (mo) phu.push(tt('dong', 'lead.hanhDong.dong', true));

  return { goiYKhoa, chinh, phu };
}
