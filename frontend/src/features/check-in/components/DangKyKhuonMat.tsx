'use client';

import { useState } from 'react';
import { Search } from 'lucide-react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { hoiVienApi } from '@/features/hoi-vien';
import { FormDangKyKhuonMat, useHoSo, type NguoiDangKy } from '@/features/thiet-bi-khuon-mat';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';

/* Đăng ký khuôn mặt cho một hội viên tại quầy: chọn từ danh sách hội viên của CLB, gõ để lọc. Không dùng ô tìm
   của màn quầy: ô đó tìm ra một người là tự ghi lượt vào cửa, còn đăng ký thì không được trừ lượt.

   Phần chụp / đồng ý / gửi là form CHUNG với màn Máy khuôn mặt (V62): CRM giữ ảnh + đồng ý, đẩy xuống máy cửa
   và sang webcam quầy — đăng ký một lần, quét được ở cả hai nơi. */

const KHOA_DANH_SACH = ['check-in', 'khuon-mat', 'hoi-vien'];
const SO_DONG = 30;

export function DangKyKhuonMat({ locationId }: { locationId: string }) {
  const t = useT();
  const [q, setQ] = useState('');
  const [nguoi, setNguoi] = useState<NguoiDangKy | null>(null);
  const hoSo = useHoSo({ locationId });
  const daCo = new Set((hoSo.data ?? []).filter((h) => h.trangThai === 'active' && h.loaiNguoi === 'khach').map((h) => h.nguoiId));

  const tu = useDebouncedValue(q.trim(), 300);
  const hoiVien = useQuery({
    queryKey: [...KHOA_DANH_SACH, 'chon', locationId, tu],
    queryFn: () => hoiVienApi.list({ page: 1, pageSize: SO_DONG, search: tu || undefined, locationId }),
    placeholderData: keepPreviousData,
    enabled: nguoi === null,
  });
  const dong = hoiVien.data?.items ?? [];
  const tong = hoiVien.data?.total ?? 0;

  if (nguoi) {
    return (
      <div className="space-y-3">
        <div className="flex justify-end">
          <Button variant="ghost" onClick={() => setNguoi(null)}>
            {t('checkIn.khuonMat.chonKhac')}
          </Button>
        </div>
        <FormDangKyKhuonMat key={nguoi.id} nguoi={nguoi} locationId={locationId} />
      </div>
    );
  }

  return (
    <div className="space-y-3">
      <div className="relative">
        <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
        <input
          autoFocus
          className="field w-full pl-9"
          value={q}
          onChange={(e) => setQ(e.target.value)}
          placeholder={t('checkIn.khuonMat.timHoiVien')}
          aria-label={t('checkIn.khuonMat.timHoiVien')}
        />
      </div>
      <QueryState
        isLoading={hoiVien.isLoading}
        isError={hoiVien.isError}
        error={hoiVien.error}
        isEmpty={dong.length === 0}
        emptyText={t('checkIn.khuonMat.khongCoHoiVien')}
        onRetry={() => void hoiVien.refetch()}
      >
        <ul className="max-h-72 divide-y divide-line overflow-y-auto rounded-control border border-line">
          {dong.map((h) => {
            const khachId = h.customerId;
            return (
              <li key={h.id}>
                <button
                  type="button"
                  disabled={!khachId}
                  className="flex w-full items-center gap-3 px-3 py-2 text-left hover:bg-brand-soft disabled:cursor-not-allowed disabled:opacity-50"
                  onClick={() => khachId && setNguoi({ loai: 'khach', id: khachId, ten: h.hoTen, phu: h.maHoiVien })}
                >
                  <span className="min-w-0 flex-1">
                    <span className="block truncate font-medium text-ink">{h.hoTen}</span>
                    <span className="block text-xs text-muted">{[h.maHoiVien, h.soDienThoai].filter(Boolean).join(' · ')}</span>
                  </span>
                  {khachId && daCo.has(khachId) ? <Pill tone="ok">{t('checkIn.khuonMat.daCoNhan')}</Pill> : null}
                </button>
              </li>
            );
          })}
        </ul>
        {tong > dong.length ? (
          <p className="mt-2 text-xs text-muted">{t('checkIn.khuonMat.conNua', { hien: dong.length, tong })}</p>
        ) : null}
      </QueryState>
    </div>
  );
}
