'use client';

import { useId, useState } from 'react';
import { Eye, EyeOff, KeyRound } from 'lucide-react';
import { Button, Card, FormField, Pill, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { useDoiMatKhauCuaToi, useTaiKhoanCuaToi } from './hooks';
import { MAT_KHAU_TOI_DA, MAT_KHAU_TOI_THIEU, type TaiKhoanCuaToi } from './types';

/* "Tài khoản của tôi" — mọi nhân viên đã đăng nhập.

   Xem thông tin tài khoản của chính mình (không sửa: định danh nằm ở hồ sơ nhân viên, vai trò do
   quản trị gán) và tự đổi mật khẩu. Đổi mật khẩu cần mật khẩu hiện tại; đổi xong phiên này giữ
   nguyên, mọi thiết bị khác bị đăng xuất. Quên mật khẩu thì nhờ quản trị đặt lại ở màn Tài khoản. */

function Dong({ nhan, children }: { nhan: string; children: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[9rem_1fr] gap-2 py-1.5 text-sm">
      <span className="text-muted">{nhan}</span>
      <span className="min-w-0 break-words text-ink">{children}</span>
    </div>
  );
}

export function TaiKhoanCuaToiScreen() {
  const t = useT();
  const tk = useTaiKhoanCuaToi();

  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Card>
        <h2 className="mb-2 text-sm font-semibold text-ink">{t('taiKhoanCuaToi.thongTin')}</h2>
        <QueryState isLoading={tk.isLoading} isError={tk.isError} error={tk.error} onRetry={() => void tk.refetch()}>
          {tk.data ? <ThongTin tk={tk.data} /> : null}
        </QueryState>
      </Card>
      <Card>
        <DoiMatKhauForm />
      </Card>
    </div>
  );
}

function ThongTin({ tk }: { tk: TaiKhoanCuaToi }) {
  const t = useT();
  return (
    <div className="divide-y divide-line">
      <Dong nhan={t('taiKhoanCuaToi.dangNhap')}>{tk.dangNhap}</Dong>
      <Dong nhan={t('taiKhoanCuaToi.hoTen')}>{tk.hoTen ?? '—'}</Dong>
      <Dong nhan={t('taiKhoanCuaToi.maNhanVien')}>{tk.maNhanVien ?? t('taiKhoanCuaToi.chuaGanNhanVien')}</Dong>
      <Dong nhan={t('taiKhoanCuaToi.email')}>{tk.email ?? '—'}</Dong>
      <Dong nhan={t('taiKhoanCuaToi.soDienThoai')}>{tk.soDienThoai ?? '—'}</Dong>
      <Dong nhan={t('taiKhoanCuaToi.doanhNghiep')}>
        {tk.doanhNghiep ?? '—'}
        {tk.maDoanhNghiep ? <span className="text-muted"> · {tk.maDoanhNghiep}</span> : null}
      </Dong>
      <Dong nhan={t('taiKhoanCuaToi.vaiTroCongTy')}>
        {tk.vaiTroCongTy.length === 0 ? (
          <span className="text-muted">{t('taiKhoanCuaToi.khong')}</span>
        ) : (
          <span className="flex flex-wrap gap-1">
            {tk.vaiTroCongTy.map((v) => (
              <Pill key={v.ma}>{v.ten}</Pill>
            ))}
          </span>
        )}
      </Dong>
      <Dong nhan={t('taiKhoanCuaToi.vaiTroTheoClb')}>
        {tk.vaiTroTheoClb.length === 0 ? (
          <span className="text-muted">{t('taiKhoanCuaToi.khong')}</span>
        ) : (
          <span className="block space-y-1">
            {tk.vaiTroTheoClb.map((c) => (
              <span key={c.locationId} className="flex flex-wrap items-center gap-1">
                <span className="text-muted">{c.locationTen}:</span>
                {c.vaiTro.map((v) => (
                  <Pill key={v.ma}>{v.ten}</Pill>
                ))}
              </span>
            ))}
          </span>
        )}
      </Dong>
      <Dong nhan={t('taiKhoanCuaToi.dangNhapGanNhat')}>
        {tk.dangNhapGanNhat ? fmtDateTime(tk.dangNhapGanNhat) : '—'}
      </Dong>
      <Dong nhan={t('taiKhoanCuaToi.taoLuc')}>{tk.taoLuc ? fmtDateTime(tk.taoLuc) : '—'}</Dong>
      <p className="pt-2 text-xs text-muted">{t('taiKhoanCuaToi.goiYSua')}</p>
    </div>
  );
}

function DoiMatKhauForm() {
  const t = useT();
  const uid = useId();
  const doi = useDoiMatKhauCuaToi();
  const [cu, setCu] = useState('');
  const [moi, setMoi] = useState('');
  const [nhapLai, setNhapLai] = useState('');
  const [hien, setHien] = useState(false);

  const loiServer = doi.error instanceof ApiError ? doi.error.fieldErrors : {};
  const loiMoi =
    moi.length > 0 && moi.length < MAT_KHAU_TOI_THIEU
      ? t('taiKhoanCuaToi.loi.ngan', { so: MAT_KHAU_TOI_THIEU })
      : moi.length > 0 && cu.length > 0 && moi === cu
        ? t('taiKhoanCuaToi.loi.trungCu')
        : loiServer.matKhauMoi;
  const loiNhapLai = nhapLai.length > 0 && nhapLai !== moi ? t('taiKhoanCuaToi.loi.khongKhop') : undefined;
  const sanSang =
    cu.length > 0 && moi.length >= MAT_KHAU_TOI_THIEU && moi.length <= MAT_KHAU_TOI_DA && moi !== cu && nhapLai === moi;
  const kieu = hien ? 'text' : 'password';

  function gui(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!sanSang) return;
    doi.mutate(
      { matKhauCu: cu, matKhauMoi: moi },
      {
        onSuccess: () => {
          setCu('');
          setMoi('');
          setNhapLai('');
        },
      },
    );
  }

  return (
    <VungNhap>
    <form onSubmit={gui} className="space-y-3" noValidate autoComplete="off">
      <div className="flex items-center justify-between gap-2">
        <h2 className="text-sm font-semibold text-ink">{t('taiKhoanCuaToi.doiMatKhau')}</h2>
        <Button type="button" variant="ghost" size="sm" onClick={() => setHien((h) => !h)}
          aria-label={hien ? t('taiKhoanCuaToi.anMatKhau') : t('taiKhoanCuaToi.hienMatKhau')}>
          {hien ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
        </Button>
      </div>
      <FormField label={t('taiKhoanCuaToi.matKhauCu')} htmlFor={`${uid}-cu`} error={loiServer.matKhauCu} required>
        <input id={`${uid}-cu`} type={kieu} className="field" autoComplete="current-password"
          maxLength={MAT_KHAU_TOI_DA} value={cu} onChange={(e) => setCu(e.target.value)} />
      </FormField>
      <FormField label={t('taiKhoanCuaToi.matKhauMoi')} htmlFor={`${uid}-moi`} error={loiMoi}
        hint={t('taiKhoanCuaToi.goiYMatKhau', { so: MAT_KHAU_TOI_THIEU })} required>
        <input id={`${uid}-moi`} type={kieu} className="field" autoComplete="new-password"
          maxLength={MAT_KHAU_TOI_DA} value={moi} onChange={(e) => setMoi(e.target.value)} />
      </FormField>
      <FormField label={t('taiKhoanCuaToi.nhapLai')} htmlFor={`${uid}-lai`} error={loiNhapLai} required>
        <input id={`${uid}-lai`} type={kieu} className="field" autoComplete="new-password"
          maxLength={MAT_KHAU_TOI_DA} value={nhapLai} onChange={(e) => setNhapLai(e.target.value)} />
      </FormField>
      <p className="text-xs text-muted">{t('taiKhoanCuaToi.thuHoiPhienKhac')}</p>
      <div className="flex justify-end">
        <Button type="submit" disabled={!sanSang || doi.isPending}>
          <KeyRound className="h-4 w-4" />
          {doi.isPending ? t('state.dangLuu') : t('taiKhoanCuaToi.doiMatKhau')}
        </Button>
      </div>
    </form>
    </VungNhap>
  );
}
