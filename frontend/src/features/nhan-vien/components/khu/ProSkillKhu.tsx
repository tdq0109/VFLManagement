'use client';

import { useMemo, useState } from 'react';
import { Plus, Search } from 'lucide-react';
import { Button, QueryState } from '@/components/ui';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { useProSkill } from '../../hooks/useNhanSu';
import { useThemProSkill } from '../../hooks/useNhanSuMutations';
import { khopTim } from '../../nhanSu';
import { HANG_HLV } from '../../nhanSuTypes';
import { ProSkillDrawer } from '../pro-skill/ProSkillDrawer';
import { TheHlv } from '../pro-skill/TheHlv';

/* Khu "Pro Skill HLV" — hồ sơ chuyên môn của HLV / Coach (theo commercial-console).

   Bản cũ là một bảng dài + form sửa chen giữa trang. Ở đây: lưới thẻ HLV (ảnh,
   hạng, loại HLV, chuyên sâu) để nhìn là nhận ra người; bấm thẻ mở ngăn hồ sơ —
   đọc như một trang profile, "Sửa" mới hiện form. Thêm HLV = chọn người trong
   danh bạ chưa có hồ sơ. Đơn giá dạy chỉ hiện với người xem được lương. */

export function ProSkillKhu() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const q = useProSkill(locationId);
  const them = useThemProSkill();

  const [tim, setTim] = useState('');
  const [loai, setLoai] = useState('');
  const [hang, setHang] = useState('');
  const [nguoiThem, setNguoiThem] = useState('');
  const [mo, setMo] = useState<string | null>(null);

  const d = q.data;
  const tenLoai = useMemo(() => new Map((d?.loaiHlv ?? []).map((l) => [l.ma, l.ten])), [d]);
  const ds = useMemo(
    () =>
      (d?.hoSo ?? [])
        .filter((p) => khopTim(tim, p.nhanVien.hoTen, p.nhanVien.bietDanh, p.nhanVien.maNhanVien))
        .filter((p) => !loai || p.loaiHlv.includes(loai))
        .filter((p) => !hang || (hang === 'none' ? !p.hang : p.hang === hang))
        .sort((a, b) => a.nhanVien.hoTen.localeCompare(b.nhanVien.hoTen, 'vi')),
    [d, tim, loai, hang],
  );

  function themHlv() {
    if (!nguoiThem) return;
    them.mutate(nguoiThem, {
      onSuccess: (p) => {
        setNguoiThem('');
        setMo(p.nhanVien.id);
      },
    });
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <label className="relative">
            <span className="sr-only">{t('nhanSu.ps.tim')}</span>
            <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
            <input
              type="search"
              className="field w-60 pl-8"
              placeholder={t('nhanSu.ps.tim')}
              value={tim}
              onChange={(e) => setTim(e.target.value)}
            />
          </label>
          <select aria-label={t('nhanSu.ps.loaiHlv')} className="field w-52" value={loai} onChange={(e) => setLoai(e.target.value)}>
            <option value="">{t('nhanSu.ps.moiLoai')}</option>
            {(d?.loaiHlv ?? []).map((l) => (
              <option key={l.ma} value={l.ma}>
                {l.ten}
              </option>
            ))}
          </select>
          <select aria-label={t('nhanSu.ps.hang')} className="field w-40" value={hang} onChange={(e) => setHang(e.target.value)}>
            <option value="">{t('nhanSu.ps.moiHang')}</option>
            {HANG_HLV.map((h) => (
              <option key={h} value={h}>
                {h}
              </option>
            ))}
            <option value="none">{t('nhanSu.ps.chuaXepHang')}</option>
          </select>
        </div>
        {d?.themDuoc ? (
          <div className="flex items-center gap-2">
            <select
              aria-label={t('nhanSu.ps.chonNguoiThem')}
              className="field w-64"
              value={nguoiThem}
              onChange={(e) => setNguoiThem(e.target.value)}
            >
              <option value="">{t('nhanSu.ps.chonNguoiThem')}</option>
              {d.chuaCo.map((n) => (
                <option key={n.id} value={n.id}>
                  {n.maNhanVien} · {n.hoTen}
                </option>
              ))}
            </select>
            <Button onClick={themHlv} disabled={!nguoiThem || them.isPending}>
              <Plus className="h-4 w-4" aria-hidden />
              {t('nhanSu.ps.them')}
            </Button>
          </div>
        ) : null}
      </div>

      <QueryState
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        onRetry={() => void q.refetch()}
        isEmpty={ds.length === 0}
        emptyText={d?.hoSo.length ? t('nhanSu.ps.khongKhop') : t('nhanSu.ps.trong')}
      >
        <p className="text-xs text-muted">{t('nhanSu.ps.dem', { so: ds.length, tong: d?.hoSo.length ?? 0 })}</p>
        <ul className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {ds.map((p) => (
            <li key={p.nhanVien.id}>
              <TheHlv p={p} tenLoai={tenLoai} onMo={() => setMo(p.nhanVien.id)} />
            </li>
          ))}
        </ul>
      </QueryState>

      <ProSkillDrawer nhanVienId={mo} loaiHlv={d?.loaiHlv ?? []} onClose={() => setMo(null)} />
    </div>
  );
}
