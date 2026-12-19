'use client';

import { useEffect, useId, useMemo, useRef, useState, type FormEvent } from 'react';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useEnterChuyenO, useFocusODau } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useQuery } from '@tanstack/react-query';
import { Button, FormField, NgayInput } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import type { KhachHang } from '@/features/khach-hang/types';
import type { KhuyenMai } from '@/features/san-pham';
import { leadApi } from '@/features/lead/api';
import { ApiError } from '@/lib/api';
import { isUnderAge } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import type { Location } from '@/lib/api/types';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { hasMinRole } from '@/lib/auth/permissions';
import { useT } from '@/components/shell/NgonNguProvider';
import { TriangleAlert } from 'lucide-react';
import { hopDongApi } from '../api';
import type { DongHopDong, HopDong, HopDongInput, KhachMoiInput, KhuyenMaiApDung } from '../types';
import { inputPreview, usePreviewGia } from '../hooks/usePreviewGia';
import { useSanPhamBanDuoc } from '../hooks/useNguonChon';
import { LOAI_HOP_DONG, type LoaiHopDong } from '../giaHopDong';
import { BangGiaBackend, BangPhanBoDong } from './BangGiaBackend';
import { DongSanPham } from './DongSanPham';
import { NguonGiamPanel, kmDaChon, nguonCua, soTienGiamTay, type ChonNguonGiam } from './NguonGiamPanel';
import { SaleBanChon, type NguoiBan } from './SaleBanChon';

/* Form lập / sửa báo giá. Chỉ dùng khi hợp đồng còn ở bước bao-gia, sau đó nó
   là chứng từ và chỉ đi theo máy trạng thái. Mọi danh sách do màn truyền vào. */

interface Props {
  defaultValue?: HopDong;
  hoiVienSearch: string;
  onHoiVienSearchChange: (value: string) => void;
  /**
   * KHÁCH HÀNG để chọn, không phải hồ sơ hội viên.
   *
   * Hồ sơ hội viên là kết quả của hợp đồng; đòi nó trước khi lập hợp đồng khiến khách mới
   * không mua được gì (F-02).
   */
  khachHangOptions: KhachHang[];
  khuyenMai: KhuyenMai[];
  locations: Location[];
  fieldErrors?: Record<string, string>;
  /**
   * Lỗi của chính lệnh lưu.
   *
   * `fieldErrors` chỉ hiện được ở những ô mà form có dựng. Backend từ chối theo khoá như
   * `items[0].productVersionId` (ví dụ: phiên bản giá hết hiệu lực) — không ô nào mang tên đó,
   * nên lỗi rơi vào khoảng không và người dùng chỉ thấy nút bấm không phản hồi (kiểm thử
   * 24/09). Nhận cả lỗi thô để hiện những gì không gắn được vào ô.
   */
  loiLuu?: unknown;
  submitting?: boolean;
  /** Bỏ trống thì dùng "Lưu báo giá". */
  submitLabel?: string;
  /**
   * Khách đã biết trước — lập hợp đồng từ màn Lead. Có thì form không cho tìm / đổi khách và
   * không cho chọn "khách mới": hợp đồng thuộc đúng khách của lead.
   */
  khachCoDinh?: { id: string; hoTen: string; soDienThoai?: string | null };
  /** CLB chọn sẵn khi tạo (vd CLB của lead); bỏ trống = CLB đầu tiên trong danh sách. */
  locationMacDinh?: string;
  /** 30/10: sale chọn được cho ô "Sale bán". Bỏ trống = form không hiện ô này. */
  saleOptions?: readonly NguoiBan[];
  /** Suggested seller (lead owner, take-care Sale…) — pre-filled, still removable. */
  saleChinh?: NguoiBan;
  /** Label next to the suggested seller; default "phụ trách lead". */
  nhanSaleChinh?: string;
  /** 15/12/2026: the contract may have no seller (the customer came on their own). */
  nguoiBanTuyChon?: boolean;
  onSubmit: (input: HopDongInput) => void;
  /** Báo màn cha form đang sửa dở (để Drawer hỏi "Bỏ thay đổi?" khi đóng). */
  onChuaLuu?: (chuaLuu: boolean) => void;
  onCancel: () => void;
}

/** Danh sách rỗng ổn định (không tạo mảng mới mỗi lần render). */
const KHONG_CO: readonly string[] = [];

/** Khoá lỗi backend cho ngày bắt đầu của một dòng: `items[2].requestedStartAt`. */
const LOI_NGAY_DONG = /^items\[(\d+)\]\.requestedStartAt$/;

function apDung(km: KhuyenMai): KhuyenMaiApDung {
  return { id: km.id, ma: km.ma, ten: km.ten, loaiGiam: km.loaiGiam, giaTri: km.giaTri };
}

/* 18/12/2026: guardian of a new customer under 18 — opens once the date of birth is under 18. */
const GUARDIAN_FIELDS = [
  { khoa: 'giamHoHoTen', nhan: 'giamHoHoTen', loi: 'newCustomer.guardianName', toiDa: 150 },
  { khoa: 'giamHoQuanHe', nhan: 'giamHoQuanHe', loi: 'newCustomer.guardianRelation', toiDa: 30 },
  { khoa: 'giamHoSdt', nhan: 'giamHoSdt', loi: 'newCustomer.guardianPhone', toiDa: 30 },
  { khoa: 'giamHoCccd', nhan: 'giamHoCccd', loi: 'newCustomer.guardianIdNumber', toiDa: 20 },
] as const;

export function HopDongForm({
  defaultValue,
  hoiVienSearch,
  onHoiVienSearchChange,
  khachHangOptions,
  khuyenMai,
  locations,
  fieldErrors = {},
  loiLuu,
  submitting = false,
  submitLabel,
  khachCoDinh,
  locationMacDinh,
  saleOptions,
  saleChinh,
  nhanSaleChinh,
  nguoiBanTuyChon,
  onSubmit,
  onChuaLuu,
  onCancel,
}: Props) {
  const t = useT();
  const user = useSession();
  const uid = useId();

  /* Những ô mà form THẬT SỰ dựng. Lỗi theo khoá khác các tên này không có chỗ hiện, nên gom
     xuống khối cảnh báo chung thay vì để rơi mất. */
  const O_CO_TREN_FORM = [
    'hoiVienId', 'locationId', 'ngayBatDau', 'ghiChu', 'saleBanIds',
    'newCustomer.fullName', 'newCustomer.phone', 'newCustomer.email', 'newCustomer.dateOfBirth',
    'newCustomer.sourceId', 'newCustomer.cccd', 'newCustomer.ngayCapCccd', 'hoTen', 'soDienThoai', 'nguonId',
    ...GUARDIAN_FIELDS.map((g) => g.loi),
  ];

  /* Bóc một lỗi backend thành các dòng đọc được.
  
     Dùng chung cho cả lỗi LƯU lẫn lỗi PREVIEW. Bản trước chỉ xử lý lỗi lưu, còn khối preview
     vẫn lấy mỗi `error.message` — nên "Phiên bản giá đã hết hiệu lực" (nằm trong
     `fieldErrors['lines[0]']`) không bao giờ hiện, người dùng chỉ thấy một câu chung chung. */
  function docLoi(loi: unknown): string[] {
    const ra: string[] = [];
    if (loi instanceof ApiError) {
      for (const [khoa, thongDiep] of Object.entries(loi.fieldErrors)) {
        if (!O_CO_TREN_FORM.includes(khoa) && !LOI_NGAY_DONG.test(khoa)) ra.push(thongDiep);
      }
      /* Câu tổng chỉ thêm khi KHÔNG có lỗi theo trường: "Validation failed" đứng cạnh
         "Phiên bản giá đã hết hiệu lực" chỉ làm loãng câu có ích. */
      if (ra.length === 0) {
        const chinh = loi.khoaThongDiep ? t(loi.khoaThongDiep, { ma: loi.status }) : loi.message;
        if (chinh) ra.push(chinh);
      }
    } else if (loi instanceof Error) {
      ra.push(loi.message);
    }
    return Array.from(new Set(ra));
  }

  const loiChung = docLoi(loiLuu);
  const [khachHangId, setKhachHangId] = useState(defaultValue?.customerId ?? khachCoDinh?.id ?? '');
  /* Khách mới chỉ có ở lúc TẠO: sửa báo giá thì khách đã gắn vào đơn, không đổi ở đây. */
  const choKhachMoi = !defaultValue && !khachCoDinh;
  const [cheDoKhach, setCheDoKhach] = useState<'co-san' | 'moi'>('co-san');
  const laKhachMoi = choKhachMoi && cheDoKhach === 'moi';
  const [khachMoi, setKhachMoi] = useState<KhachMoiInput>({
    hoTen: '',
    soDienThoai: '',
    email: '',
    gioiTinh: '',
    ngaySinh: '',
    diaChi: '',
    nguonId: '',
  });
  const duoi18 = isUnderAge(khachMoi.ngaySinh);
  function datKhachMoi<K extends keyof KhachMoiInput>(k: K, v: KhachMoiInput[K]) {
    setKhachMoi((prev) => ({ ...prev, [k]: v }));
  }
  const [loaiHopDong, setLoaiHopDong] = useState<LoaiHopDong>(
    defaultValue?.loaiHopDong ?? 'new',
  );
  const [locationId, setLocationId] = useState(
    defaultValue?.locationId
      ?? (locationMacDinh && locations.some((l) => l.id === locationMacDinh) ? locationMacDinh : undefined)
      ?? locations[0]?.id
      ?? '',
  );
  const [dong, setDong] = useState<DongHopDong[]>(defaultValue?.dong ?? []);
  /* Gói theo CLB BÁN của chính form (không theo CLB trên thanh trên cùng): đổi CLB là danh sách
     đổi theo, chỉ còn gói dùng được tại CLB đó — gói chưa khai CLB bị chặn lúc lưu. */
  const sanPhamChon = useSanPhamBanDuoc(locationId || undefined, locationId !== '');
  const sanPham = useMemo(() => sanPhamChon.data?.items ?? [], [sanPhamChon.data]);
  const [gia, setGia] = useState<ChonNguonGiam>(() => {
    /* Đợt C: hợp đồng có thể mang CẢ KM lẫn giảm tay — backend trả promotionId từ dòng program và
       manualAmount/manualReason từ dòng manual, kể cả khi discountSource = 'program'. */
    /* 31/10: nhiều chương trình — promotionIds (backend mới), lùi về promotionId / khuyenMai.id (cũ). */
    const motId = defaultValue?.promotionId ?? defaultValue?.khuyenMai?.id;
    const promotionIds = defaultValue?.promotionIds && defaultValue.promotionIds.length > 0
      ? defaultValue.promotionIds
      : motId ? [motId] : [];
    const coGiamTay = !!defaultValue?.manualAmount && Number(defaultValue.manualAmount) > 0;
    const dau = {
      apKhuyenMai: promotionIds.length > 0,
      khuyenMaiIds: promotionIds,
      apGiamTay: coGiamTay,
      soTienGiam: coGiamTay ? defaultValue?.manualAmount : undefined,
      lyDoGiam: coGiamTay ? defaultValue?.manualReason : undefined,
    };
    return { ...dau, nguon: nguonCua(dau) };
  });
  const [ghiChu, setGhiChu] = useState(defaultValue?.ghiChu ?? '');
  /* 30/10: sale bán — sửa báo giá giữ đúng danh sách đã ghi; lập mới bắt đầu bằng sale của lead. */
  const [saleBanIds, setSaleBanIds] = useState<string[]>(() =>
    defaultValue?.saleBan && defaultValue.saleBan.length > 0
      ? defaultValue.saleBan.map((s) => s.id)
      : saleChinh
        ? [saleChinh.id]
        : [],
  );

  /* Nguồn khách cho lead của khách mới. Chỉ tải khi đang nhập khách mới. */
  const danhMuc = useQuery({
    queryKey: keys.lead.danhMuc(locationId || undefined),
    queryFn: () => leadApi.danhMuc(locationId || undefined),
    staleTime: 10 * 60_000,
    enabled: laKhachMoi,
  });
  const dsNguon = danhMuc.data?.nguon ?? [];
  const dsNguonChiTiet = (danhMuc.data?.nguonChiTiet ?? []).filter(
    (c) => c.nguonId === khachMoi.nguonId,
  );

  /* Khách mới chưa có id. Một id giả CHỈ để hiển thị người mua ở phần gói Family; nó không
     rời form — api.ts gửi newCustomer thay cho customerId. */
  const ID_KHACH_MOI = '__khach-moi__';
  const khachChoDong = laKhachMoi ? ID_KHACH_MOI : khachHangId;

  /* Khách có sẵn đang có lead chưa đóng mà lập hợp đồng ở màn Hợp đồng: cảnh báo trước khi lưu.
     Lưu thì backend gắn đơn vào lead đó (HopDongCommandService.tao); thu tiền xác nhận xong là lead
     thành công và doanh thu tính cho lead. Đi từ màn Lead (khachCoDinh) hay sửa báo giá thì không hỏi. */
  const traLead = choKhachMoi && !laKhachMoi && khachHangId !== '';
  const leadDangMo = useQuery({
    queryKey: keys.hopDong.leadDangMo(khachHangId, locationId),
    queryFn: () => hopDongApi.leadDangMo(khachHangId, locationId || undefined),
    enabled: traLead,
    staleTime: 30_000,
  });
  const leadMo = traLead ? leadDangMo.data : null;

  /* 31/10 — chọn sản phẩm xong thì tự tải các chương trình ÁP ĐƯỢC (đúng CLB, loại hợp đồng, sản phẩm); panel
     chỉ hiện các chương trình này, không có thì ẩn khối khuyến mãi. */
  const sanPhamIds = useMemo(() => [...new Set(dong.map((d) => d.sanPhamId))].sort(), [dong]);
  const kmApDungQ = useQuery({
    queryKey: keys.hopDong.khuyenMaiApDung(locationId, loaiHopDong, sanPhamIds),
    queryFn: () => hopDongApi.khuyenMaiApDung({ locationId: locationId || undefined, loaiHopDong, sanPhamIds }),
    enabled: sanPhamIds.length > 0 && locationId !== '',
    staleTime: 30_000,
  });
  const idKmApDung = sanPhamIds.length > 0 ? kmApDungQ.data : KHONG_CO;
  const khuyenMaiApDung = useMemo(
    () => (idKmApDung ? khuyenMai.filter((k) => idKmApDung.includes(k.id)) : []),
    [khuyenMai, idKmApDung],
  );
  /* Đổi sản phẩm / CLB / loại hợp đồng mà chương trình đang chọn không còn áp được → bỏ chọn chương trình đó,
     để không gửi lên một khoản giảm người dùng không còn thấy trong danh sách. Ô tích giữ nguyên. */
  const idDangChon = gia.khuyenMaiIds ?? [];
  if (idKmApDung !== undefined && idDangChon.some((id) => !idKmApDung.includes(id))) {
    // Điều chỉnh state ngay lúc render (mẫu React cho state suy từ dữ liệu khác), không qua effect.
    const moi = { ...gia, khuyenMaiIds: idDangChon.filter((id) => idKmApDung.includes(id)) };
    setGia({ ...moi, nguon: nguonCua(moi) });
  }
  const idKmGui = kmDaChon(gia);

  /* Nền quy đổi giảm tay theo %: tổng giá niêm yết (chưa VAT) × số lượng — cùng nền backend dùng cho hạn mức
     giảm tay và trần 30% (ContractPricing.baseAmount). */
  const giaNiemYet = dong.reduce((s, d) => s + d.giaNiemYet * d.soLuong, 0);
  const soTienGiam = soTienGiamTay(gia, giaNiemYet);

  /* Các chương trình đang chọn, đúng thứ tự chọn. Chương trình đã lưu mà không còn trong danh mục (sửa báo
     giá cũ) thì lấy từ chính hợp đồng. */
  const dsKmChon = idKmGui.flatMap((id) => {
    const k = khuyenMai.find((x) => x.id === id);
    return k ? [k] : [];
  });
  const kmDau = idKmGui[0];
  const km = dsKmChon[0]
    ? apDung(dsKmChon[0])
    : kmDau
      ? (defaultValue?.dsKhuyenMai ?? []).find((k) => k.id === kmDau)
        ?? (defaultValue?.khuyenMai?.id === kmDau ? defaultValue.khuyenMai : undefined)
      : undefined;

  const previewInput = useMemo(() => {
    const lines = dong.flatMap((d) => {
      const phienBanId = d.phienBanId ?? sanPham.find((sp) => sp.id === d.sanPhamId)?.phienBanId;
      return phienBanId
        ? [{ productVersionId: phienBanId, quantity: d.soLuong, unitPriceGross: String(d.donGia) }]
        : [];
    });
    if (lines.length !== dong.length) return null;
    return inputPreview({
      branchId: locationId,
      /* Loại hợp đồng phải đi CẢ vào preview: nó lọc phạm vi chương trình (D10), nên preview
         không biết loại sẽ tính ra một tổng khác với lệnh lưu và digest lệch. */
      contractType: loaiHopDong,
      lines,
      discountSource: gia.nguon,
      promotionIds: kmDaChon(gia),
      manualAmount: gia.apGiamTay ? soTienGiam : undefined,
      manualReason: gia.apGiamTay ? gia.lyDoGiam : undefined,
      /* Sửa báo giá: backend cộng voucher đã tiêu cho đơn vào trần, và vân tay preview phải khớp
         lệnh lưu (lệnh lưu cũng tính voucher). */
      hopDongId: defaultValue?.id,
    });
  }, [dong, gia, soTienGiam, locationId, loaiHopDong, sanPham, defaultValue?.id]);
  const preview = usePreviewGia(previewInput);
  /* Khai sau `preview` — nó đọc `preview.error`. */
  const loiPreview = preview.isError ? docLoi(preview.error) : [];

  /* Khách đã chọn có thể không nằm trong kết quả tìm hiện tại (sửa hợp đồng cũ) — giữ lại một
     dòng để select không nhảy về rỗng. */
  const dsKhach: { id: string; hoTen: string; soDienThoai: string | null }[] =
    defaultValue?.customerId
    && !khachHangOptions.some((k) => k.id === defaultValue.customerId)
      ? [
          {
            id: defaultValue.customerId,
            hoTen: defaultValue.hoiVienTen,
            soDienThoai: defaultValue.hoiVienSdt ?? null,
          },
          ...khachHangOptions,
        ]
      : khachCoDinh && !khachHangOptions.some((k) => k.id === khachCoDinh.id)
        ? [{ id: khachCoDinh.id, hoTen: khachCoDinh.hoTen, soDienThoai: khachCoDinh.soDienThoai ?? null },
           ...khachHangOptions]
        : khachHangOptions;
  const dsKhachChoDong = laKhachMoi
    ? [
        {
          id: ID_KHACH_MOI,
          hoTen: khachMoi.hoTen || t('hopDong.khachMoi.ten'),
          soDienThoai: khachMoi.soDienThoai || null,
        },
      ]
    : dsKhach;

  /* Lỗi ngày bắt đầu của từng dòng (backend: `items[i].requestedStartAt`) hiện ngay dưới dòng đó. */
  const loiNgay: Record<number, string> = {};
  for (const [khoa, thongDiep] of Object.entries(fieldErrors)) {
    const m = LOI_NGAY_DONG.exec(khoa);
    if (m) loiNgay[Number(m[1])] = thongDiep;
  }

  function handleSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    onSubmit({
      /* Đơn hàng gắn vào KHÁCH HÀNG. Form chọn thẳng khách, không đi qua hồ sơ hội viên —
         hồ sơ ấy là kết quả của hợp đồng, không phải điều kiện của nó. */
      customerId: laKhachMoi ? '' : khachHangId,
      khachMoi: laKhachMoi
        ? {
            hoTen: khachMoi.hoTen.trim(),
            soDienThoai: khachMoi.soDienThoai.trim(),
            email: khachMoi.email?.trim() || undefined,
            gioiTinh: khachMoi.gioiTinh || undefined,
            ngaySinh: khachMoi.ngaySinh || undefined,
            diaChi: khachMoi.diaChi?.trim() || undefined,
            cccd: khachMoi.cccd?.trim() || undefined,
            ngayCapCccd: khachMoi.ngayCapCccd || undefined,
            ...(duoi18
              ? {
                  giamHoHoTen: khachMoi.giamHoHoTen?.trim() || undefined,
                  giamHoQuanHe: khachMoi.giamHoQuanHe?.trim() || undefined,
                  giamHoSdt: khachMoi.giamHoSdt?.trim() || undefined,
                  giamHoCccd: khachMoi.giamHoCccd?.trim() || undefined,
                }
              : {}),
            nguonId: khachMoi.nguonId,
            nguonChiTietId: khachMoi.nguonChiTietId || undefined,
          }
        : undefined,
      hoiVienId: defaultValue?.hoiVienId,
      locationId,
      loaiHopDong,
      dong,
      khuyenMai: km,
      discountSource: gia.nguon,
      promotionId: idKmGui[0],
      promotionIds: idKmGui.length > 0 ? idKmGui : undefined,
      manualAmount: gia.apGiamTay ? soTienGiam : undefined,
      manualReason: gia.apGiamTay ? gia.lyDoGiam?.trim() : undefined,
      quoteDigest: preview.data?.quoteDigest,
      ghiChu: ghiChu.trim() || undefined,
      saleBanIds: saleOptions ? saleBanIds : undefined,
    });
  }

  const thieuKhach = laKhachMoi
    ? khachMoi.hoTen.trim() === '' || khachMoi.soDienThoai.trim() === '' || khachMoi.nguonId === ''
    : khachHangId === '';
  /* 31/10: hợp đồng bắt buộc có người bán — người lập (admin, lễ tân) không tự động là người bán. */
  const thieuNguoiBan = !!saleOptions && !nguoiBanTuyChon && saleBanIds.length === 0;
  const chanLuu =
    thieuNguoiBan ||
    thieuKhach ||
    locationId === '' ||
    dong.length === 0 ||
    previewInput === null ||
    preview.isFetching ||
    preview.isError ||
    !preview.data;


  /* CHUAN_UI §4: Enter chuyển ô, con trỏ vào ô đầu, lỗi máy chủ → về ô lỗi đầu, báo đang sửa dở. */
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);
  useFocusODau(formRef);
  useFocusLoiDau(formRef, fieldErrors && Object.keys(fieldErrors).length > 0 ? fieldErrors : null);
  const giaTriForm = { khachHangId, cheDoKhach, khachMoi, loaiHopDong, locationId, dong, gia, ghiChu, saleBanIds };
  const chuaLuu = useChuaLuu(giaTriForm, giaTriForm);
  useEffect(() => {
    onChuaLuu?.(chuaLuu);
  }, [chuaLuu, onChuaLuu]);
  useEffect(() => () => onChuaLuu?.(false), [onChuaLuu]);
  return (
    <form ref={formRef} onSubmit={handleSubmit} className="space-y-4" noValidate>
      {choKhachMoi ? (
        <div role="radiogroup" aria-label={t('hopDong.khachMoi.chonLoaiKhach')} className="flex gap-2">
          {(['co-san', 'moi'] as const).map((c) => (
            <Button
              key={c}
              type="button"
              size="sm"
              variant={cheDoKhach === c ? 'primary' : 'ghost'}
              role="radio"
              aria-checked={cheDoKhach === c}
              onClick={() => setCheDoKhach(c)}
            >
              {t(c === 'moi' ? 'hopDong.khachMoi.chon' : 'hopDong.khachMoi.coSan')}
            </Button>
          ))}
        </div>
      ) : null}

      {laKhachMoi ? (
        <fieldset className="space-y-3 rounded-control border border-line p-3">
          <legend className="px-1 text-sm font-semibold text-ink">{t('hopDong.khachMoi.tieuDe')}</legend>
          <p className="text-xs text-muted">{t('hopDong.khachMoi.moTa')}</p>
          <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
            <FormField
              label={t('chung.hoTen')}
              htmlFor={`${uid}-km-ten`}
              error={fieldErrors['newCustomer.fullName'] ?? fieldErrors.hoTen}
              required
            >
              <input
                id={`${uid}-km-ten`}
                className="field"
                value={khachMoi.hoTen}
                onChange={(e) => datKhachMoi('hoTen', e.target.value)}
              />
            </FormField>
            <FormField
              label={t('chung.dienThoai')}
              htmlFor={`${uid}-km-sdt`}
              error={fieldErrors['newCustomer.phone'] ?? fieldErrors.soDienThoai}
              required
            >
              <input
                id={`${uid}-km-sdt`}
                className="field"
                inputMode="tel"
                value={khachMoi.soDienThoai}
                onChange={(e) => datKhachMoi('soDienThoai', e.target.value)}
              />
            </FormField>
            <FormField
              label={t('chung.email')}
              htmlFor={`${uid}-km-email`}
              error={fieldErrors['newCustomer.email']}
            >
              <input
                id={`${uid}-km-email`}
                className="field"
                type="email"
                value={khachMoi.email ?? ''}
                onChange={(e) => datKhachMoi('email', e.target.value)}
              />
            </FormField>
            <FormField
              label={t('chung.ngaySinh')}
              htmlFor={`${uid}-km-ns`}
              error={fieldErrors['newCustomer.dateOfBirth']}
            >
              <NgayInput
                id={`${uid}-km-ns`}
                className="field"
                value={khachMoi.ngaySinh ?? ''}
                onChange={(e) => datKhachMoi('ngaySinh', e.target.value)}
              />
            </FormField>
            <FormField label={t('chung.gioiTinh')} htmlFor={`${uid}-km-gt`}>
              <select
                id={`${uid}-km-gt`}
                className="field"
                value={khachMoi.gioiTinh ?? ''}
                onChange={(e) => datKhachMoi('gioiTinh', e.target.value)}
              >
                <option value="">—</option>
                <option value="nam">{t('hoiVien.gioiTinh.nam')}</option>
                <option value="nu">{t('hoiVien.gioiTinh.nu')}</option>
                <option value="khac">{t('hoiVien.gioiTinh.khac')}</option>
              </select>
            </FormField>
            <FormField label={t('chung.diaChi')} htmlFor={`${uid}-km-dc`}>
              <input
                id={`${uid}-km-dc`}
                className="field"
                value={khachMoi.diaChi ?? ''}
                onChange={(e) => datKhachMoi('diaChi', e.target.value)}
              />
            </FormField>
            <FormField
              label={t('chung.cccd')}
              htmlFor={`${uid}-km-cccd`}
              error={fieldErrors['newCustomer.cccd']}
            >
              <input
                id={`${uid}-km-cccd`}
                className="field"
                maxLength={20}
                value={khachMoi.cccd ?? ''}
                onChange={(e) => datKhachMoi('cccd', e.target.value)}
              />
            </FormField>
            <FormField
              label={t('chung.ngayCapCccd')}
              htmlFor={`${uid}-km-ngay-cap`}
              error={fieldErrors['newCustomer.ngayCapCccd']}
            >
              <NgayInput
                id={`${uid}-km-ngay-cap`}
                className="field"
                value={khachMoi.ngayCapCccd ?? ''}
                onChange={(e) => datKhachMoi('ngayCapCccd', e.target.value)}
              />
            </FormField>
            {duoi18 ? (
              <fieldset className="space-y-3 rounded-card border border-line bg-warn-bg/50 p-3 sm:col-span-2">
                <legend className="px-1 text-sm font-semibold text-ink">{t('hopDong.khachMoi.giamHo')}</legend>
                <p className="text-xs text-warn-fg">{t('hopDong.khachMoi.giamHoGoiY')}</p>
                <div className="grid gap-3 sm:grid-cols-2">
                  {GUARDIAN_FIELDS.map((g) => (
                    <FormField key={g.khoa} label={t(`lead.hsmr.o.${g.nhan}`)} htmlFor={`${uid}-km-${g.khoa}`} error={fieldErrors[g.loi]}>
                      <input
                        id={`${uid}-km-${g.khoa}`}
                        className="field"
                        maxLength={g.toiDa}
                        inputMode={g.khoa === 'giamHoSdt' ? 'tel' : undefined}
                        placeholder={g.khoa === 'giamHoQuanHe' ? t('lead.hoSo.giamHoQuanHeGoiY') : undefined}
                        value={khachMoi[g.khoa] ?? ''}
                        onChange={(e) => datKhachMoi(g.khoa, e.target.value)}
                      />
                    </FormField>
                  ))}
                </div>
              </fieldset>
            ) : null}
            <FormField
              label={t('hopDong.khachMoi.nguonKhach')}
              htmlFor={`${uid}-km-nguon`}
              error={
                fieldErrors['newCustomer.sourceId'] ??
                fieldErrors.nguonId ??
                (danhMuc.isError ? t('hopDong.khachMoi.loiNguon') : undefined)
              }
              required
            >
              <select
                id={`${uid}-km-nguon`}
                className="field"
                value={khachMoi.nguonId}
                onChange={(e) =>
                  setKhachMoi((prev) => ({ ...prev, nguonId: e.target.value, nguonChiTietId: undefined }))
                }
              >
                <option value="">{t('hopDong.khachMoi.chonNguon')}</option>
                {dsNguon.map((n) => (
                  <option key={n.id} value={n.id}>
                    {n.ten}
                  </option>
                ))}
              </select>
            </FormField>
            {dsNguonChiTiet.length > 0 ? (
              <FormField label={t('hopDong.khachMoi.nguonChiTiet')} htmlFor={`${uid}-km-nct`}>
                <select
                  id={`${uid}-km-nct`}
                  className="field"
                  value={khachMoi.nguonChiTietId ?? ''}
                  onChange={(e) => datKhachMoi('nguonChiTietId', e.target.value || undefined)}
                >
                  <option value="">—</option>
                  {dsNguonChiTiet.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.ten}
                    </option>
                  ))}
                </select>
              </FormField>
            ) : null}
          </div>
        </fieldset>
      ) : khachCoDinh ? (
        <FormField label={t('chung.khachHang')} htmlFor={`${uid}-kh`}>
          <p id={`${uid}-kh`} className="field bg-surface text-ink">
            {khachCoDinh.hoTen}
            {khachCoDinh.soDienThoai ? ` · ${khachCoDinh.soDienThoai}` : ''}
          </p>
        </FormField>
      ) : (
        <>
          <FormField label={t('hopDong.timKhachHang')} htmlFor={`${uid}-tim`}>
            <input
              id={`${uid}-tim`}
              type="search"
              className="field"
              placeholder={t('hopDong.tenHoacSdt')}
              value={hoiVienSearch}
              onChange={(e) => onHoiVienSearchChange(e.target.value)}
            />
          </FormField>

          <FormField
            label={t('chung.khachHang')}
            htmlFor={`${uid}-kh`}
            error={fieldErrors.customerId ?? fieldErrors.hoiVienId}
            required
          >
            <select
              id={`${uid}-kh`}
              className="field"
              value={khachHangId}
              onChange={(e) => setKhachHangId(e.target.value)}
            >
              <option value="">{t('hopDong.chonKhachHang')}</option>
              {dsKhach.map((k) => (
                <option key={k.id} value={k.id}>
                  {k.hoTen}
                  {k.soDienThoai ? ` · ${k.soDienThoai}` : ''}
                </option>
              ))}
            </select>
          </FormField>

          {leadMo ? (
            <div
              role="alert"
              className="flex gap-2 rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg"
            >
              <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
              <div className="space-y-0.5">
                <p className="font-semibold">
                  {t('hopDong.leadDangMo.tieuDe', { giaiDoan: t(`lead.stage.${leadMo.giaiDoan}`) })}
                  {leadMo.locationTen ? ` · ${leadMo.locationTen}` : ''}
                  {leadMo.saleTen ? ` · ${t('hopDong.leadDangMo.sale', { ten: leadMo.saleTen })}` : ''}
                </p>
                <p className="text-xs">{t('hopDong.leadDangMo.moTa')}</p>
              </div>
            </div>
          ) : null}
        </>
      )}

      {/* Loại hợp đồng.

          Trước đây form không có bộ chọn nào và backend ghi cứng `new`, nên cột
          `contracts.contract_type` cùng phạm vi chương trình theo loại hợp đồng (D10) đều thành
          trang trí — bảy hợp đồng của lượt kiểm thử 25/09 đều là `new` (TYPE-05). */}
      <FormField
        label={t('hopDong.loaiHopDong')}
        htmlFor={`${uid}-loai`}
        error={fieldErrors.contractType}
        hint={loaiHopDong === 'extension' ? t('hopDong.loai.chiGoiPt') : undefined}
        required
      >
        <select
          id={`${uid}-loai`}
          className="field"
          value={loaiHopDong}
          onChange={(e) => setLoaiHopDong(e.target.value as LoaiHopDong)}
        >
          {LOAI_HOP_DONG.map((l) => (
            <option key={l} value={l}>
              {t(`hopDong.loai.${l}`)}
            </option>
          ))}
        </select>
      </FormField>

      <FormField
        label={t('chung.cauLacBo')}
        htmlFor={`${uid}-clb`}
        error={fieldErrors.locationId}
        required
      >
        <select
          id={`${uid}-clb`}
          className="field"
          value={locationId}
          onChange={(e) => setLocationId(e.target.value)}
        >
          {locations.map((l) => (
            <option key={l.id} value={l.id}>
              {l.name}
            </option>
          ))}
        </select>
      </FormField>

      <div className="space-y-1">
        <span className="text-sm font-medium text-ink">
          {t('hopDong.dongSanPham')} <span className="text-bad">*</span>
        </span>
        <DongSanPham
          dong={dong}
          sanPham={sanPham}
          khachHangId={khachChoDong}
          khachHangOptions={dsKhachChoDong}
          onChange={setDong}
          loiNgay={loiNgay}
          chiGoiPt={loaiHopDong === 'extension'}
          quaKm={dsKmChon
            .filter((k) => k.tangThang || k.tangNgay || k.tangBuoi)
            .map((k) => ({ tangThang: k.tangThang, tangNgay: k.tangNgay, tangBuoi: k.tangBuoi, sanPhamIds: k.sanPhamIds }))}
        />
      </div>

      <NguonGiamPanel
        gia={gia}
        onChange={setGia}
        khuyenMai={khuyenMaiApDung}
        giaNiemYet={giaNiemYet}
        preview={preview.data}
        duocGiamTay={
          coQuyenTaiClb(user, 'DISCOUNT_MANUAL', locationId)
          || coQuyenTaiClb(user, 'CONTRACT_DISCOUNT_MANUAL', locationId)
        }
        /* Backend không kiểm riêng quyền áp chương trình: ai lập được hợp đồng là áp được. Mã SRS là
           VOUCHER_APPLY (hồ sơ phiên đã suy từ ORDER_CREATE / CONTRACT_CREATE / SALES_WRITE, xem
           MaQuyenSrs); PROMOTION_APPLY là mã cũ chỉ cấp tay cho vài vai trò, nên chỉ dựa vào nó thì
           Quản lý / ADMIN chưa được cấp thấy ô khoá dù backend vẫn nhận. */
        duocApChuongTrinh={
          coQuyenTaiClb(user, 'PROMOTION_APPLY', locationId)
          || coQuyenTaiClb(user, 'VOUCHER_APPLY', locationId)
          || hasMinRole(user, 'manager')
        }
        fieldErrors={fieldErrors}
        disabled={submitting}
      />

      {/* Ngày bắt đầu / kết thúc nằm ở TỪNG DÒNG sản phẩm (DongSanPham): khách mua cùng lúc hội viên +
          PT thường không bắt đầu cùng ngày, và mỗi dòng sinh một gói có hạn riêng. */}

      {saleOptions ? (
        <SaleBanChon
          value={saleBanIds}
          onChange={setSaleBanIds}
          options={saleOptions}
          saleChinhId={saleChinh?.id}
          nhanSaleChinh={nhanSaleChinh}
          goiYTrong={nguoiBanTuyChon ? t('hopDong.saleBan.deTrong') : undefined}
          tenDaBiet={[...(defaultValue?.saleBan ?? []), ...(saleChinh ? [saleChinh] : [])]}
          error={fieldErrors.saleBanIds ?? (thieuNguoiBan ? t('hopDong.saleBan.batBuoc') : undefined)}
          disabled={submitting}
        />
      ) : null}

      <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={fieldErrors.ghiChu}>
        <textarea
          id={`${uid}-gc`}
          className="field min-h-16"
          value={ghiChu}
          onChange={(e) => setGhiChu(e.target.value)}
        />
      </FormField>

      {preview.isError ? (
        <div
          role="alert"
          className="space-y-1 rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg"
        >
          {(loiPreview.length > 0 ? loiPreview : [t('hopDong.gia.loi')]).map((dong) => (
            <p key={dong}>{dong}</p>
          ))}
        </div>
      ) : null}

      <BangGiaBackend
        preview={preview.data}
        dangTinh={preview.isFetching}
      />
      <BangPhanBoDong preview={preview.data} />

      {/* Lỗi lưu mà không ô nào nhận. Không có khối này thì một lời từ chối rõ ràng của
          backend (phiên bản giá hết hiệu lực, vượt trần, digest lệch…) biến mất hoàn toàn và
          người dùng chỉ thấy nút bấm không phản hồi. */}
      {loiChung.length > 0 ? (
        <div
          role="alert"
          className="space-y-1 rounded-control border border-bad/40 bg-pill-bad-bg px-3 py-2"
        >
          {loiChung.map((dong) => (
            <p key={dong} className="text-sm text-pill-bad-fg">
              {dong}
            </p>
          ))}
        </div>
      ) : null}

      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={chanLuu || submitting}>
          {submitting ? t('state.dangLuu') : (submitLabel ?? t('hopDong.luuBaoGia'))}
        </Button>
      </div>
    </form>
  );
}
