'use client';

import { useId, useState } from 'react';
import { Lock } from 'lucide-react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import {
  ROLE_KHOA,
  assignableRoles,
  canGrantAllLocations,
  canManageStaff,
  roleKhoa,
  type Role,
} from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { PHAM_VI_CLB, type DoiVaiTroInput, type NhanVien, type PhamViClb } from '../types';

/* Khối gán vai trò, nơi phân quyền 3 chiều hiện ra thành giao diện: danh sách
   chọn chỉ chứa vai trò thấp hơn hẳn người đang thao tác; không thao tác được
   người ở CLB ngoài phạm vi mình; ô tích "toàn hệ thống" chỉ bật cho Giám đốc.

   Đây chỉ là lớp ẩn/hiện, backend .NET vẫn phải tự kiểm tra đủ ba chiều. */

interface Props {
  nhanVien: NhanVien;
  actor: UserProfile;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  onSubmit: (input: DoiVaiTroInput) => void;
}

export function VaiTroPanel({ nhanVien, actor, fieldErrors = {}, submitting, onSubmit }: Props) {
  const t = useT();
  const uid = useId();
  const [vaiTro, setVaiTro] = useState<Role>(nhanVien.vaiTro as Role);
  /* V53: phạm vi CLB — theo cờ "Làm việc ở mọi CLB" của vai trò (màn Vai trò & quyền), hoặc ngoại lệ. */
  const phamViGoc: PhamViClb = nhanVien.phamViClb ?? 'theo-vai-tro';
  const [phamVi, setPhamVi] = useState<PhamViClb>(phamViGoc);

  /* actor.id là id TÀI KHOẢN (số, hợp đồng /auth/*), nhanVien.id là id nhân viên — so với
     taiKhoanId (chuỗi) sau khi đổi actor.id sang chuỗi. So thẳng số với chuỗi luôn cho false,
     nghĩa là người dùng tự sửa được vai trò của chính mình. */
  const laChinhMinh = nhanVien.taiKhoanId !== undefined && String(actor.id) === nhanVien.taiKhoanId;
  const duocSua =
    !laChinhMinh &&
    canManageStaff(actor, { role: nhanVien.vaiTro, locationId: nhanVien.locationId });
  const roles = assignableRoles(actor);
  const duocGanAllClub = canGrantAllLocations(actor);

  if (!duocSua) {
    return (
      <div className="space-y-2 rounded-control border border-line bg-brand-tint p-3">
        <div className="flex items-center gap-2 text-sm font-medium text-ink">
          <Lock className="h-4 w-4 text-muted" />
          {t('nhanVien.vaiTroHienTai', { vaiTro: t(roleKhoa(nhanVien.vaiTro)) })}
          {nhanVien.allLocations ? ` · ${t('chung.toanHeThong')}` : ''}
        </div>
        <p className="text-xs text-muted">
          {laChinhMinh ? t('nhanVien.khongTuDoiVaiTro') : t('nhanVien.khongDuThamQuyen')}
        </p>
      </div>
    );
  }

  const daDoi = vaiTro !== nhanVien.vaiTro || phamVi !== phamViGoc;

  return (
    <div className="space-y-3 rounded-control border border-line p-3">
      <FormField label={t('nhanVien.chucVu')} htmlFor={`${uid}-vt`} error={fieldErrors.vaiTro}>
        <select
          id={`${uid}-vt`}
          className="field"
          value={vaiTro}
          onChange={(e) => setVaiTro(e.target.value as Role)}
        >
          {roles.map((r) => (
            <option key={r} value={r}>
              {t(ROLE_KHOA[r])}
            </option>
          ))}
        </select>
      </FormField>

      <FormField
        label={t('nhanVien.phamViClb')}
        htmlFor={`${uid}-pv`}
        error={fieldErrors.phamViClb ?? fieldErrors.allLocations}
        hint={duocGanAllClub ? t('nhanVien.phamViClb.goiY') : t('nhanVien.chiGiamDocGanCo')}
      >
        <select
          id={`${uid}-pv`}
          className="field"
          value={phamVi}
          disabled={!duocGanAllClub}
          onChange={(e) => setPhamVi(e.target.value as PhamViClb)}
        >
          {PHAM_VI_CLB.map((p) => (
            <option key={p} value={p}>
              {p === 'theo-vai-tro'
                ? t('nhanVien.phamViClb.theo-vai-tro', {
                    hienTai: t(nhanVien.vaiTroMoiClb ? 'nhanVien.phamViClb.moiClbNgan' : 'nhanVien.phamViClb.clbGanNgan'),
                  })
                : t(`nhanVien.phamViClb.${p}`)}
            </option>
          ))}
        </select>
      </FormField>

      <Button
        size="sm"
        disabled={!daDoi || submitting}
        onClick={() => onSubmit({ vaiTro, phamViClb: phamVi })}
      >
        {submitting ? t('state.dangLuu') : t('nhanVien.luuVaiTro')}
      </Button>
    </div>
  );
}
