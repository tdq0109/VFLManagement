'use client';

import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import {
  CalendarClock,
  CalendarOff,
  Medal,
  ScanFace,
  Settings2,
  ShieldCheck,
  Users,
  Wallet,
  type LucideIcon,
} from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { hasMinRole, type Role } from '@/lib/auth/permissions';
import { MaTranPhanQuyen } from './components/MaTranPhanQuyen';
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
     Nghỉ & OFF     Chờ duyệt (đầu tiên, có số đếm) · Đơn nghỉ · Đăng ký · Công bù
     Xếp ca         lưới nhân viên × tuần, mẫu ca, giờ hoạt động CLB (Lịch PT đọc ca này)
     Bảng lương     BHXH · Lương cơ bản · Hoa hồng & lương tổng · Lương dạy lớp · Phiếu lương
     Pro Skill HLV  thẻ hồ sơ chuyên môn của HLV
     Chấm công      đăng ký khuôn mặt nhân viên + nhật ký chấm công từ máy (FACE_PERSON_MAP / FACE_DEVICE_MANAGE;
                    phần hội viên ở Check-in, khai báo máy ở Cài đặt — chốt 17/11/2026)
     Phân quyền     ma trận chức năng × chức vụ
     Cài đặt        bộ phận, mức đóng BH, % hoa hồng, giá theo hạng, danh mục HLV

   Khu hiện theo chức vụ (backend vẫn chặn thật): Bảng lương và Cài đặt từ Quản
   lý CLB trở lên. CLB đang xem lấy từ ô chọn CLB chung của khung ứng dụng. */

type Khu = 'danh-sach' | 'nghi-phep' | 'xep-ca' | 'cham-cong' | 'bang-luong' | 'pro-skill' | 'phan-quyen' | 'cai-dat';

/** `quyenAny`: hiện khu khi có ít nhất một mã ở tenant hoặc một CLB (backend kiểm lại theo CLB). */
const KHU: readonly { id: Khu; icon: LucideIcon; minRole?: Role; quyenAny?: readonly string[] }[] = [
  { id: 'danh-sach', icon: Users },
  { id: 'nghi-phep', icon: CalendarOff },
  { id: 'xep-ca', icon: CalendarClock, minRole: 'leader' },
  { id: 'cham-cong', icon: ScanFace, quyenAny: ['FACE_PERSON_MAP', 'FACE_DEVICE_MANAGE'] },
  { id: 'bang-luong', icon: Wallet, minRole: 'manager' },
  { id: 'pro-skill', icon: Medal },
  { id: 'phan-quyen', icon: ShieldCheck },
  { id: 'cai-dat', icon: Settings2, minRole: 'manager' },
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

  const ds = KHU.filter(
    (k) =>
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
      {khu === 'bang-luong' ? <BangLuongKhu /> : null}
      {khu === 'pro-skill' ? <ProSkillKhu /> : null}
      {khu === 'phan-quyen' ? <MaTranPhanQuyen /> : null}
      {khu === 'cai-dat' ? <CaiDatKhu /> : null}
    </div>
  );
}
