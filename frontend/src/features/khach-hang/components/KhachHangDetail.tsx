'use client';

import { Button, Card, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import { CongNoKhachHang } from '@/features/tien';
import type { GoiCuaKhachHang, KhachHang } from '../types';
import { HoSoSrsKhu } from './HoSoSrsKhu';
import { BanThemGoi } from '@/features/hop-dong/components/BanThemGoi';

interface Props {
  khachHang: KhachHang;
  goi: GoiCuaKhachHang[] | undefined;
  goiLoading: boolean;
  goiError: boolean;
  onEdit: () => void;
  canEdit?: boolean;
  /** Phạm vi truy vấn (khoá cache theo quyền), dùng cho phần hồ sơ SRS. */
  scope: object;
  /** Mở một hồ sơ khác (người giám hộ, hồ sơ giữ lại). */
  onMoHoSo: (id: string) => void;
}

function dong(nhan: string, gia: string | null | undefined) {
  return (
    <div className="flex justify-between gap-4 py-1.5 text-sm">
      <span className="text-muted">{nhan}</span>
      <span className="text-right text-ink">{gia || '—'}</span>
    </div>
  );
}

export function KhachHangDetail({
  khachHang: kh,
  goi,
  goiLoading,
  goiError,
  onEdit,
  canEdit = true,
  scope,
  onMoHoSo,
}: Props) {
  const t = useT();
  const chuaCoGoi = !goiLoading && !goiError && (goi?.length ?? 0) === 0;

  return (
    <div className="space-y-4">
      <Card className="p-4">
        {kh.ngungDung ? (
          <div className="pb-2">
            <Pill tone="bad">{t('khachHang.srs.ngungDung')}</Pill>
          </div>
        ) : null}
        {dong(t('khachHang.ma'), kh.maKhachHang)}
        {dong(t('chung.hoTen'), kh.hoTen)}
        {dong(t('chung.dienThoai'), kh.soDienThoai)}
        {dong(t('chung.email'), kh.email)}
        {dong(t('chung.gioiTinh'), kh.gioiTinh)}
        {dong(t('chung.ngaySinh'), kh.ngaySinh)}
        {dong(t('chung.diaChi'), kh.diaChi)}
        {dong(t('khachHang.lienHeKhanCap'), kh.lienHeKhanCap)}
        {dong(t('khachHang.sdtKhanCap'), kh.sdtKhanCap)}
        {dong(t('chung.cccd'), kh.cccdCuoi4 ? `••••${kh.cccdCuoi4}` : null)}
        {dong(t('chung.ngayCapCccd'), kh.ngayCapCccd ? fmtDate(kh.ngayCapCccd) : null)}
        {dong(t('khachHang.nguon'), kh.nguon)}
        {dong(t('chung.ghiChu'), kh.ghiChu)}
        {!kh.ngungDung ? <div className="flex flex-wrap gap-2 pt-3">
          <BanThemGoi khach={{ id: kh.id, hoTen: kh.hoTen, soDienThoai: kh.soDienThoai }} />
          {canEdit ? (
            <Button variant="ghost" size="sm" onClick={onEdit}>
              {t('action.sua')}
            </Button>
          ) : null}
        </div> : null}
      </Card>

      <HoSoSrsKhu khachHang={kh} scope={scope} canEdit={canEdit} onMoHoSo={onMoHoSo} />

      {/* Đợt C — PAY-12: các đơn còn nợ của khách (backend kiểm quyền xem khách). */}
      <Card className="p-4">
        <CongNoKhachHang khachHangId={kh.id} />
      </Card>

      <Card className="p-4">
        <h3 className="mb-3 text-sm font-semibold text-ink">{t('khachHang.goiDangCo')}</h3>
        <QueryState
          isLoading={goiLoading}
          isError={goiError}
          isEmpty={chuaCoGoi}
          emptyText={t('khachHang.chuaCoGoi')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('khachHang.maGoi')}</Th>
                <Th>{t('khachHang.tenGoi')}</Th>
                <Th>{t('chung.trangThai')}</Th>
                <Th>{t('khachHang.hieuLuc')}</Th>
              </tr>
            </thead>
            <tbody>
              {(goi ?? []).map((g) => (
                <tr key={g.id}>
                  <Td className="font-medium text-ink">{g.maGoi ?? '—'}</Td>
                  <Td>{g.tenGoi ?? '—'}</Td>
                  <Td>
                    <Pill>{g.trangThai ?? '—'}</Pill>
                  </Td>
                  <Td>
                    {g.hieuLucTu ? g.hieuLucTu.slice(0, 10) : '—'}
                    {' → '}
                    {g.hieuLucDen ? g.hieuLucDen.slice(0, 10) : '—'}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>

        {chuaCoGoi && (
          <div className="pt-3">
            {/* KHÔNG còn nút "Tạo hội viên từ khách".

                Nó deep-link sang /hoi-vien?customerId=… để mở form tạo hồ sơ thủ công — form
                đã bị gỡ theo quyết định nghiệp vụ 24/09 (hội viên chỉ sinh từ hợp đồng). Giữ
                nút lại là giữ một đường dẫn tới chỗ không có gì.

                Thay bằng một câu nói rõ khách này chưa có gói và gói đến từ đâu. */}
            <p className="text-sm text-muted">{t('khachHang.chuaCoGoiHuongDan')}</p>
          </div>
        )}
      </Card>
    </div>
  );
}
