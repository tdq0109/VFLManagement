import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys, type DomainEvent } from '@/lib/query/keys';
import { nhanVienApi } from '../api';
import { nhanSuApi } from '../nhanSuApi';
import type {
  CaiDatHrInput,
  CongBuInput,
  DangKyOffInput,
  DonGiaInput,
  DonPhepInput,
  LuongInput,
  PhieuLuongInput,
  ProSkillInput,
  QuyetDinhInput,
} from '../nhanSuTypes';
import type { BoPhanInput, HangLoatInput } from '../types';

/* Lệnh ghi của màn Nhân sự. Cùng một khuôn: gọi API → invalidate nhánh bị ảnh
   hưởng → toast. Lỗi ProblemDetails không nuốt: màn đọc mutation.error để gắn
   vào ô nhập; useBaoLoiGhi báo lỗi chung. */

function useLenh<V, R>(
  goi: (vars: V) => Promise<R>,
  khoaThanhCong: string | ((kq: R, vars: V) => string | null),
  suKien: DomainEvent = 'nhanSuThayDoi',
) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (kq: R, vars: V) => {
        await invalidateAffected(qc, suKien);
        const khoa = typeof khoaThanhCong === 'function' ? khoaThanhCong(kq, vars) : khoaThanhCong;
        if (khoa) toast.ok(t(khoa));
      },
      onError: baoLoi,
    }),
  );
}

/* ─── Danh bạ ─── */

export function useHangLoat() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: HangLoatInput) => nhanVienApi.hangLoat(input),
      onSuccess: async (kq) => {
        await invalidateAffected(qc, 'nhanVienThayDoi');
        if (kq.boQua.length) toast.info(t('nhanSu.hangLoat.ketQuaBoQua', { ok: kq.thanhCong, bo: kq.boQua.length }));
        else toast.ok(t('nhanSu.hangLoat.ketQua', { ok: kq.thanhCong }));
      },
      onError: baoLoi,
    }),
  );
}

export function useTaoBoPhan() {
  return useLenh((input: BoPhanInput) => nhanVienApi.taoBoPhan(input), 'nhanSu.boPhan.daThem', 'boPhanThayDoi');
}

export function useSuaBoPhan() {
  return useLenh(
    (v: { id: string; input: BoPhanInput }) => nhanVienApi.suaBoPhan(v.id, v.input),
    'nhanSu.boPhan.daLuu',
    'boPhanThayDoi',
  );
}

export function useDatLuong() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (v: { id: string; input: LuongInput }) => nhanVienApi.datLuong(v.id, v.input),
      onSuccess: async (kq, v) => {
        qc.setQueryData(keys.nhanVien.luong(v.id), kq);
        await invalidateAffected(qc, 'nhanSuThayDoi');
        toast.ok(t('nhanSu.luong.daLuu'));
      },
      onError: baoLoi,
    }),
  );
}

/* ─── Nghỉ phép ─── */

export function useDangKyOff() {
  return useLenh(
    (input: DangKyOffInput) => nhanSuApi.dangKyOff(input),
    (kq) => (kq.daGui.length ? 'nhanSu.nghi.daGuiOff' : null),
  );
}

export function useTaoDonPhep() {
  return useLenh((input: DonPhepInput) => nhanSuApi.taoDonPhep(input), 'nhanSu.nghi.daGuiPhep');
}

export function useQuyetDinhDon() {
  return useLenh(
    (v: { id: string; input: QuyetDinhInput }) => nhanSuApi.quyetDinh(v.id, v.input),
    (_kq, v) => (v.input.quyetDinh === 'duyet' ? 'nhanSu.nghi.daDuyet' : 'nhanSu.nghi.daTuChoi'),
  );
}

export function useHuyDon() {
  return useLenh((id: string) => nhanSuApi.huyDon(id), 'nhanSu.nghi.daHuy');
}

export function useGhiCongBu() {
  return useLenh((input: CongBuInput) => nhanSuApi.ghiCongBu(input), 'nhanSu.congBu.daGhi');
}

export function useXoaCongBu() {
  return useLenh((id: string) => nhanSuApi.xoaCongBu(id), 'nhanSu.congBu.daXoa');
}

/* ─── Lương ─── */

export function useDatDonGia() {
  return useLenh(
    (v: { nhanVienId: string; input: DonGiaInput }) => nhanSuApi.datDonGia(v.nhanVienId, v.input),
    'nhanSu.lop.daLuuDonGia',
  );
}

export function useLuuPhieu() {
  return useLenh(
    (v: { id?: string; input: PhieuLuongInput }) =>
      v.id ? nhanSuApi.suaPhieu(v.id, v.input) : nhanSuApi.taoPhieu(v.input),
    'nhanSu.phieu.daLuu',
  );
}

export function useXoaPhieu() {
  return useLenh((id: string) => nhanSuApi.xoaPhieu(id), 'nhanSu.phieu.daXoa');
}

export function usePhatHanhPhieu() {
  return useLenh((id: string) => nhanSuApi.phatHanhPhieu(id), 'nhanSu.phieu.daPhatHanh');
}

/* ─── Pro Skill & cài đặt ─── */

export function useThemProSkill() {
  return useLenh((nhanVienId: string) => nhanSuApi.themProSkill(nhanVienId), 'nhanSu.proSkill.daThem');
}

export function useLuuProSkill() {
  return useLenh(
    (v: { nhanVienId: string; input: ProSkillInput }) => nhanSuApi.luuProSkill(v.nhanVienId, v.input),
    'nhanSu.proSkill.daLuu',
  );
}

export function useLuuCaiDat() {
  return useLenh((input: CaiDatHrInput) => nhanSuApi.luuCaiDat(input), 'nhanSu.caiDat.daLuu');
}
