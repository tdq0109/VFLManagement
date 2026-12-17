import { KeyRound, UserX } from 'lucide-react';
import { Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { TaiKhoan } from '../types';

interface Props {
  rows: TaiKhoan[];
  onRowClick: (id: string) => void;
}

/* Cột "Vai trò" gộp vai trò cấp đơn vị và cấp CLB thành một ô, nhưng KHÔNG trộn
   chúng: vai trò cấp CLB hiện kèm tên CLB. Quyền ở CLB A không có hiệu lực ở CLB
   B, và một danh sách phẳng sẽ khiến người vận hành tưởng ngược lại. */

export function TaiKhoanTable({ rows, onRowClick }: Props) {
  const t = useT();
  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('taiKhoan.dangNhap')}</Th>
          <Th>{t('taiKhoan.nguoiDung')}</Th>
          <Th>{t('chung.vaiTro')}</Th>
          <Th>{t('taiKhoan.lanDangNhapCuoi')}</Th>
          <Th>{t('chung.trangThai')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map((tk) => (
          <tr
            key={tk.id}
            onClick={() => onRowClick(tk.id)}
            className="cursor-pointer hover:bg-brand-tint"
          >
            <Td className="font-medium text-ink">
              <span className="inline-flex items-center gap-1.5">
                <KeyRound className="h-3.5 w-3.5 text-muted" />
                {tk.dangNhap}
              </span>
            </Td>
            <Td>
              {tk.deskLocationId ? (
                <Pill>{t('taiKhoan.quay.nhan')}</Pill>
              ) : tk.nhanVienTen ? (
                <span>
                  {tk.nhanVienTen}
                  {tk.nhanVienMa ? <span className="text-muted"> · {tk.nhanVienMa}</span> : null}
                </span>
              ) : (
                /* Tài khoản không gắn nhân viên là chuyện bình thường (tài khoản
                   tích hợp, tài khoản quầy dùng chung) — nói rõ thay vì để trống. */
                <span className="inline-flex items-center gap-1 text-muted">
                  <UserX className="h-3.5 w-3.5" />
                  {t('taiKhoan.khongGanNhanVien')}
                </span>
              )}
            </Td>
            <Td>
              <div className="flex flex-wrap gap-1">
                {tk.vaiTroTenant.map((vt) => (
                  <Pill key={vt.id} title={t('taiKhoan.phamViDonVi')}>
                    {vt.ten}
                  </Pill>
                ))}
                {tk.vaiTroClb.flatMap((clb) =>
                  clb.vaiTro.map((vt) => (
                    <Pill key={`${clb.locationId}-${vt.id}`} tone="warn">
                      {clb.locationName} · {vt.ten}
                    </Pill>
                  )),
                )}
                {tk.vaiTroTenant.length === 0 && tk.vaiTroClb.length === 0 ? (
                  /* Không vai trò = đăng nhập được nhưng không với tới gì. Đây là
                     trạng thái thật (vừa cấp, chưa gán) và phải nhìn thấy được. */
                  <span className="text-xs text-bad">{t('taiKhoan.chuaCoVaiTro')}</span>
                ) : null}
              </div>
            </Td>
            <Td className="text-muted">
              {tk.lanDangNhapCuoi
                ? new Date(tk.lanDangNhapCuoi).toLocaleString('vi-VN')
                : t('taiKhoan.chuaDangNhap')}
            </Td>
            <Td>
              <Pill tone={tk.dangHoatDong ? 'ok' : 'bad'}>
                {tk.dangHoatDong ? t('taiKhoan.dangHoatDong') : t('taiKhoan.daKhoaNhan')}
              </Pill>
            </Td>
          </tr>
        ))}
      </tbody>
    </Table>
  );
}
