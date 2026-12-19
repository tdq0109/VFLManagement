import { useState } from 'react';
import { Archive, Ban, RotateCcw } from 'lucide-react';
import { Button, ConfirmDialog, FormField, Pill, ThanhTab } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { fmtDate } from '@/lib/format';
import { BanThemGoi } from '@/features/hop-dong/components/BanThemGoi';
import { FocGrantButton, FocGrantsPanel } from '@/features/lich-pt';
import {
  GIOI_TINH_KHOA,
  HOI_VIEN_STATUS_KHOA,
  type HoiVien,
  type HoiVienPermissionState,
  type HoiVienProfileStatus,
} from '../types';
import { MembershipPackagePanel } from './MembershipPackagePanel';
import { FaceIdPanel } from './FaceIdPanel';
import { TakeCarePanel } from './TakeCarePanel';
import { TrangThaiPill } from './TrangThaiPill';

/* Thuần trình bày. Đổi trạng thái và Sửa chỉ phát sự kiện lên trên. */
interface Props {
  hoiVien: HoiVien;
  canEdit?: boolean;
  canChangeStatus?: boolean;
  changingStatus?: boolean;
  queryScope: object;
  permissions: HoiVienPermissionState;
  onDoiTrangThai: (status: HoiVienProfileStatus, reason?: string) => void;
  onEdit: () => void;
  /**
   * Tab mở sẵn. Dùng khi tới từ deep-link của hợp đồng: người bấm vào mã gói muốn xem GÓI, mở
   * ra tab hồ sơ rồi bắt họ bấm thêm một lần là một bước vô ích (F-03).
   */
  tabMacDinh?: 'profile' | 'packages' | 'takeCare';
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[7rem_1fr] gap-2 py-1.5 text-sm">
      <span className="text-muted">{label}</span>
      <span className="text-ink">{children}</span>
    </div>
  );
}

interface StatusAction {
  status: HoiVienProfileStatus;
  labelKey: string;
  icon: React.ReactNode;
  danger?: boolean;
}

function statusActions(current: HoiVien['trangThai']): StatusAction[] {
  /* Tạm khoá / Hết hạn theo gói vẫn khoá / lưu trữ hồ sơ được như Đang hoạt động; mở lại thì
     backend tự tính lại trạng thái theo gói (SYS-15). */
  if (current === 'dang-hoat-dong' || current === 'tam-khoa' || current === 'het-han') {
    return [
      {
        status: 'bi-khoa',
        labelKey: 'hoiVien.khoaHoiVien',
        icon: <Ban className="h-4 w-4" />,
        danger: true,
      },
      {
        status: 'luu-tru',
        labelKey: 'hoiVien.luuTruHoiVien',
        icon: <Archive className="h-4 w-4" />,
      },
    ];
  }
  if (current === 'bi-khoa' || current === 'luu-tru') {
    return [
      {
        status: 'dang-hoat-dong',
        labelKey: 'hoiVien.moLaiHoiVien',
        icon: <RotateCcw className="h-4 w-4" />,
      },
    ];
  }
  return [];
}

export function HoiVienDetail({
  hoiVien,
  canEdit = false,
  canChangeStatus = false,
  changingStatus,
  queryScope,
  permissions,
  onDoiTrangThai,
  onEdit,
  tabMacDinh,
}: Props) {
  const t = useT();
  const [pendingStatus, setPendingStatus] = useState<StatusAction | null>(null);
  const [tab, setTab] = useState<'profile' | 'packages' | 'takeCare'>(tabMacDinh ?? 'profile');
  const [reason, setReason] = useState('');
  const reasonRequired = pendingStatus?.status === 'bi-khoa' || pendingStatus?.status === 'luu-tru';
  const user = useSession();
  /* Cùng điều kiện với backend (ThietBiKhuonMatService.clbHoiVien): quyền check-in hoặc quyền máy khuôn mặt tại CLB. */
  const coTheDangKyMat = coQuyenTaiClb(user, 'CHECKIN_PERFORM', hoiVien.locationId)
    || coQuyenTaiClb(user, 'FACE_PERSON_MAP', hoiVien.locationId)
    || coQuyenTaiClb(user, 'FACE_DEVICE_MANAGE', hoiVien.locationId);
  const reasonReady = !reasonRequired || reason.trim().length > 0;

  function closeConfirm() {
    if (changingStatus) return;
    setPendingStatus(null);
    setReason('');
  }

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <TrangThaiPill status={hoiVien.trangThai} />
          <span className="text-sm text-muted">{hoiVien.maHoiVien}</span>
        </div>
        <div className="flex items-center gap-2">
          {hoiVien.customerId ? (
            <BanThemGoi
              khach={{ id: hoiVien.customerId, hoTen: hoiVien.hoTen, soDienThoai: hoiVien.soDienThoai }}
              locationId={hoiVien.locationId}
            />
          ) : null}
          {hoiVien.customerId && hoiVien.locationId ? (
            <FocGrantButton customerId={hoiVien.customerId} locationId={hoiVien.locationId}
              locationName={hoiVien.locationName} />
          ) : null}
          {canEdit ? (
            <Button size="sm" variant="ghost" onClick={onEdit}>
              {t('action.sua')}
            </Button>
          ) : null}
        </div>
      </div>

      <ThanhTab
        aria-label={t('hoiVien.chiTiet')}
        value={tab}
        onChange={setTab}
        items={[
          { id: 'profile', label: t('membership.tab.profile') },
          { id: 'packages', label: t('membership.tab.packages') },
          { id: 'takeCare', label: t('hoiVien.takeCare.tab') },
        ]}
      />

      {tab === 'profile' ? (
        <>
          <div className="divide-y divide-line">
            <Row label={t('chung.hoTen')}>{hoiVien.hoTen}</Row>
            <Row label={t('chung.dienThoai')}>{hoiVien.soDienThoai}</Row>
            <Row label={t('chung.email')}>{hoiVien.email ?? '—'}</Row>
            {hoiVien.contactMasked ? (
              <Row label={t('hoiVien.duLieuLienHe')}>{t('hoiVien.lienHeDaAn')}</Row>
            ) : null}
            <Row label={t('chung.gioiTinh')}>
              {hoiVien.gioiTinh ? t(GIOI_TINH_KHOA[hoiVien.gioiTinh]) : '—'}
            </Row>
            <Row label={t('chung.ngaySinh')}>{hoiVien.ngaySinh ? fmtDate(hoiVien.ngaySinh) : '—'}</Row>
            <Row label={t('chung.cauLacBo')}>{hoiVien.locationName ?? hoiVien.locationId}</Row>
            <Row label={t('hoiVien.thamGia')}>{fmtDate(hoiVien.ngayThamGia)}</Row>
            <Row label={t('hoiVien.goiSanPham')}>
              {hoiVien.goiConHan.length > 0 ? (
                <ul className="space-y-0.5">
                  {hoiVien.goiConHan.map((g, i) => (
                    <li key={`${g.ten}-${i}`}>
                      {g.ten} <span className="text-muted">· {t('hoiVien.hetHanNgay', { ngay: fmtDate(g.hetHan) })}</span>
                    </li>
                  ))}
                </ul>
              ) : (
                <Pill tone="warn">{t(hoiVien.chuaCoGoi ? 'hoiVien.chuaCoGoi' : 'hoiVien.khongConGoiConHan')}</Pill>
              )}
            </Row>
            <Row label={t('hoiVien.ngayHetHan')}>{hoiVien.ngayHetHan ? fmtDate(hoiVien.ngayHetHan) : '—'}</Row>
            <Row label={t('chung.ghiChu')}>{hoiVien.ghiChu ?? '—'}</Row>
          </div>

          {hoiVien.customerId && coTheDangKyMat ? (
            <FaceIdPanel
              customerId={hoiVien.customerId}
              hoTen={hoiVien.hoTen}
              maHoiVien={hoiVien.maHoiVien}
              locationId={hoiVien.locationId}
            />
          ) : null}

          {canChangeStatus ? (
            <div className="space-y-2">
              <p className="text-sm font-medium text-ink">{t('chung.doiTrangThai')}</p>
              <div className="flex flex-wrap gap-2">
                {statusActions(hoiVien.trangThai).map((action) => (
                  <Button
                    key={action.status}
                    size="sm"
                    variant={action.danger ? 'danger' : 'ghost'}
                    disabled={changingStatus}
                    onClick={() => setPendingStatus(action)}
                  >
                    {action.icon}
                    {t(action.labelKey)}
                  </Button>
                ))}
              </div>
            </div>
          ) : null}
        </>
      ) : tab === 'takeCare' ? (
        <TakeCarePanel hoiVien={hoiVien} queryScope={queryScope} />
      ) : (
        <div className="space-y-5">
          {hoiVien.customerId ? <FocGrantsPanel customerId={hoiVien.customerId} /> : null}
          <MembershipPackagePanel
          memberId={hoiVien.id}
          memberLocationId={hoiVien.locationId}
          queryScope={queryScope}
          permissions={permissions}
          />
        </div>
      )}

      <ConfirmDialog
        open={pendingStatus !== null}
        onOpenChange={(open) => {
          if (!open) closeConfirm();
        }}
        title={t('hoiVien.xacNhanDoiTrangThai')}
        description={
          pendingStatus
            ? t('hoiVien.xacNhanDoiTrangThaiMoTa', {
                trangThai: t(HOI_VIEN_STATUS_KHOA[pendingStatus.status]),
              })
            : undefined
        }
        confirmLabel={t('chung.xacNhan')}
        danger={pendingStatus?.danger}
        pending={changingStatus}
        onConfirm={() => {
          if (!pendingStatus || !reasonReady) return;
          onDoiTrangThai(pendingStatus.status, reason.trim() || undefined);
          closeConfirm();
        }}
      >
        <FormField
          label={t('hoiVien.lyDoDoiTrangThai')}
          htmlFor="hoi-vien-ly-do-doi-trang-thai"
          required={reasonRequired}
        >
          <textarea
            id="hoi-vien-ly-do-doi-trang-thai"
            className="field min-h-20"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
          />
        </FormField>
      </ConfirmDialog>
    </div>
  );
}
