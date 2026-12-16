'use client';

import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Eye, EyeOff, ShieldAlert } from 'lucide-react';
import { Button, ChonMot, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api';
import { keys } from '@/lib/query/keys';
import { nhanVienApi } from '@/features/nhan-vien/api';
import type { GanVaiTroClb, TaoTaiKhoanInput, VaiTroTaiKhoan } from '../types';
import { VaiTroPicker } from './VaiTroPicker';

/* Cấp một tài khoản mới.

   Mật khẩu chỉ đi MỘT CHIỀU: gõ ở đây, băm ở backend, không bao giờ đọc lại
   được. Màn nói rõ điều đó thay vì để người vận hành nghĩ có thể quay lại xem. */

const DAI_TOI_THIEU = 8;

/** "Rừng Cọ" → "quay.rungco": a club's desk account is named after the club. */
function tenDangNhapQuay(tenClb: string): string {
  const goc = tenClb
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/gi, 'd')
    .toLowerCase()
    .replace(/^(vfl|clb)\s+/, '')
    .replace(/[^a-z0-9]/g, '');
  return `quay.${goc}`;
}

interface Props {
  vaiTroKhaDung: VaiTroTaiKhoan[];
  clbKhaDung: Location[];
  /** Người đang thao tác có ACCOUNT_ROLE_ASSIGN không. */
  duocGanVaiTro: boolean;
  pending: boolean;
  fieldErrors?: Record<string, string>;
  onSubmit: (input: TaoTaiKhoanInput) => void;
  onCancel: () => void;
}

export function TaiKhoanForm({
  vaiTroKhaDung,
  clbKhaDung,
  duocGanVaiTro,
  pending,
  fieldErrors,
  onSubmit,
  onCancel,
}: Props) {
  const t = useT();

  const [dangNhap, setDangNhap] = useState('');
  const [matKhau, setMatKhau] = useState('');
  const [hienMatKhau, setHienMatKhau] = useState(false);
  const [nhanVienId, setNhanVienId] = useState('');
  const [vaiTroTenantIds, setVaiTroTenantIds] = useState<string[]>([]);
  const [vaiTroClb, setVaiTroClb] = useState<GanVaiTroClb[]>([]);
  /* V87: '' = personal account; a club id = the shared desk account of that club. */
  const [deskLocationId, setDeskLocationId] = useState('');
  const laQuay = deskLocationId !== '';

  /* Tải một lần (tối đa 200 người, như ChonNhanVien) — ô ChonMot tự lọc theo chữ gõ. */
  const nhanVien = useQuery({
    queryKey: keys.nhanVien.list({ cho: 'tai-khoan' }),
    queryFn: () => nhanVienApi.list({ page: 1, pageSize: 200 }),
  });

  const matKhauNgan = matKhau.length > 0 && matKhau.length < DAI_TOI_THIEU;
  const hopLe = dangNhap.trim().length > 0 && matKhau.length >= DAI_TOI_THIEU;
  const [loaiQuay, setLoaiQuay] = useState(false);
  const thieuClbQuay = loaiQuay && !laQuay;

  /* Cảnh báo, không chặn: tài khoản không vai trò vẫn là trạng thái hợp lệ —
     mở lối vào trước, phân quyền sau là quy trình có thật. Nhưng nó phải là một
     lựa chọn có ý thức, không phải hệ quả của việc bỏ trống một ô. */
  const khongVaiTro = !loaiQuay && vaiTroTenantIds.length === 0 && vaiTroClb.length === 0;

  const dsNhanVien = useMemo(() => nhanVien.data?.items ?? [], [nhanVien.data]);

  return (
    <form
      className="space-y-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (!hopLe || thieuClbQuay || pending) return;
        onSubmit(
          loaiQuay
            ? { dangNhap: dangNhap.trim(), matKhau, vaiTroTenantIds: [], vaiTroClb: [], deskLocationId }
            : {
                dangNhap: dangNhap.trim(),
                matKhau,
                nhanVienId: nhanVienId || undefined,
                vaiTroTenantIds: duocGanVaiTro ? vaiTroTenantIds : [],
                vaiTroClb: duocGanVaiTro ? vaiTroClb : [],
              },
        );
      }}
    >
      {/* V87: a desk account needs the reception role at its club, so only someone who assigns roles makes one. */}
      {duocGanVaiTro ? (
        <FormField label={t('taiKhoan.quay.loai')} htmlFor="tk-loai" hint={loaiQuay ? t('taiKhoan.quay.goiY') : undefined}>
          <select
            id="tk-loai"
            className="field"
            value={loaiQuay ? 'quay' : 'ca-nhan'}
            onChange={(e) => {
              setLoaiQuay(e.target.value === 'quay');
              setDeskLocationId('');
            }}
          >
            <option value="ca-nhan">{t('taiKhoan.quay.caNhan')}</option>
            <option value="quay">{t('taiKhoan.quay.nhan')}</option>
          </select>
        </FormField>
      ) : null}

      {loaiQuay ? (
        <FormField label={t('chung.clb')} htmlFor="tk-quay-clb" required error={fieldErrors?.deskLocationId}>
          <select
            id="tk-quay-clb"
            className="field"
            value={deskLocationId}
            onChange={(e) => {
              setDeskLocationId(e.target.value);
              /* Named after the club (15/12/2026); still editable. */
              const clb = clbKhaDung.find((c) => c.id === e.target.value);
              if (clb && !dangNhap.trim()) setDangNhap(tenDangNhapQuay(clb.shortName ?? clb.name));
            }}
          >
            <option value="">{t('taiKhoan.quay.chonClb')}</option>
            {clbKhaDung.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </select>
        </FormField>
      ) : null}

      <FormField
        label={t('taiKhoan.dangNhap')}
        htmlFor="tk-dang-nhap"
        required
        error={fieldErrors?.dangNhap}
        hint={t('taiKhoan.dangNhapGoiY')}
      >
        <input
          id="tk-dang-nhap"
          className="field"
          value={dangNhap}
          onChange={(e) => setDangNhap(e.target.value)}
          autoComplete="off"
          maxLength={254}
        />
      </FormField>

      <FormField
        label={t('taiKhoan.matKhau')}
        htmlFor="tk-mat-khau"
        required
        error={fieldErrors?.matKhau ?? (matKhauNgan ? t('taiKhoan.matKhauNgan') : undefined)}
        hint={t('taiKhoan.matKhauGoiY')}
      >
        <div className="flex gap-2">
          <input
            id="tk-mat-khau"
            className="field flex-1"
            type={hienMatKhau ? 'text' : 'password'}
            value={matKhau}
            onChange={(e) => setMatKhau(e.target.value)}
            autoComplete="new-password"
            maxLength={128}
          />
          <Button
            type="button"
            variant="ghost"
            onClick={() => setHienMatKhau((v) => !v)}
            aria-label={t(hienMatKhau ? 'taiKhoan.anMatKhau' : 'taiKhoan.hienMatKhau')}
          >
            {hienMatKhau ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
          </Button>
        </div>
      </FormField>

      {loaiQuay ? null : (
        <FormField
          label={t('taiKhoan.ganNhanVien')}
          htmlFor="tk-nhan-vien"
          error={fieldErrors?.nhanVienId}
          hint={t('taiKhoan.ganNhanVienGoiY')}
        >
          <ChonMot
            id="tk-nhan-vien"
            placeholder={t('taiKhoan.khongGanNhanVien')}
            coTheXoa
            giaTri={nhanVienId}
            onChange={(v) => setNhanVienId(v ?? '')}
            muc={dsNhanVien.map((nv) => ({
              giaTri: nv.id,
              nhan: `${nv.maNhanVien} — ${nv.hoTen}`,
              phu: nv.locationName ?? undefined,
            }))}
          />
        </FormField>
      )}

      {loaiQuay ? null : duocGanVaiTro ? (
        <VaiTroPicker
          vaiTroKhaDung={vaiTroKhaDung}
          clbKhaDung={clbKhaDung}
          giaTriTenant={vaiTroTenantIds}
          giaTriClb={vaiTroClb}
          onChangeTenant={setVaiTroTenantIds}
          onChangeClb={setVaiTroClb}
          disabled={pending}
        />
      ) : (
        /* Thiếu ACCOUNT_ROLE_ASSIGN thì vẫn mở được tài khoản, chỉ không gán được
           vai trò. Nói thẳng ra, thay vì hiện một ô chọn mà mọi lần lưu đều 403. */
        <p className="flex items-start gap-2 rounded-md border border-line bg-brand-tint p-3 text-sm text-muted">
          <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warn" />
          {t('taiKhoan.thieuQuyenGanVaiTro')}
        </p>
      )}

      {duocGanVaiTro && khongVaiTro ? (
        <p className="flex items-start gap-2 rounded-md border border-line bg-brand-tint p-3 text-xs text-muted">
          <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warn" />
          {t('taiKhoan.canhBaoKhongVaiTro')}
        </p>
      ) : null}

      <div className="flex justify-end gap-2 pt-2">
        <Button type="button" variant="ghost" onClick={onCancel} disabled={pending}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={!hopLe || thieuClbQuay || pending}>
          {t('taiKhoan.capTaiKhoan')}
        </Button>
      </div>
    </form>
  );
}
