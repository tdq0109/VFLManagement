import { Building2, Globe } from 'lucide-react';
import { MultiSelect, type MucChon } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api';
import type { GanVaiTroClb, VaiTroTaiKhoan } from '../types';

/* Chọn vai trò cho một tài khoản, ở hai tầng phạm vi.

   Vai trò cấp ĐƠN VỊ có hiệu lực ở mọi CLB. Vai trò cấp CLB chỉ có hiệu lực tại
   đúng CLB đó — backend nói rõ điều này ("Permission at branch A does NOT grant
   access at branch B"). Hai tầng để cạnh nhau trong một ô chọn phẳng là cách
   chắc chắn để người gán tưởng mình vừa cấp quyền toàn hệ thống trong khi chỉ
   cấp cho một CLB, hoặc ngược lại. Vì thế chúng nằm ở hai khối tách bạch, mỗi
   khối có nhãn phạm vi riêng.

   Danh sách CLB lấy từ phạm vi người đang gán nhìn thấy: không gán được vai trò
   tại một CLB mà chính mình không với tới. */

interface Props {
  vaiTroKhaDung: VaiTroTaiKhoan[];
  clbKhaDung: Location[];
  giaTriTenant: string[];
  giaTriClb: GanVaiTroClb[];
  onChangeTenant: (ids: string[]) => void;
  onChangeClb: (cum: GanVaiTroClb[]) => void;
  disabled?: boolean;
}

export function VaiTroPicker({
  vaiTroKhaDung,
  clbKhaDung,
  giaTriTenant,
  giaTriClb,
  onChangeTenant,
  onChangeClb,
  disabled,
}: Props) {
  const t = useT();

  const muc: MucChon<string>[] = vaiTroKhaDung.map((vt) => ({
    giaTri: vt.id,
    nhan: vt.ten,
    phu: vt.ma,
  }));

  function vaiTroTaiClb(locationId: string): string[] {
    return giaTriClb.find((c) => c.locationId === locationId)?.vaiTroIds ?? [];
  }

  function datVaiTroTaiClb(locationId: string, ids: string[]): void {
    const conLai = giaTriClb.filter((c) => c.locationId !== locationId);
    /* Bỏ hết vai trò tại một CLB thì gỡ luôn cụm đó, không giữ lại cụm rỗng:
       cụm rỗng gửi lên backend là một CLB cần kiểm tra mà không gán gì. */
    onChangeClb(ids.length === 0 ? conLai : [...conLai, { locationId, vaiTroIds: ids }]);
  }

  if (vaiTroKhaDung.length === 0) {
    return (
      <p className="rounded-md border border-line bg-brand-tint p-3 text-sm text-muted">
        {t('taiKhoan.chuaCoVaiTroNao')}
      </p>
    );
  }

  return (
    <div className="space-y-4">
      <div className="space-y-1">
        <div className="flex items-center gap-1.5 text-sm font-medium text-ink">
          <Globe className="h-4 w-4 text-brand-ink" />
          {t('taiKhoan.vaiTroDonVi')}
        </div>
        <p className="text-xs text-muted">{t('taiKhoan.vaiTroDonViMoTa')}</p>
        <MultiSelect
          nhan={t('taiKhoan.vaiTroDonVi')}
          muc={muc}
          giaTri={giaTriTenant}
          onChange={onChangeTenant}
          nhanTatCa={t('taiKhoan.chuaChonVaiTro')}
          disabled={disabled}
        />
      </div>

      <div className="space-y-2">
        <div className="flex items-center gap-1.5 text-sm font-medium text-ink">
          <Building2 className="h-4 w-4 text-brand-ink" />
          {t('taiKhoan.vaiTroTheoClb')}
        </div>
        <p className="text-xs text-muted">{t('taiKhoan.vaiTroTheoClbMoTa')}</p>
        {clbKhaDung.length === 0 ? (
          <p className="text-xs text-muted">{t('taiKhoan.khongCoClb')}</p>
        ) : (
          <div className="max-h-64 space-y-2 overflow-y-auto rounded-md border border-line p-2">
            {clbKhaDung.map((clb) => (
              <div key={clb.id} className="grid grid-cols-[1fr_auto] items-center gap-2">
                <span className="truncate text-sm text-ink">{clb.name}</span>
                <MultiSelect
                  nhan={`${t('taiKhoan.vaiTroTaiClb')} ${clb.name}`}
                  muc={muc}
                  giaTri={vaiTroTaiClb(clb.id)}
                  onChange={(ids) => datVaiTroTaiClb(clb.id, ids)}
                  nhanTatCa={t('taiKhoan.khong')}
                  disabled={disabled}
                />
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
