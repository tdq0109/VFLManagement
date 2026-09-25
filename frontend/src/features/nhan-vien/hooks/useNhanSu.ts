import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { nhanVienApi } from '../api';
import { nhanSuApi } from '../nhanSuApi';
import type { DonNghiParams, LuongParams } from '../nhanSuTypes';

/* Truy vấn đọc của màn Nhân sự ngoài danh bạ. Component không gọi API trực tiếp.
   `enabled` để tab chưa mở thì chưa tải. */

export function useCaiDatHr(enabled = true) {
  return useQuery({ queryKey: keys.nhanSu.caiDat, queryFn: () => nhanSuApi.caiDat(), enabled, staleTime: 5 * 60_000 });
}

export function useLuongNhanVien(id: string, enabled: boolean) {
  return useQuery({ queryKey: keys.nhanVien.luong(id), queryFn: () => nhanVienApi.luong(id), enabled });
}

export function useChoDuyet(enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.choDuyet,
    queryFn: () => nhanSuApi.choDuyet(),
    enabled,
    refetchInterval: 60_000,
  });
}

export function useDonNghi(params: DonNghiParams, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.donNghi(params),
    queryFn: () => nhanSuApi.donNghi(params),
    enabled,
    placeholderData: keepPreviousData,
  });
}

/** Số dư phép năm + công bù. id rỗng = chính mình. */
export function useSoDuNghi(nhanVienId: string, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.soDuNghi(nhanVienId || 'toi'),
    queryFn: () => nhanSuApi.soDuNghi(nhanVienId || undefined),
    enabled,
  });
}

export function useTongHopCongBu(locationId: string | undefined, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.congBu(locationId),
    queryFn: () => nhanSuApi.tongHopCongBu(locationId),
    enabled,
  });
}

export function useSoCongBu(nhanVienId: string | null) {
  return useQuery({
    queryKey: keys.nhanSu.soCongBu(nhanVienId ?? ''),
    queryFn: () => nhanSuApi.soCongBu(nhanVienId as string),
    enabled: nhanVienId !== null,
  });
}

export function useBhxh(locationId: string | undefined, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.bhxh({ locationId }),
    queryFn: () => nhanSuApi.bhxh(locationId),
    enabled,
    placeholderData: keepPreviousData,
  });
}

export function useLuongCoBan(params: LuongParams, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.luongCoBan(params),
    queryFn: () => nhanSuApi.luongCoBan(params),
    enabled,
    placeholderData: keepPreviousData,
  });
}

export function useHoaHong(params: LuongParams, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.hoaHong(params),
    queryFn: () => nhanSuApi.hoaHong(params),
    enabled,
    placeholderData: keepPreviousData,
  });
}

export function useLuongLop(params: LuongParams, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.luongLop(params),
    queryFn: () => nhanSuApi.luongLop(params),
    enabled,
    placeholderData: keepPreviousData,
  });
}

export function useDanhSachPhieu(ky: string, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.phieu(ky),
    queryFn: () => nhanSuApi.danhSachPhieu(ky),
    enabled,
    placeholderData: keepPreviousData,
  });
}

export function useChiTietPhieu(id: string | null) {
  return useQuery({
    queryKey: keys.nhanSu.chiTietPhieu(id ?? ''),
    queryFn: () => nhanSuApi.chiTietPhieu(id as string),
    enabled: id !== null,
  });
}

export function useProSkill(locationId: string | undefined, enabled = true) {
  return useQuery({
    queryKey: keys.nhanSu.proSkill(locationId),
    queryFn: () => nhanSuApi.proSkill(locationId),
    enabled,
  });
}
