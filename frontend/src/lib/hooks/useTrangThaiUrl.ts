'use client';

import { useCallback, useEffect, useMemo, useState } from 'react';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useDebouncedValue } from './useDebouncedValue';

/* Trạng thái danh sách nằm trên URL (CHUAN_UI.md §5): trang, số dòng, sắp xếp,
   bộ lọc. F5, quay lại từ màn chi tiết, gửi đường dẫn cho người khác đều giữ
   nguyên chỗ đang xem.

   ```tsx
   const { current } = useLocationScope();
   const ds = useTrangThaiUrl({ phamVi: current, loc: { search: '', trangThai: '' } });
   useQuery({ queryKey: [..., ds.trang, ds.kichThuoc, ds.loc, ds.sapXep], ... });
   <Pagination page={ds.trang} pageCount={...} onPageChange={ds.doiTrang}
     tongSo={data.total} kichThuoc={ds.kichThuoc} onKichThuoc={ds.doiKichThuoc} />
   ```

   Tham số trên URL: `trang`, `pv` (phạm vi của số trang), `soDong`, `sx`, và
   đúng tên các khoá trong `loc`. Giá trị bằng mặc định thì không ghi lên URL.

   Đổi phạm vi (CLB trên thanh trên) → về trang 1: số trang chỉ có hiệu lực khi
   `pv` trên URL khớp phạm vi hiện tại, nên không cần effect đặt lại — tránh một
   nhịp vẽ trang 3 của CLB mới rồi mới nhảy về trang 1 (lý do của
   useTrangTheoPhamVi trước đây). Đổi bộ lọc / sắp xếp / số dòng cũng về trang 1.

   Số dòng mỗi trang còn được nhớ theo màn (localStorage): vào lại màn không có
   `soDong` trên URL thì dùng lựa chọn lần trước. */

export type GiaTriLoc = Record<string, string>;

interface TuyChon<L extends GiaTriLoc> {
  /** Đổi giá trị này thì danh sách là danh sách khác → về trang 1. Thường là CLB đang chọn. */
  phamVi?: string;
  /** Bộ lọc và giá trị mặc định (chuỗi rỗng = không lọc). Khai báo thành HẰNG ngoài
      component — object viết thẳng trong JSX đổi danh tính mỗi lần vẽ. */
  loc?: L;
  /** Sắp xếp mặc định, vd. 'ngayTao,giam'. */
  sapXep?: string;
  kichThuocMacDinh?: number;
}

const CHO_PHEP = [20, 50, 100];
const KHOA_NHO = 'vfl.soDong:';

function docNho(pathname: string): number | null {
  try {
    const n = Number(window.localStorage.getItem(KHOA_NHO + pathname));
    return CHO_PHEP.includes(n) ? n : null;
  } catch {
    return null;
  }
}

function ghiNho(pathname: string, n: number) {
  try {
    window.localStorage.setItem(KHOA_NHO + pathname, String(n));
  } catch {
    /* Trình duyệt chặn bộ nhớ: bỏ qua, chỉ mất phần "nhớ lựa chọn". */
  }
}

export function useTrangThaiUrl<L extends GiaTriLoc = GiaTriLoc>({
  phamVi = '',
  loc: locMacDinh,
  sapXep: sapXepMacDinh = '',
  kichThuocMacDinh = 20,
}: TuyChon<L> = {}) {
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();

  const trangUrl = Number(params.get('trang')) || 1;
  const trang = params.get('pv') === phamVi && trangUrl > 1 ? Math.trunc(trangUrl) : 1;

  const soDongUrl = Number(params.get('soDong'));
  const kichThuoc = CHO_PHEP.includes(soDongUrl) ? soDongUrl : kichThuocMacDinh;
  const sapXep = params.get('sx') ?? sapXepMacDinh;

  const khoaLoc = useMemo(() => Object.keys(locMacDinh ?? {}), [locMacDinh]);
  const chuoiLoc = khoaLoc.map((k) => `${k}=${params.get(k) ?? ''}`).join('&');
  const loc = useMemo(() => {
    const ra = { ...(locMacDinh ?? {}) } as L;
    for (const k of khoaLoc) {
      const v = params.get(k);
      if (v !== null) (ra as GiaTriLoc)[k] = v;
    }
    return ra;
    // chuoiLoc gói đúng phần params mà loc phụ thuộc — đổi tham số khác không tạo object mới.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [chuoiLoc, locMacDinh, khoaLoc]);

  /** Ghi các thay đổi lên URL (replace, không thêm lịch sử, không cuộn trang). */
  const ghi = useCallback(
    (doi: Record<string, string | number | null>) => {
      const moi = new URLSearchParams(params.toString());
      /* null = bỏ khỏi URL (về mặc định). Chuỗi rỗng vẫn ghi (`?tuNgay=`): bộ lọc có mặc định khác rỗng
         (vd. từ đầu tháng) mà người dùng bỏ trống thì phải nhớ được là "không giới hạn". */
      for (const [k, v] of Object.entries(doi)) {
        if (v === null) moi.delete(k);
        else moi.set(k, String(v));
      }
      const qs = moi.toString();
      router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false });
    },
    [params, pathname, router],
  );

  /* Vào màn không có soDong trên URL → dùng số dòng đã nhớ lần trước. */
  useEffect(() => {
    if (params.get('soDong')) return;
    const nho = docNho(pathname);
    if (nho && nho !== kichThuocMacDinh) ghi({ soDong: nho });
  }, [params, pathname, kichThuocMacDinh, ghi]);

  const doiTrang = useCallback(
    (p: number) => ghi(p > 1 ? { trang: p, pv: phamVi || null } : { trang: null, pv: null }),
    [ghi, phamVi],
  );

  const doiKichThuoc = useCallback(
    (n: number) => {
      ghiNho(pathname, n);
      ghi({ soDong: n === kichThuocMacDinh ? null : n, trang: null, pv: null });
    },
    [ghi, pathname, kichThuocMacDinh],
  );

  /** Đổi một phần bộ lọc (giữ các khoá khác) và về trang 1. `them.sapXep` đổi luôn sắp xếp
      trong CÙNG một lần ghi (null = về mặc định) — hai lần ghi liền nhau thì lần sau đè lần trước. */
  const doiLoc = useCallback(
    (doi: Partial<L>, them?: { sapXep?: string | null }) => {
      const ghiLen: Record<string, string | null> = { trang: null, pv: null };
      for (const [k, v] of Object.entries(doi)) {
        ghiLen[k] = v === undefined || v === (locMacDinh as GiaTriLoc | undefined)?.[k] ? null : String(v);
      }
      if (them && 'sapXep' in them) {
        ghiLen.sx = them.sapXep === null || them.sapXep === sapXepMacDinh ? null : (them.sapXep ?? null);
      }
      ghi(ghiLen);
    },
    [ghi, locMacDinh, sapXepMacDinh],
  );

  const doiSapXep = useCallback(
    (sx: string) => ghi({ sx: sx === sapXepMacDinh ? null : sx, trang: null, pv: null }),
    [ghi, sapXepMacDinh],
  );

  /** Bỏ mọi bộ lọc về mặc định (giữ số dòng). */
  const xoaLoc = useCallback(() => {
    const ghiLen: Record<string, null> = { trang: null, pv: null, sx: null };
    for (const k of khoaLoc) ghiLen[k] = null;
    ghi(ghiLen);
  }, [ghi, khoaLoc]);

  return { trang, kichThuoc, sapXep, loc, doiTrang, doiKichThuoc, doiLoc, doiSapXep, xoaLoc };
}

/**
 * Ô tìm kiếm gắn với một khoá lọc trên URL: chữ gõ giữ tại chỗ (không mất chữ
 * khi gõ nhanh / gõ bằng bộ gõ), 300ms sau lần gõ cuối mới ghi lên URL.
 *
 * ```tsx
 * const [chu, setChu] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
 * <input type="search" className="field" value={chu} onChange={(e) => setChu(e.target.value)} />
 * ```
 */
export function useOTimUrl(giaTriUrl: string, ghi: (giaTri: string) => void, treMs = 300) {
  const [chu, setChu] = useState(giaTriUrl);
  const [urlTruoc, setUrlTruoc] = useState(giaTriUrl);
  const tre = useDebouncedValue(chu, treMs);

  /* URL đổi từ nơi khác (Bỏ lọc, quay lại trang trước) → ô hiện theo URL. */
  if (giaTriUrl !== urlTruoc) {
    setUrlTruoc(giaTriUrl);
    /* So với bản đã cắt khoảng trắng: dừng gõ sau dấu cách không bị xoá mất dấu cách. */
    if (giaTriUrl !== tre.trim()) setChu(giaTriUrl);
  }

  useEffect(() => {
    if (tre.trim() !== giaTriUrl) ghi(tre.trim());
    // Chỉ chạy khi chữ đã ngừng gõ; ghi / giaTriUrl đổi không phải là lần gõ mới.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tre]);

  return [chu, setChu] as const;
}
