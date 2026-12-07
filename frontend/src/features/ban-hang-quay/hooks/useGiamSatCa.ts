import { useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { banHangQuayApi } from '../api';
import type { BoLocGiamSat } from '../types';

/* Toàn bộ phần gọi API của màn Giám sát ca. Component chỉ nhận props và vẽ. */

/** Danh sách ca theo bộ lọc server: ngày, CLB, thu ngân, trạng thái.

    Riêng "chỉ ca cần chú ý" lọc ở client, vì nó là kết luận của hàm thuần
    chuYCuaCa() và hai bên không được có hai định nghĩa khác nhau. */
export function useDanhSachCa(boLoc: BoLocGiamSat, batDau = true) {
  /* chiCanChuY không nằm trong khoá cache: nó không đổi dữ liệu tải về, chỉ
     đổi cách hiển thị. Đưa vào là mỗi lần tích/bỏ tích lại gọi mạng một lần. */
  const khoaLoc = {
    tuNgay: boLoc.tuNgay,
    denNgay: boLoc.denNgay,
    locationId: boLoc.locationId,
    thuNganId: boLoc.thuNganId,
    trangThai: boLoc.trangThai,
  };

  return useQuery({
    queryKey: keys.banHangQuay.danhSachCa(khoaLoc),
    queryFn: () => banHangQuayApi.danhSachCa(khoaLoc),
    enabled: batDau,
    /* Ca đang mở là trạng thái đang chạy — người giám sát mở màn ra là muốn
       thấy số của lúc này, không phải số của 5 phút trước. */
    staleTime: 15_000,
  });
}

/** Một ngày làm việc của quầy: mọi ca trong ngày + trạng thái chốt. Thu ngân
    gọi được cho CLB của mình, khác useDanhSachCa vốn cần cấp leader. */
/** V73: monthly summary saved by the system (null until the 1st of the next month). */
export function useMonthSummary(locationId: string | undefined, month: string) {
  return useQuery({
    queryKey: keys.banHangQuay.monthSummary(locationId ?? '', month),
    queryFn: () => banHangQuayApi.monthSummary(locationId as string, month),
    enabled: Boolean(locationId) && /^\d{4}-\d{2}$/.test(month),
  });
}

export function useNgayLamViec(ngay: string, locationId: string | undefined) {
  return useQuery({
    queryKey: keys.banHangQuay.ngayLamViec(ngay, locationId ?? ''),
    queryFn: () => banHangQuayApi.ngayLamViec(ngay, locationId as string),
    enabled: Boolean(locationId),
    /* Ngày đang chạy thì số còn đổi — đừng để người ta xác nhận số cũ. */
    staleTime: 0,
  });
}
