'use client';

import { useId, useState, type ReactNode } from 'react';
import { ConfirmDialog } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import type { Location } from '@/lib/api/types';
import type { UserProfile } from '@/lib/auth/types';
import { useDoiTrangThaiNhanVien, useDoiVaiTro, useDoiViTri } from '../../hooks/useNhanVienMutations';
import { NHAN_VIEN_STATUS_KHOA, NHAN_VIEN_STATUS_ORDER, type NhanVien, type NhanVienStatus } from '../../types';
import { VaiTroPanel } from '../VaiTroPanel';
import { ViTriPanel } from '../ViTriPanel';

/* Tab "Công việc & quyền": vị trí công việc tại CLB (ViTriPanel), chức vụ +
   cờ toàn hệ thống (VaiTroPanel), trạng thái làm việc. Ba khối, mỗi khối một
   dòng mô tả ngắn. Chuyển sang "Đã nghỉ việc" hỏi lại vì khoá luôn tài khoản
   đăng nhập. Backend chỉ cho người cấp cao hơn hẳn và không tự sửa mình. */

interface Props {
  nv: NhanVien;
  actor: UserProfile;
  duocSua: boolean;
  locations: Location[];
}

function Khoi({ tieuDe, moTa, children }: { tieuDe: string; moTa?: string; children: ReactNode }) {
  return (
    <section className="space-y-2">
      <div>
        <h3 className="text-sm font-semibold text-ink">{tieuDe}</h3>
        {moTa ? <p className="text-xs text-muted">{moTa}</p> : null}
      </div>
      {children}
    </section>
  );
}

const loiO = (err: unknown) => (err instanceof ApiError ? err.fieldErrors : undefined);

export function TabCongViec({ nv, actor, duocSua, locations }: Props) {
  const t = useT();
  const uid = useId();
  const viTriMut = useDoiViTri();
  const vaiTroMut = useDoiVaiTro();
  const trangThaiMut = useDoiTrangThaiNhanVien();
  const [hoiNghi, setHoiNghi] = useState(false);

  function doiTrangThai(trangThai: NhanVienStatus) {
    trangThaiMut.mutate({ id: nv.id, trangThai }, { onSuccess: () => setHoiNghi(false) });
  }

  return (
    <div className="space-y-5">
      <Khoi tieuDe={t('nhanVien.viTriCongViec')} moTa={t('nhanSu.ds.viTriMoTa')}>
        <ViTriPanel
          key={nv.viTri.map((v) => v.id).join(',')}
          nhanVien={nv}
          actor={actor}
          locations={locations}
          duocSua={duocSua}
          submitting={viTriMut.isPending}
          fieldErrors={loiO(viTriMut.error)}
          onSubmit={(input) => {
            viTriMut.reset();
            viTriMut.mutate({ id: nv.id, input });
          }}
        />
      </Khoi>

      <Khoi tieuDe={t('nhanVien.phanQuyen')} moTa={t('nhanSu.ds.chucVuMoTa')}>
        <VaiTroPanel
          key={`${nv.vaiTro}|${nv.allLocations}`}
          nhanVien={nv}
          actor={actor}
          fieldErrors={loiO(vaiTroMut.error)}
          submitting={vaiTroMut.isPending}
          onSubmit={(input) => {
            vaiTroMut.reset();
            vaiTroMut.mutate({ id: nv.id, input });
          }}
        />
      </Khoi>

      {duocSua ? (
        <Khoi tieuDe={t('chung.trangThai')}>
          <div className="max-w-xs">
            <label htmlFor={`${uid}-tt`} className="sr-only">
              {t('chung.doiTrangThai')}
            </label>
            <select
              id={`${uid}-tt`}
              className="field"
              value={nv.trangThai}
              disabled={trangThaiMut.isPending}
              onChange={(e) => {
                const moi = e.target.value as NhanVienStatus;
                if (moi === nv.trangThai) return;
                if (moi === 'da-nghi') setHoiNghi(true);
                else doiTrangThai(moi);
              }}
            >
              {NHAN_VIEN_STATUS_ORDER.map((s) => (
                <option key={s} value={s}>
                  {t(NHAN_VIEN_STATUS_KHOA[s])}
                </option>
              ))}
            </select>
          </div>
        </Khoi>
      ) : null}

      <ConfirmDialog
        open={hoiNghi}
        onOpenChange={setHoiNghi}
        danger
        pending={trangThaiMut.isPending}
        title={t('nhanSu.ds.nghiViecHoi', { ten: nv.hoTen })}
        description={t('nhanSu.ds.ngungGiaiThich')}
        confirmLabel={t('nhanSu.ds.ngungLam')}
        onConfirm={() => doiTrangThai('da-nghi')}
      />
    </div>
  );
}
