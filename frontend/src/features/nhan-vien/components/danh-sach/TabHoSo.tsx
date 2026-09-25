'use client';

import { useState, type ReactNode } from 'react';
import { Eye, EyeOff, Pencil } from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import type { Location } from '@/lib/api/types';
import { fmtDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useXemCccd } from '../../hooks/useDanhSach';
import { useUpdateNhanVien } from '../../hooks/useNhanVienMutations';
import { thuKhoa } from '../../nhanSu';
import type { BoPhan, NhanVien, NhanVienInput } from '../../types';
import { NhanVienForm } from '../NhanVienForm';

/* Tab "Hồ sơ" của ngăn hồ sơ nhân viên: xem theo từng thẻ nhỏ (Liên hệ · Công
   việc · Cá nhân · Bảo mật · Ghi chú); "Sửa" chuyển thẻ thành form ngay trong
   tab, lưu xong quay lại chế độ xem.

   CCCD: danh bạ chỉ có 4 số cuối. Bấm "Xem" mới gọi API lấy số đầy đủ (backend
   ghi nhật ký mỗi lần xem); số không vào cache, đóng hồ sơ là ẩn lại. Thẻ Bảo
   mật chỉ hiện khi `xemDuocBaoMat` — chính mình, hoặc Quản lý trở lên cấp cao
   hơn hẳn. */

interface Props {
  nv: NhanVien;
  duocSua: boolean;
  locations: Location[];
  boPhan: readonly BoPhan[];
}

function The({ tieuDe, children, className }: { tieuDe: string; children: ReactNode; className?: string }) {
  return (
    <section className={cn('rounded-card border border-line bg-surface p-3', className)}>
      <h3 className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-muted">{tieuDe}</h3>
      {children}
    </section>
  );
}

function Dong({ nhan, children }: { nhan: string; children: ReactNode }) {
  return (
    <div className="grid grid-cols-[8rem_minmax(0,1fr)] gap-2 text-sm">
      <dt className="text-muted">{nhan}</dt>
      <dd className="break-words text-ink">{children}</dd>
    </div>
  );
}

const TRONG = <span className="text-muted">—</span>;

/** "079095001234" → "0790 9500 1234". */
function nhomSo(so: string): string {
  return so.replace(/\D/g, '').replace(/(\d{4})(?=\d)/g, '$1 ');
}

export function TabHoSo({ nv, duocSua, locations, boPhan }: Props) {
  const t = useT();
  const [sua, setSua] = useState(false);
  const capNhat = useUpdateNhanVien();
  const xemCccd = useXemCccd();
  const [hienCccd, setHienCccd] = useState(false);

  if (sua) {
    const loi = capNhat.error instanceof ApiError ? capNhat.error.fieldErrors : undefined;
    return (
      <NhanVienForm
        defaultValue={nv}
        locations={locations}
        boPhan={boPhan}
        hienCccd={nv.xemDuocBaoMat}
        cccdCuoi4={nv.cccdCuoi4}
        fieldErrors={loi}
        submitting={capNhat.isPending}
        onSubmit={(input: NhanVienInput) => {
          capNhat.reset();
          capNhat.mutate(
            { id: nv.id, input },
            {
              onSuccess: () => {
                setSua(false);
                setHienCccd(false);
                xemCccd.reset();
              },
            },
          );
        }}
        onCancel={() => {
          capNhat.reset();
          setSua(false);
        }}
      />
    );
  }

  const soDay = hienCccd ? xemCccd.data?.cccd : undefined;

  function batTatCccd() {
    if (hienCccd) {
      setHienCccd(false);
      return;
    }
    if (xemCccd.data) {
      setHienCccd(true);
      return;
    }
    xemCccd.mutate(nv.id, { onSuccess: () => setHienCccd(true) });
  }

  return (
    <div className="space-y-3">
      {duocSua ? (
        <div className="flex justify-end">
          <Button size="sm" variant="ghost" onClick={() => setSua(true)}>
            <Pencil className="h-3.5 w-3.5" aria-hidden />
            {t('action.sua')}
          </Button>
        </div>
      ) : null}

      <div className="grid gap-3 md:grid-cols-2">
        <The tieuDe={t('nhanSu.ds.theLienHe')}>
          <dl className="space-y-1">
            <Dong nhan={t('chung.dienThoai')}>
              {nv.soDienThoai ? (
                <a href={`tel:${nv.soDienThoai}`} className="font-medium tabular-nums text-brand hover:underline">
                  {nv.soDienThoai}
                </a>
              ) : (
                TRONG
              )}
            </Dong>
            <Dong nhan={t('chung.email')}>
              {nv.email ? (
                <a href={`mailto:${nv.email}`} className="text-brand hover:underline">
                  {nv.email}
                </a>
              ) : (
                TRONG
              )}
            </Dong>
          </dl>
        </The>

        <The tieuDe={t('nhanSu.ds.theCongViec')}>
          <dl className="space-y-1">
            <Dong nhan={t('nhanSu.ds.boPhan')}>{nv.boPhanTen ?? TRONG}</Dong>
            <Dong nhan={t('chung.clb')}>
              {nv.locationName ?? nv.locationId}
              {nv.allLocations ? <span className="text-muted"> · {t('chung.toanHeThong')}</span> : null}
            </Dong>
            <Dong nhan={t('nhanVien.ngayVaoLam')}>{nv.ngayVaoLam ? fmtDate(nv.ngayVaoLam) : TRONG}</Dong>
            <Dong nhan={t('nhanSu.ds.offMacDinh')}>
              {nv.ngayOffMacDinh !== undefined && nv.ngayOffMacDinh !== null ? t(thuKhoa(nv.ngayOffMacDinh)) : TRONG}
            </Dong>
            {nv.ngayNghiViec ? <Dong nhan={t('nhanVien.ngayNghiViec')}>{fmtDate(nv.ngayNghiViec)}</Dong> : null}
          </dl>
        </The>

        <The tieuDe={t('nhanSu.ds.theCaNhan')}>
          <dl className="space-y-1">
            <Dong nhan={t('chung.gioiTinh')}>{nv.gioiTinh ? t(`hoiVien.gioiTinh.${nv.gioiTinh}`) : TRONG}</Dong>
            <Dong nhan={t('chung.ngaySinh')}>{nv.ngaySinh ? fmtDate(nv.ngaySinh) : TRONG}</Dong>
            <Dong nhan={t('nhanVien.diaChi')}>{nv.diaChi || TRONG}</Dong>
            <Dong nhan={t('nhanVien.lienHeKhanCap')}>
              {nv.nguoiLienHeKhanCap || nv.sdtLienHeKhanCap
                ? [nv.nguoiLienHeKhanCap, nv.sdtLienHeKhanCap].filter(Boolean).join(' · ')
                : TRONG}
            </Dong>
          </dl>
        </The>

        {nv.xemDuocBaoMat ? (
          <The tieuDe={t('nhanSu.ds.nhomBaoMat')}>
            <dl className="space-y-1">
              <Dong nhan={t('nhanSu.ds.cccd')}>
                {nv.cccdCuoi4 ? (
                  <span className="flex flex-wrap items-center gap-2">
                    <span className="font-medium tabular-nums">
                      {soDay ? nhomSo(soDay) : `•••• •••• ${nv.cccdCuoi4}`}
                    </span>
                    <button
                      type="button"
                      onClick={batTatCccd}
                      disabled={xemCccd.isPending}
                      aria-pressed={hienCccd}
                      className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline disabled:opacity-50"
                    >
                      {hienCccd ? <EyeOff className="h-3.5 w-3.5" aria-hidden /> : <Eye className="h-3.5 w-3.5" aria-hidden />}
                      {xemCccd.isPending ? t('state.dangTai') : hienCccd ? t('nhanSu.ds.an') : t('nhanSu.ds.xem')}
                    </button>
                  </span>
                ) : (
                  <span className="text-muted">{t('nhanSu.ds.chuaCo')}</span>
                )}
              </Dong>
            </dl>
            {nv.cccdCuoi4 ? <p className="pt-1 text-[11px] text-muted">{t('nhanSu.ds.cccdNhatKy')}</p> : null}
          </The>
        ) : null}

        <The tieuDe={t('chung.ghiChu')} className="md:col-span-2">
          <p className="whitespace-pre-line text-sm text-ink">{nv.ghiChu || TRONG}</p>
        </The>
      </div>
    </div>
  );
}
