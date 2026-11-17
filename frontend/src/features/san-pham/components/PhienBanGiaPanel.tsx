'use client';

import { useState } from 'react';
import { History } from 'lucide-react';
import { Button, ConfirmDialog, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, money } from '@/lib/format';
import { usePhienBanGia } from '../hooks/useSanPham';
import { useXoaPhienBanNhap } from '../hooks/useSanPhamMutations';
import type { SanPham, TrangThaiPhienBan } from '../types';

/* PRD-02 — lịch sử phiên bản giá của một sản phẩm.

   Đổi giá là sinh phiên bản mới, không sửa bản cũ: đơn và hợp đồng đã bán chụp
   lại phiên bản lúc bán (BR-36). Giá lên lịch cho ngày sau là bản Nháp — nó tự
   có hiệu lực từ 00:00 ngày đó; bỏ được khi chưa tới ngày. */

const TONE: Record<TrangThaiPhienBan, 'ok' | 'warn' | 'default'> = {
  'dang-hieu-luc': 'ok',
  nhap: 'warn',
  'het-hieu-luc': 'default',
};

export function PhienBanGiaPanel({ sanPham, duocSua }: { sanPham: SanPham; duocSua: boolean }) {
  const t = useT();
  const ds = usePhienBanGia(sanPham.id);
  const xoa = useXoaPhienBanNhap();
  const [hoiXoa, setHoiXoa] = useState(false);

  return (
    <section className="space-y-2">
      <h3 className="flex items-center gap-1.5 text-sm font-semibold text-muted">
        <History className="h-4 w-4 text-brand" aria-hidden />
        {t('sanPham.phienBan.tieuDe')}
      </h3>

      {sanPham.phienBanNhap ? (
        <div className="flex items-center justify-between gap-3 rounded-control border border-warn/40 bg-warn/10 px-3 py-2 text-sm">
          <span className="text-ink">
            {t('sanPham.phienBan.lichDoiGia', {
              soTien: money(sanPham.phienBanNhap.giaNiemYet),
              ngay: fmtDate(sanPham.phienBanNhap.hieuLucTu),
            })}
          </span>
          {duocSua ? (
            <Button
              size="sm"
              variant="ghost"
              disabled={xoa.isPending}
              onClick={() => setHoiXoa(true)}
            >
              {t('sanPham.phienBan.boNhap')}
            </Button>
          ) : null}
          <ConfirmDialog
            open={hoiXoa}
            onOpenChange={setHoiXoa}
            title={t('sanPham.phienBan.boNhap')}
            description={t('sanPham.phienBan.lichDoiGia', {
              soTien: money(sanPham.phienBanNhap.giaNiemYet),
              ngay: fmtDate(sanPham.phienBanNhap.hieuLucTu),
            })}
            confirmLabel={t('sanPham.phienBan.boNhap')}
            danger
            pending={xoa.isPending}
            onConfirm={() =>
              xoa.mutate(
                { id: sanPham.id, versionId: sanPham.phienBanNhap!.id },
                { onSuccess: () => setHoiXoa(false) },
              )
            }
          />
        </div>
      ) : null}

      {ds.isLoading ? (
        <p className="text-xs text-muted">{t('state.dangTai')}</p>
      ) : ds.data && ds.data.length > 0 ? (
        <ul className="divide-y divide-line rounded-control border border-line">
          {ds.data.map((pb) => (
            <li key={pb.id} className="flex items-center justify-between gap-3 px-3 py-2">
              <span className="min-w-0">
                <span className="block text-sm text-ink">
                  {t('sanPham.phienBan.so', { so: pb.soPhienBan })} · {money(pb.giaNiemYet)}
                </span>
                <span className="block text-xs text-muted">
                  {pb.hieuLucDen
                    ? t('sanPham.phienBan.tuDen', { tu: pb.hieuLucTu, den: pb.hieuLucDen })
                    : t('sanPham.phienBan.tu', { tu: pb.hieuLucTu })}
                  {pb.soDongDon > 0 ? ` · ${t('sanPham.phienBan.daBan', { so: pb.soDongDon })}` : ''}
                </span>
              </span>
              <Pill tone={TONE[pb.trangThai]}>{t(`sanPham.phienBan.trangThai.${pb.trangThai}`)}</Pill>
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}
