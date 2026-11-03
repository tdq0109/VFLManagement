'use client';

import { useState } from 'react';
import { Search, Trash2 } from 'lucide-react';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Pill, QueryState, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { hoiVienApi } from '@/features/hoi-vien';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import {
  FACE_URL,
  LoiKhuonMat,
  NHIP_ANH_DANG_KY_MS,
  SO_ANH_DANG_KY,
  chupKhung,
  khuonMatApi,
  useCamera,
  type SoDoAnh,
} from '../khuonMat';

/* Đăng ký khuôn mặt cho một hội viên: chọn từ danh sách hội viên của CLB, gõ để lọc. Không dùng ô tìm
   của màn quầy: ô đó tìm ra một người là tự ghi lượt vào cửa, còn đăng ký thì không được trừ lượt. */

const KHOA_DANH_SACH = ['check-in', 'khuon-mat', 'hoi-vien'];
const SO_DONG = 30;

/** `id` là id KHÁCH HÀNG, không phải id hồ sơ hội viên: lượt vào cửa ghi theo khách. */
interface KhachChon {
  id: string;
  hoTen: string;
  maKhach: string;
}

function dongSoDo(s: SoDoAnh): string {
  if (s.diemThat === undefined) return `#${s.anh}: —`;
  return `#${s.anh}: ${s.diemThat >= 0 ? '+' : ''}${s.diemThat} · ${s.huong} · ${s.mat} · ${s.doSang}`;
}

export function DangKyKhuonMat({ locationId }: { locationId: string }) {
  const t = useT();
  const qc = useQueryClient();
  const [q, setQ] = useState('');
  const [khach, setKhach] = useState<KhachChon | null>(null);
  const [dongY, setDongY] = useState(false);
  const [dangChup, setDangChup] = useState<number | null>(null);
  const [baoCao, setBaoCao] = useState<{ ok: boolean; text: string; soDo: SoDoAnh[] } | null>(null);
  const { video, sanSang, loi: loiCamera } = useCamera(khach !== null);

  const ds = useQuery({ queryKey: KHOA_DANH_SACH, queryFn: khuonMatApi.danhSach, retry: false });
  const daCo = khach ? ds.data?.find((h) => h.khachIdErp === khach.id) : undefined;

  const tu = useDebouncedValue(q.trim(), 300);
  const hoiVien = useQuery({
    queryKey: [...KHOA_DANH_SACH, 'chon', locationId, tu],
    queryFn: () => hoiVienApi.list({ page: 1, pageSize: SO_DONG, search: tu || undefined, locationId }),
    placeholderData: keepPreviousData,
    enabled: khach === null,
  });
  const dong = hoiVien.data?.items ?? [];
  const tong = hoiVien.data?.total ?? 0;

  const chon = (k: KhachChon) => {
    setKhach(k);
    setDongY(false);
    setBaoCao(null);
  };

  const chup = async () => {
    const v = video.current;
    if (!khach || !v) return;
    const may = document.createElement('canvas');
    const anh: string[] = [];
    setBaoCao(null);
    try {
      for (let i = 1; i <= SO_ANH_DANG_KY; i++) {
        setDangChup(i);
        await new Promise((ok) => setTimeout(ok, NHIP_ANH_DANG_KY_MS));
        anh.push(chupKhung(v, may));
      }
      const kq = await khuonMatApi.dangKy(khach.id, khach.hoTen, anh);
      setBaoCao({ ok: true, text: t('checkIn.khuonMat.daDangKy', { ten: khach.hoTen, so: kq.soMau }), soDo: kq.soDo });
      void qc.invalidateQueries({ queryKey: KHOA_DANH_SACH });
    } catch (e) {
      setBaoCao({
        ok: false,
        text: e instanceof TypeError ? t('checkIn.khuonMat.khongKetNoi', { url: FACE_URL }) : (e as Error).message,
        soDo: e instanceof LoiKhuonMat ? e.soDo : [],
      });
    } finally {
      setDangChup(null);
    }
  };

  const xoa = async () => {
    if (!khach) return;
    try {
      await khuonMatApi.xoa(khach.id);
      toast.ok(t('checkIn.khuonMat.daXoa', { ten: khach.hoTen }));
      void qc.invalidateQueries({ queryKey: KHOA_DANH_SACH });
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  if (!khach) {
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
        {ds.isError ? (
          <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
            {t('checkIn.khuonMat.khongKetNoi', { url: FACE_URL })}
          </p>
        ) : null}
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
              const daDangKy = ds.data?.some((x) => x.khachIdErp === khachId);
              return (
                <li key={h.id}>
                  <button
                    type="button"
                    disabled={!khachId}
                    className="flex w-full items-center gap-3 px-3 py-2 text-left hover:bg-brand-soft disabled:cursor-not-allowed disabled:opacity-50"
                    onClick={() => khachId && chon({ id: khachId, hoTen: h.hoTen, maKhach: h.maHoiVien })}
                  >
                    <span className="min-w-0 flex-1">
                      <span className="block truncate font-medium text-ink">{h.hoTen}</span>
                      <span className="block text-xs text-muted">{[h.maHoiVien, h.soDienThoai].filter(Boolean).join(' · ')}</span>
                    </span>
                    {daDangKy ? <Pill tone="ok">{t('checkIn.khuonMat.daCoNhan')}</Pill> : null}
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

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <p className="min-w-0 truncate font-medium text-ink">
          {khach.hoTen}
          {khach.maKhach ? <span className="ml-2 text-xs font-normal text-muted">{khach.maKhach}</span> : null}
        </p>
        <Button variant="ghost" disabled={dangChup !== null} onClick={() => setKhach(null)}>
          {t('checkIn.khuonMat.chonKhac')}
        </Button>
      </div>

      {loiCamera ? (
        <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{t(loiCamera)}</p>
      ) : (
        <div className="relative aspect-[4/3] overflow-hidden rounded-control bg-ink">
          <video ref={video} className="absolute inset-0 h-full w-full -scale-x-100 object-cover" muted playsInline />
        </div>
      )}

      {daCo ? (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
          <span>{t('checkIn.khuonMat.daCo', { so: daCo.soMau })}</span>
          <Button variant="ghost" disabled={dangChup !== null} onClick={() => void xoa()}>
            <Trash2 className="h-4 w-4" aria-hidden />
            {t('checkIn.khuonMat.xoa')}
          </Button>
        </div>
      ) : null}

      <label className="flex items-start gap-2 text-xs text-ink">
        <input type="checkbox" className="mt-0.5" checked={dongY} onChange={(e) => setDongY(e.target.checked)} />
        <span>{t('checkIn.khuonMat.dongY')}</span>
      </label>

      <Button className="w-full" disabled={!dongY || !sanSang || dangChup !== null} onClick={() => void chup()}>
        {dangChup !== null ? t('checkIn.khuonMat.dangChup', { i: dangChup, tong: SO_ANH_DANG_KY }) : t('checkIn.khuonMat.chup', { tong: SO_ANH_DANG_KY })}
      </Button>

      {baoCao ? (
        <div className={`rounded-control px-3 py-2 text-sm ${baoCao.ok ? 'bg-pill-ok-bg text-pill-ok-fg' : 'bg-pill-bad-bg text-pill-bad-fg'}`}>
          <p>{baoCao.text}</p>
          {baoCao.soDo.length > 0 ? (
            <pre className="mt-1 whitespace-pre-wrap text-[11px]">{baoCao.soDo.map(dongSoDo).join('\n')}</pre>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}
