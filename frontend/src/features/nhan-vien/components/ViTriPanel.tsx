'use client';

import { useState } from 'react';
import { Briefcase, Plus, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { canActInLocation } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { useDanhMucNhanVien } from '../hooks/useNhanVienDetail';
import type { DoiViTriInput, NhanVien } from '../types';

/* Vị trí công việc tại CLB (Sale, PT, CSKH, Giáo viên…) — khác chức vụ.

   Một người giữ được nhiều vị trí ở nhiều CLB. Vị trí quyết định người đó hiện
   ở danh sách Sale / HLV nào của màn Lead và được cộng vào đội nào ở phần Hiệu
   suất bán hàng. Lưu = thay toàn bộ danh sách; bỏ một vị trí thì backend đóng
   hiệu lực (giữ lịch sử) chứ không xoá. */

interface Props {
  nhanVien: NhanVien;
  actor: UserProfile;
  locations: Location[];
  duocSua: boolean;
  submitting?: boolean;
  fieldErrors?: Record<string, string>;
  onSubmit: (input: DoiViTriInput) => void;
}

interface Dong {
  viTriId: string;
  locationId: string;
}

export function ViTriPanel({ nhanVien, actor, locations, duocSua, submitting, fieldErrors = {}, onSubmit }: Props) {
  const t = useT();
  const [sua, setSua] = useState(false);
  const [dong, setDong] = useState<Dong[]>([]);
  const danhMuc = useDanhMucNhanVien(sua);
  /* Chỉ gán vào CLB mình phụ trách — chiều 2 của phân quyền. */
  const clbDuocChon = locations.filter((l) => canActInLocation(actor, l.id));

  function batDauSua() {
    setDong(nhanVien.viTri.map((v) => ({ viTriId: v.viTriId, locationId: v.locationId })));
    setSua(true);
  }

  if (!sua) {
    return (
      <div className="space-y-2">
        {nhanVien.viTri.length ? (
          <ul className="flex flex-wrap gap-1.5">
            {nhanVien.viTri.map((v) => (
              <li
                key={v.id}
                className="inline-flex items-center gap-1 rounded-full bg-pill-bg px-2 py-0.5 text-xs font-semibold text-pill-fg"
              >
                <Briefcase className="h-3 w-3" aria-hidden />
                {v.ten}
                <span className="font-normal">· {v.locationName ?? v.locationId}</span>
              </li>
            ))}
          </ul>
        ) : (
          <p className="text-sm text-muted">{t('nhanVien.chuaCoViTri')}</p>
        )}
        {duocSua ? (
          <Button size="sm" variant="ghost" onClick={batDauSua}>
            {t('nhanVien.suaViTri')}
          </Button>
        ) : null}
      </div>
    );
  }

  const trung = new Set<string>();
  const coTrung = dong.some((d) => {
    const k = `${d.viTriId}|${d.locationId}`;
    if (trung.has(k)) return true;
    trung.add(k);
    return false;
  });
  const thieu = dong.some((d) => !d.viTriId || !d.locationId);

  return (
    <div className="space-y-2 rounded-control border border-line p-3">
      {dong.map((d, i) => (
        <div key={i} className="flex items-center gap-2">
          <select
            aria-label={t('nhanVien.viTri')}
            className="field flex-1"
            value={d.viTriId}
            onChange={(e) => setDong((ds) => ds.map((x, j) => (j === i ? { ...x, viTriId: e.target.value } : x)))}
          >
            <option value="">{t('nhanVien.chonViTri')}</option>
            {(danhMuc.data?.viTri ?? []).map((v) => (
              <option key={v.id} value={v.id}>
                {v.ten}
              </option>
            ))}
          </select>
          <select
            aria-label={t('chung.cauLacBo')}
            className="field flex-1"
            value={d.locationId}
            onChange={(e) => setDong((ds) => ds.map((x, j) => (j === i ? { ...x, locationId: e.target.value } : x)))}
          >
            <option value="">{t('nhanVien.chonClb')}</option>
            {clbDuocChon.map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={() => setDong((ds) => ds.filter((_, j) => j !== i))}
            aria-label={t('chung.xoa')}
            className="rounded-control p-1.5 text-muted hover:bg-pill-bad-bg hover:text-bad"
          >
            <Trash2 className="h-4 w-4" aria-hidden />
          </button>
          {fieldErrors[`viTri.${i}.viTriId`] || fieldErrors[`viTri.${i}.locationId`] ? (
            <span className="text-xs text-bad">
              {fieldErrors[`viTri.${i}.viTriId`] ?? fieldErrors[`viTri.${i}.locationId`]}
            </span>
          ) : null}
        </div>
      ))}
      <button
        type="button"
        onClick={() => setDong((ds) => [...ds, { viTriId: '', locationId: nhanVien.locationId }])}
        className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline"
      >
        <Plus className="h-3.5 w-3.5" aria-hidden />
        {t('nhanVien.themViTri')}
      </button>
      {coTrung ? <p className="text-xs text-bad">{t('nhanVien.viTriTrung')}</p> : null}
      <div className="flex justify-end gap-2 pt-1">
        <Button size="sm" variant="ghost" onClick={() => setSua(false)}>
          {t('action.huy')}
        </Button>
        <Button
          size="sm"
          disabled={submitting || coTrung || thieu}
          onClick={() => onSubmit({ viTri: dong })}
        >
          {submitting ? t('state.dangLuu') : t('action.luu')}
        </Button>
      </div>
    </div>
  );
}

