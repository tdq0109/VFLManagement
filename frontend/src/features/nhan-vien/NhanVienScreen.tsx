'use client';

import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import {
  CalendarClock,
  CalendarOff,
  Medal,
  ScanFace,
  Settings2,
  Users,
  Wallet,
  type LucideIcon,
} from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenBatKy, onlyDirectReports } from '@/lib/auth/capabilities';
import { hasMinRole, type Role } from '@/lib/auth/permissions';
import { BangLuongKhu } from './components/khu/BangLuongKhu';
import { CaiDatKhu } from './components/khu/CaiDatKhu';
import { DanhSachKhu } from './components/khu/DanhSachKhu';
import { NghiPhepKhu } from './components/khu/NghiPhepKhu';
import { ProSkillKhu } from './components/khu/ProSkillKhu';
import { KhuChamCong } from './components/cham-cong/KhuChamCong';
import { XepCaKhu } from './components/khu/XepCaKhu';
import { useChoDuyet } from './hooks/useNhanSu';
import { ThanhTab } from '@/components/ui';

/* Màn Nhân sự — nội dung theo commercial-console, bố cục dựng lại.

   Thay cho một trang dài xếp chồng mọi thẻ (danh sách, đăng ký OFF, công bù,
   chờ duyệt…) của bản cũ, màn chia thành các KHU, mỗi khu một việc:

     Danh sách      danh bạ + thao tác hàng loạt; bấm một người mở hồ sơ nhiều tab
                    (Hồ sơ · Công việc & quyền · Lương & BH · Nghỉ phép)
     Nghỉ & OFF     Chờ duyệt (đầu tiên, có số đếm) · Đơn nghỉ · Công bù (tự xin nghỉ ở trang "Của tôi")
     Xếp ca         lưới nhân viên × tuần, mẫu ca, giờ hoạt động CLB (Lịch PT đọc ca này)
     Bảng lương     BHXH · Lương cơ bản · Hoa hồng & lương tổng · Lương dạy lớp · Phiếu lương
     Pro Skill HLV  thẻ hồ sơ chuyên môn của HLV
     Chấm công      giám sát ca trong ngày (ATTENDANCE_MANAGE, S-16) + đăng ký khuôn mặt nhân viên + nhật ký chấm công từ máy (FACE_PERSON_MAP / FACE_DEVICE_MANAGE;
                    phần hội viên ở Check-in, khai báo máy ở Cài đặt — chốt 17/11/2026)
     Cài đặt        bộ phận, mức đóng BH, % hoa hồng, giá theo hạng, danh mục HLV

   Khu hiện theo mã quyền (backend vẫn chặn thật): Bảng lương cần PAYROLL_VIEW,
   Cài đặt cần PAYROLL_VIEW hoặc HR_SETTINGS (V68 cấp cho Quản lý CLB trở lên). Quản lý trực tiếp không có HR_VIEW
   (HR_TEAM_VIEW) chỉ thấy Danh sách và Nghỉ & OFF, với cấp dưới trực tiếp của mình. CLB đang xem lấy từ ô chọn CLB chung của khung ứng dụng. */

type Khu = 'danh-sach' | 'nghi-phep' | 'xep-ca' | 'cham-cong' | 'bang-luong' | 'pro-skill' | 'cai-dat';

/** `quyenAny`: hiện khu khi có ít nhất một mã ở tenant hoặc một CLB (backend kiểm lại theo CLB).
    `team`: also shown to a direct manager without HR_VIEW (only their direct reports). */
const KHU: readonly { id: Khu; icon: LucideIcon; minRole?: Role; quyenAny?: readonly string[]; team?: boolean }[] = [
  { id: 'danh-sach', icon: Users, team: true },
  { id: 'nghi-phep', icon: CalendarOff, team: true },
  { id: 'xep-ca', icon: CalendarClock, minRole: 'leader' },
  { id: 'cham-cong', icon: ScanFace, quyenAny: ['ATTENDANCE_MANAGE', 'FACE_PERSON_MAP', 'FACE_DEVICE_MANAGE'] },
  { id: 'bang-luong', icon: Wallet, quyenAny: ['PAYROLL_VIEW'] },
  { id: 'pro-skill', icon: Medal },
  { id: 'cai-dat', icon: Settings2, quyenAny: ['PAYROLL_VIEW', 'HR_SETTINGS'] },
];

export function NhanVienScreen() {
  const t = useT();
  const actor = useSession();
  /* Khu đang mở nằm trên URL (?khu=) — F5 / gửi đường dẫn / quay lại vẫn đúng khu. */
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const khuTuUrl = params.get('khu');
  const khu: Khu = KHU.some((k) => k.id === khuTuUrl) ? (khuTuUrl as Khu) : 'danh-sach';
  /* Đổi khu → bỏ trang / bộ lọc của khu trước, URL chỉ giữ ?khu=. */
  const setKhu = (k: Khu) => router.replace(k === 'danh-sach' ? pathname : `${pathname}?khu=${k}`, { scroll: false });
  const choDuyet = useChoDuyet();
  const soChoDuyet = choDuyet.data?.length ?? 0;

  const chiCapDuoi = onlyDirectReports(actor);
  const ds = KHU.filter(
    (k) =>
      (!chiCapDuoi || k.team) &&
      (!k.minRole || hasMinRole(actor, k.minRole)) &&
      (!k.quyenAny || k.quyenAny.some((q) => coQuyenBatKy(actor, q))),
  );

  return (
    <div className="space-y-4">
      <ThanhTab
        aria-label={t('nhanSu.khu.nhan')}
        value={khu}
        onChange={setKhu}
        items={ds.map((k) => ({
          id: k.id,
          label: t(`nhanSu.khu.${k.id}`),
          icon: k.icon,
          dem: k.id === 'nghi-phep' ? soChoDuyet : undefined,
        }))}
      />

      {khu === 'danh-sach' ? <DanhSachKhu /> : null}
      {khu === 'nghi-phep' ? <NghiPhepKhu /> : null}
      {khu === 'xep-ca' && ds.some((k) => k.id === 'xep-ca') ? <XepCaKhu /> : null}
      {khu === 'cham-cong' && ds.some((k) => k.id === 'cham-cong') ? <KhuChamCong /> : null}
      {khu === 'bang-luong' && ds.some((k) => k.id === 'bang-luong') ? <BangLuongKhu /> : null}
      {khu === 'pro-skill' && ds.some((k) => k.id === 'pro-skill') ? <ProSkillKhu /> : null}
      {khu === 'cai-dat' && ds.some((k) => k.id === 'cai-dat') ? <CaiDatKhu /> : null}
    </div>
  );
}
