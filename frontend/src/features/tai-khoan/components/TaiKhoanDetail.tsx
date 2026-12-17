'use client';

import { useState } from 'react';
import { KeyRound, Lock, LockOpen, ShieldAlert } from 'lucide-react';
import { Button, FormField, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api';
import type { DoiVaiTroTaiKhoanInput, GanVaiTroClb, TaiKhoan, VaiTroTaiKhoan } from '../types';
import { QuyenRiengPanel } from './QuyenRiengPanel';
import { VaiTroPicker } from './VaiTroPicker';

/* Chi tiết một tài khoản: phân quyền, khoá/mở và đặt lại mật khẩu.

   Ba việc, ba quyền khác nhau ở backend (ACCOUNT_ROLE_ASSIGN / ACCOUNT_MANAGE),
   nên màn nhận ba cờ chứ không một cờ "được sửa". Ẩn nút không phải cơ chế bảo
   vệ — backend kiểm lại — nhưng hiện một nút mà mọi lần bấm đều 403 cũng không
   phải trải nghiệm đúng. */

const DAI_TOI_THIEU = 8;

interface Props {
  taiKhoan: TaiKhoan;
  vaiTroKhaDung: VaiTroTaiKhoan[];
  clbKhaDung: Location[];
  duocGanVaiTro: boolean;
  duocQuanLy: boolean;
  /** Đây có phải tài khoản của chính người đang xem không. */
  laChinhMinh: boolean;
  pending: boolean;
  onLuuVaiTro: (input: DoiVaiTroTaiKhoanInput) => void;
  onDoiTrangThai: (dangHoatDong: boolean) => void;
  onDatLaiMatKhau: (matKhauMoi: string) => void;
}

export function TaiKhoanDetail({
  taiKhoan,
  vaiTroKhaDung,
  clbKhaDung,
  duocGanVaiTro,
  duocQuanLy,
  laChinhMinh,
  pending,
  onLuuVaiTro,
  onDoiTrangThai,
  onDatLaiMatKhau,
}: Props) {
  const t = useT();

  /* State khởi tạo MỘT LẦN từ prop, không đồng bộ lại bằng useEffect.

     Việc nạp lại khi backend trả bản mới do bên gọi lo, bằng `key` dựng từ chính
     danh sách vai trò của máy chủ (xem TaiKhoanScreen): component được gắn lại
     đúng lúc dữ liệu máy chủ đổi, và KHÔNG bị gắn lại trong lúc người dùng đang
     tích chọn. Một `useEffect` phụ thuộc `taiKhoan` làm được cùng việc nhưng phải
     setState trong effect, tức là dựng thêm một vòng render sau mỗi lần dữ liệu
     tới. */
  const [vaiTroTenantIds, setVaiTroTenantIds] = useState<string[]>(() =>
    taiKhoan.vaiTroTenant.map((vt) => vt.id),
  );
  const [vaiTroClb, setVaiTroClb] = useState<GanVaiTroClb[]>(() =>
    taiKhoan.vaiTroClb.map((clb) => ({
      locationId: clb.locationId,
      vaiTroIds: clb.vaiTro.map((vt) => vt.id),
    })),
  );
  const [matKhauMoi, setMatKhauMoi] = useState('');
  const [moDatLaiMatKhau, setMoDatLaiMatKhau] = useState(false);

  const matKhauHopLe = matKhauMoi.length >= DAI_TOI_THIEU;

  return (
    <div className="space-y-5">
      <section className="space-y-2">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-lg font-semibold text-ink">{taiKhoan.dangNhap}</span>
          <Pill tone={taiKhoan.dangHoatDong ? 'ok' : 'bad'}>
            {taiKhoan.dangHoatDong ? t('taiKhoan.dangHoatDong') : t('taiKhoan.daKhoaNhan')}
          </Pill>
          {laChinhMinh ? <Pill tone="warn">{t('taiKhoan.chinhMinh')}</Pill> : null}
        </div>
        <dl className="grid grid-cols-2 gap-x-4 gap-y-1 text-sm">
          <dt className="text-muted">{t('taiKhoan.nguoiDung')}</dt>
          <dd className="text-ink">
            {taiKhoan.deskLocationId
              ? t('taiKhoan.quay.nhan')
              : (taiKhoan.nhanVienTen ?? t('taiKhoan.khongGanNhanVien'))}
          </dd>
          <dt className="text-muted">{t('chung.clb')}</dt>
          <dd className="text-ink">{taiKhoan.locationName ?? '—'}</dd>
          <dt className="text-muted">{t('taiKhoan.lanDangNhapCuoi')}</dt>
          <dd className="text-ink">
            {taiKhoan.lanDangNhapCuoi
              ? new Date(taiKhoan.lanDangNhapCuoi).toLocaleString('vi-VN')
              : t('taiKhoan.chuaDangNhap')}
          </dd>
          <dt className="text-muted">{t('taiKhoan.ngayTao')}</dt>
          <dd className="text-ink">
            {taiKhoan.ngayTao ? new Date(taiKhoan.ngayTao).toLocaleDateString('vi-VN') : '—'}
          </dd>
        </dl>
      </section>

      <section className="space-y-3 border-t border-line pt-4">
        <h3 className="text-sm font-semibold text-ink">{t('taiKhoan.phanQuyen')}</h3>
        {duocGanVaiTro && !laChinhMinh ? (
          <>
            <VaiTroPicker
              vaiTroKhaDung={vaiTroKhaDung}
              clbKhaDung={clbKhaDung}
              giaTriTenant={vaiTroTenantIds}
              giaTriClb={vaiTroClb}
              onChangeTenant={setVaiTroTenantIds}
              onChangeClb={setVaiTroClb}
              disabled={pending}
            />
            <div className="flex justify-end">
              <Button
                disabled={pending}
                onClick={() => onLuuVaiTro({ vaiTroTenantIds, vaiTroClb })}
              >
                {t('taiKhoan.luuVaiTro')}
              </Button>
            </div>
          </>
        ) : (
          <>
            <div className="flex flex-wrap gap-1">
              {taiKhoan.vaiTroTenant.map((vt) => (
                <Pill key={vt.id}>{vt.ten}</Pill>
              ))}
              {taiKhoan.vaiTroClb.flatMap((clb) =>
                clb.vaiTro.map((vt) => (
                  <Pill key={`${clb.locationId}-${vt.id}`} tone="warn">
                    {clb.locationName} · {vt.ten}
                  </Pill>
                )),
              )}
              {taiKhoan.vaiTroTenant.length === 0 && taiKhoan.vaiTroClb.length === 0 ? (
                <span className="text-xs text-bad">{t('taiKhoan.chuaCoVaiTro')}</span>
              ) : null}
            </div>
            <p className="flex items-start gap-2 text-xs text-muted">
              <ShieldAlert className="mt-0.5 h-3.5 w-3.5 shrink-0 text-warn" />
              {/* Hai lý do khác nhau, hai câu khác nhau: thiếu quyền là chuyện của
                  cấu hình, còn tự đổi vai trò của mình là điều backend từ chối
                  (SELF_ROLE_CHANGE) dù quyền có đủ. */}
              {/* KHÔNG dùng `thieuQuyenGanVaiTro` ở đây: câu đó nói "vẫn cấp được tài khoản",
                  đúng khi đang đứng trong form TẠO (phải có ACCOUNT_MANAGE mới mở được), nhưng
                  sai ở màn chi tiết — người chỉ có ACCOUNT_VIEW đọc nó sẽ tưởng mình cấp được
                  tài khoản. */}
              {laChinhMinh
                ? t('taiKhoan.khongTuDoiVaiTro')
                : t('taiKhoan.khongGanDuocVaiTro')}
            </p>
          </>
        )}
      </section>

      <QuyenRiengPanel taiKhoanId={taiKhoan.id} duocSua={duocGanVaiTro && !laChinhMinh} />

      {duocQuanLy ? (
        <section className="space-y-3 border-t border-line pt-4">
          <h3 className="text-sm font-semibold text-ink">{t('taiKhoan.truyCap')}</h3>

          <div className="flex flex-wrap gap-2">
            <Button
              variant={taiKhoan.dangHoatDong ? 'danger' : 'ghost'}
              disabled={pending || (laChinhMinh && taiKhoan.dangHoatDong)}
              onClick={() => onDoiTrangThai(!taiKhoan.dangHoatDong)}
            >
              {taiKhoan.dangHoatDong ? (
                <>
                  <Lock className="h-4 w-4" />
                  {t('taiKhoan.khoaTruyCap')}
                </>
              ) : (
                <>
                  <LockOpen className="h-4 w-4" />
                  {t('taiKhoan.moTruyCap')}
                </>
              )}
            </Button>
            <Button variant="ghost" onClick={() => setMoDatLaiMatKhau((v) => !v)}>
              <KeyRound className="h-4 w-4" />
              {t('taiKhoan.datLaiMatKhau')}
            </Button>
          </div>

          {laChinhMinh && taiKhoan.dangHoatDong ? (
            <p className="text-xs text-muted">{t('taiKhoan.khongTuKhoa')}</p>
          ) : null}

          {moDatLaiMatKhau ? (
            <div className="space-y-2 rounded-md border border-line bg-brand-tint p-3">
              <FormField
                label={t('taiKhoan.matKhauMoi')}
                htmlFor="tk-mat-khau-moi"
                hint={t('taiKhoan.matKhauGoiY')}
                error={
                  matKhauMoi.length > 0 && !matKhauHopLe ? t('taiKhoan.matKhauNgan') : undefined
                }
              >
                <input
                  id="tk-mat-khau-moi"
                  className="field"
                  type="password"
                  value={matKhauMoi}
                  onChange={(e) => setMatKhauMoi(e.target.value)}
                  autoComplete="new-password"
                  maxLength={128}
                />
              </FormField>
              <div className="flex justify-end gap-2">
                <Button
                  variant="ghost"
                  onClick={() => {
                    setMoDatLaiMatKhau(false);
                    setMatKhauMoi('');
                  }}
                >
                  {t('action.huy')}
                </Button>
                <Button
                  disabled={!matKhauHopLe || pending}
                  onClick={() => onDatLaiMatKhau(matKhauMoi)}
                >
                  {t('action.luu')}
                </Button>
              </div>
            </div>
          ) : null}
        </section>
      ) : null}
    </div>
  );
}
