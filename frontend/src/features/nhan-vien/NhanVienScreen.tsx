'use client';

import { useState } from 'react';
import { useSearchParams } from 'next/navigation';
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
import { cn } from '@/lib/utils';
import { MaTranPhanQuyen } from './components/MaTranPhanQuyen';
import { BangLuongKhu } from './components/khu/BangLuongKhu';
import { CaiDatKhu } from './components/khu/CaiDatKhu';
import { DanhSachKhu } from './components/khu/DanhSachKhu';
import { NghiPhepKhu } from './components/khu/NghiPhepKhu';
import { ProSkillKhu } from './components/khu/ProSkillKhu';
import { KhuChamCong } from './components/cham-cong/KhuChamCong';
import { XepCaKhu } from './components/khu/XepCaKhu';
import { useChoDuyet } from './hooks/useNhanSu';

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
  const khuTuUrl = useSearchParams().get('khu');
  const [khu, setKhu] = useState<Khu>(() =>
    KHU.some((k) => k.id === khuTuUrl) ? (khuTuUrl as Khu) : 'danh-sach',
  );
  const choDuyet = useChoDuyet();
  const soChoDuyet = choDuyet.data?.length ?? 0;

  const ds = KHU.filter(
    (k) =>
      (!k.minRole || hasMinRole(actor, k.minRole)) &&
      (!k.quyenAny || k.quyenAny.some((q) => coQuyenBatKy(actor, q))),
  );

  return (
    <div className="space-y-4">
      <nav aria-label={t('nhanSu.khu.nhan')} className="flex gap-1 overflow-x-auto border-b border-line">
        {ds.map((k) => {
          const Icon = k.icon;
          const dang = k.id === khu;
          return (
            <button
              key={k.id}
              type="button"
              aria-current={dang ? 'page' : undefined}
              onClick={() => setKhu(k.id)}
              className={cn(
                '-mb-px inline-flex shrink-0 items-center gap-2 border-b-2 px-3 py-2.5 text-sm font-semibold transition-colors',
                dang ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
              )}
            >
              <Icon className="h-4 w-4" aria-hidden />
              {t(`nhanSu.khu.${k.id}`)}
              {k.id === 'nghi-phep' && soChoDuyet > 0 ? (
                <span className="rounded-full bg-bad px-1.5 text-2xs font-bold tabular-nums text-white">
                  {soChoDuyet}
                </span>
              ) : null}
            </button>
          );
        })}
      </nav>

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
