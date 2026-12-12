'use client';

import { Pagination, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { DongSanPhamMan } from '../gia';
import type { CheDoXemSanPham } from '../types';
import { SanPhamGrid } from './SanPhamGrid';
import { SanPhamTable } from './SanPhamTable';

/* Khung danh sách: bảng hoặc lưới thẻ, cộng chân trang đếm tổng và chuyển
   trang. Tách khỏi màn để hai kiểu xem dùng chung đúng một khung. */

interface Props {
  cheDoXem: CheDoXemSanPham;
  rows: DongSanPhamMan[];
  total: number;
  page: number;
  pageCount: number;
  onPage: (p: number) => void;
  kichThuoc?: number;
  onKichThuoc?: (n: number) => void;
  isLoading: boolean;
  isError: boolean;
  error: unknown;
  onRetry: () => void;
  dangLoc: boolean;
  hienClb: boolean;
  activeId: string | null;
  onOpen: (id: string) => void;
  /** S-15: row selection for bulk changes (table view only). */
  chon?: { ids: readonly string[]; onChange: (ids: string[]) => void };
}

export function SanPhamDanhSach(p: Props) {
  const t = useT();

  return (
    <div className="overflow-hidden rounded-card border border-line bg-surface shadow-card">
      <QueryState
        kieu="bang"
        isLoading={p.isLoading}
        isError={p.isError}
        error={p.error}
        onRetry={p.onRetry}
        isEmpty={p.rows.length === 0}
        emptyText={p.dangLoc ? t('sanPham.khongKhopBoLoc') : t('sanPham.danhMucTrong')}
      >
        {p.cheDoXem === 'bang' ? (
          <SanPhamTable
            rows={p.rows}
            hienClb={p.hienClb}
            activeId={p.activeId}
            onRowClick={p.onOpen}
            chon={p.chon}
          />
        ) : (
          <SanPhamGrid rows={p.rows} hienClb={p.hienClb} activeId={p.activeId} onOpen={p.onOpen} />
        )}
      </QueryState>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-line px-4 py-2 text-xs text-muted">
        <span>{t('sanPham.tongSo', { so: p.total })}</span>
        <Pagination
          page={p.page}
          pageCount={p.pageCount}
          onPageChange={p.onPage}
          tongSo={p.total}
          kichThuoc={p.kichThuoc}
          onKichThuoc={p.onKichThuoc}
          className="text-xs"
        />
      </div>
    </div>
  );
}
