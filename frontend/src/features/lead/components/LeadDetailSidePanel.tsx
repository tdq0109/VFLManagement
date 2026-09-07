'use client';

import { useState } from 'react';
import Link from 'next/link';
import { toast } from '@/components/ui';
import type { GiaiDoanLead, Lead, ViecCanLam } from '../types';
import { GIAI_DOAN_LIST } from '../types';
import { MOCK_SALES_STAFF } from '../mockData';

interface Props {
  lead: Lead;
  onClose: () => void;
  onUpdateLead: (updated: Lead) => void;
}

let nextTaskId = 100;
function taoTaskId(): string {
  nextTaskId += 1;
  return `task-${nextTaskId}`;
}

export function LeadDetailSidePanel({ lead, onClose, onUpdateLead }: Props) {
  const [selectedGiaiDoan, setSelectedGiaiDoan] = useState<GiaiDoanLead>(lead.giaiDoan);
  const [selectedOwner, setSelectedOwner] = useState(lead.nhanVienPhuTrachId ?? 'aditya');
  const [kenh, setKenh] = useState('call');
  const [chieu, setChieu] = useState('outbound');
  const [ghiChuHoatDong, setGhiChuHoatDong] = useState('');
  const [tieuDeViec, setTieuDeViec] = useState('');

  // Handle updates
  function handleLuuThayDoi() {
    toast.ok('Đã lưu thay đổi thông tin Lead!');
  }

  function handleLuuProgressiveProfile() {
    toast.ok('Đã lưu Progressive Profile thành công!');
  }

  function handleCapNhatGiaiDoan() {
    const stageInfo = GIAI_DOAN_LIST.find((g) => g.id === selectedGiaiDoan);
    const updated: Lead = {
      ...lead,
      giaiDoan: selectedGiaiDoan,
      giaiDoanText: stageInfo?.label,
    };
    onUpdateLead(updated);
    toast.ok(`Đã chuyển giai đoạn sang: ${stageInfo?.label}`);
  }

  function handleGhiHoatDong() {
    if (!ghiChuHoatDong.trim()) {
      toast.error('Vui lòng nhập nội dung trao đổi');
      return;
    }
    toast.ok(`Đã ghi nhận hoạt động ${kenh} (${chieu})`);
    setGhiChuHoatDong('');
  }

  function handleThemViec() {
    if (!tieuDeViec.trim()) return;
    const newTask: ViecCanLam = {
      id: taoTaskId(),
      tieuDe: tieuDeViec.trim(),
      hoanThanh: false,
    };
    const updated: Lead = {
      ...lead,
      viecCanLam: [...(lead.viecCanLam ?? []), newTask],
    };
    onUpdateLead(updated);
    setTieuDeViec('');
    toast.ok('Đã thêm việc cần làm');
  }

  function handleDoiOwner() {
    const staff = MOCK_SALES_STAFF.find((s) => s.id === selectedOwner);
    const updated: Lead = {
      ...lead,
      nhanVienPhuTrachId: staff?.id,
      nhanVienPhuTrachTen: staff?.ten,
    };
    onUpdateLead(updated);
    toast.ok(`Đã đổi người phụ trách sang: ${staff?.ten}`);
  }

  function handleChuyenHoiVien() {
    const updated: Lead = {
      ...lead,
      giaiDoan: 'thanh-cong',
      giaiDoanText: 'Chốt (Won)',
    };
    onUpdateLead(updated);
    toast.ok('Đã chuyển đổi Lead thành Hội viên chính thức!');
  }

  return (
    <>
      {/* Lớp nền mờ đè lên toàn bộ màn hình chính */}
      <div
        className="fixed inset-0 z-40 bg-ink/35 transition-opacity"
        onClick={onClose}
        aria-hidden="true"
      />

      {/* Panel chi tiết trượt từ bên phải đè lên phần chính */}
      <aside className="fixed inset-y-0 right-0 z-50 flex w-full max-w-xl md:max-w-2xl flex-col bg-surface shadow-2xl border-l border-line focus:outline-none animate-in slide-in-from-right duration-200">
        <div className="flex-1 overflow-y-auto p-4 sm:p-5 space-y-4 text-xs text-ink">
          {/* Top Header */}
          <div className="flex items-center justify-between border-b border-line pb-3">
            <h2 className="text-base font-bold text-ink truncate pr-2">{lead.hoTen}</h2>
            <button
              type="button"
              onClick={onClose}
              className="rounded border border-line bg-white px-3 py-1 text-xs text-muted hover:text-ink hover:bg-slate-50 transition font-medium"
            >
              Đóng
            </button>
          </div>

      {/* Timestamp & Lưu thay đổi */}
      <div className="border border-line/70 rounded-control p-3 bg-white space-y-2">
        <div className="text-[11px] text-muted">
          Tạo: 23:02 07-09 · {lead.version ?? 'v1'}
        </div>
        <button
          type="button"
          onClick={handleLuuThayDoi}
          className="rounded bg-amber-400 px-3.5 py-1.5 text-xs font-bold text-stone-900 hover:bg-amber-500 transition"
        >
          Lưu thay đổi
        </button>
      </div>

      {/* Khối 1: Progressive Profile */}
      <div className="border border-line/70 rounded-control p-3.5 bg-white space-y-3">
        <div className="flex items-center justify-between">
          <h3 className="font-bold text-ink text-sm">Progressive Profile</h3>
          <div className="flex items-center gap-1.5">
            <span className="rounded bg-emerald-50 px-2 py-0.5 text-[11px] font-semibold text-emerald-700 border border-emerald-200">
              Sẵn sàng báo giá
            </span>
            <Link
              href="/ban-hang/hop-dong"
              className="rounded bg-slate-900 px-2.5 py-1 text-[11px] font-bold text-white hover:bg-slate-800 transition"
            >
              Tạo báo giá →
            </Link>
          </div>
        </div>

        {/* Progress bar 1 */}
        <div className="space-y-1">
          <div className="flex justify-between text-xs font-medium text-emerald-700">
            <span>✓ Cổng BÁO GIÁ (đạt ≥85% Bước 1+2)</span>
            <span className="font-bold">100%</span>
          </div>
          <div className="h-2 w-full rounded-full bg-slate-100 overflow-hidden">
            <div className="h-full bg-emerald-600 rounded-full w-full" />
          </div>
        </div>

        {/* Progress bar 2 */}
        <div className="space-y-1">
          <div className="flex justify-between text-xs font-medium text-emerald-700">
            <span>✓ Cổng DÙNG THỬ (đạt ≥85% Bước 1+2+3, gồm PAR-Q & consent)</span>
            <span className="font-bold">100%</span>
          </div>
          <div className="h-2 w-full rounded-full bg-slate-100 overflow-hidden">
            <div className="h-full bg-emerald-600 rounded-full w-full" />
          </div>
        </div>

        <button
          type="button"
          onClick={handleLuuProgressiveProfile}
          className="w-full rounded bg-amber-400 py-2 text-xs font-bold text-stone-900 hover:bg-amber-500 transition text-center"
        >
          Lưu Progressive Profile
        </button>
      </div>

      {/* Khối 2: Đổi giai đoạn */}
      <div className="border border-line/70 rounded-control p-3.5 bg-white space-y-2">
        <h3 className="font-bold text-ink text-sm">Đổi giai đoạn</h3>
        <div className="flex items-center gap-2">
          <select
            value={selectedGiaiDoan}
            onChange={(e) => setSelectedGiaiDoan(e.target.value as GiaiDoanLead)}
            className="flex-1 rounded border border-line bg-white px-2.5 py-1.5 text-xs text-ink focus:border-amber-400 focus:outline-none"
          >
            {GIAI_DOAN_LIST.map((g) => (
              <option key={g.id} value={g.id}>
                {g.label}
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={handleCapNhatGiaiDoan}
            className="rounded bg-amber-400 px-4 py-1.5 text-xs font-bold text-stone-900 hover:bg-amber-500 transition shrink-0"
          >
            Cập nhật
          </button>
        </div>
        <p className="text-[11px] text-muted">
          Đổi giai đoạn tự ghi vào dòng thời gian.
        </p>
      </div>

      {/* Khối 3: Ghi hoạt động */}
      <div className="border border-line/70 rounded-control p-3.5 bg-white space-y-2.5">
        <h3 className="font-bold text-ink text-sm">Ghi hoạt động</h3>

        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-1">
            <label className="text-[11px] text-muted block">Kênh</label>
            <select
              value={kenh}
              onChange={(e) => setKenh(e.target.value)}
              className="w-full rounded border border-line bg-white px-2 py-1 text-xs text-ink focus:border-amber-400 focus:outline-none"
            >
              <option value="call">call</option>
              <option value="zalo">zalo</option>
              <option value="sms">sms</option>
              <option value="meeting">meeting quầy</option>
              <option value="inbody">inbody</option>
            </select>
          </div>

          <div className="space-y-1">
            <label className="text-[11px] text-muted block">Chiều</label>
            <select
              value={chieu}
              onChange={(e) => setChieu(e.target.value)}
              className="w-full rounded border border-line bg-white px-2 py-1 text-xs text-ink focus:border-amber-400 focus:outline-none"
            >
              <option value="outbound">outbound</option>
              <option value="inbound">inbound</option>
            </select>
          </div>
        </div>

        <div className="space-y-1">
          <label className="text-[11px] text-muted block">Ghi chú</label>
          <textarea
            rows={3}
            placeholder="Nội dung trao đổi..."
            value={ghiChuHoatDong}
            onChange={(e) => setGhiChuHoatDong(e.target.value)}
            className="w-full rounded border border-line bg-white p-2 text-xs text-ink placeholder:text-muted focus:border-amber-400 focus:outline-none resize-none"
          />
        </div>

        <button
          type="button"
          onClick={handleGhiHoatDong}
          className="rounded bg-amber-400 px-4 py-1.5 text-xs font-bold text-stone-900 hover:bg-amber-500 transition"
        >
          Ghi
        </button>
      </div>

      {/* Khối 4: Việc cần làm */}
      <div className="border border-line/70 rounded-control p-3.5 bg-white space-y-2">
        <h3 className="font-bold text-ink text-sm">Việc cần làm</h3>
        <div className="flex items-center gap-2">
          <input
            type="text"
            placeholder="Tiêu đề việc..."
            value={tieuDeViec}
            onChange={(e) => setTieuDeViec(e.target.value)}
            className="flex-1 rounded border border-line bg-white px-2.5 py-1.5 text-xs text-ink placeholder:text-muted focus:border-amber-400 focus:outline-none"
          />
          <button
            type="button"
            onClick={handleThemViec}
            className="rounded border border-line bg-white px-3 py-1.5 text-xs text-ink hover:bg-slate-50 transition font-semibold shrink-0"
          >
            + Thêm
          </button>
        </div>

        {lead.viecCanLam && lead.viecCanLam.length > 0 ? (
          <div className="space-y-1.5 pt-1">
            {lead.viecCanLam.map((task) => (
              <div
                key={task.id}
                className="flex items-center gap-2 rounded bg-slate-50 p-2 text-xs"
              >
                <input
                  type="checkbox"
                  checked={task.hoanThanh}
                  onChange={() => {
                    const updated = {
                      ...lead,
                      viecCanLam: lead.viecCanLam?.map((t) =>
                        t.id === task.id ? { ...t, hoanThanh: !t.hoanThanh } : t,
                      ),
                    };
                    onUpdateLead(updated);
                  }}
                  className="rounded border-line text-amber-500"
                />
                <span className={task.hoanThanh ? 'line-through text-muted' : 'text-ink'}>
                  {task.tieuDe}
                </span>
              </div>
            ))}
          </div>
        ) : (
          <p className="text-[11px] text-muted pt-0.5">Chưa có việc.</p>
        )}
      </div>

      {/* Khối 5: Phụ trách (owner) */}
      <div className="border border-line/70 rounded-control p-3.5 bg-white space-y-2">
        <h3 className="font-bold text-ink text-sm">Phụ trách (owner)</h3>
        <div className="flex items-center gap-2">
          <select
            value={selectedOwner}
            onChange={(e) => setSelectedOwner(e.target.value)}
            className="flex-1 rounded border border-line bg-white px-2.5 py-1.5 text-xs text-ink focus:border-amber-400 focus:outline-none"
          >
            {MOCK_SALES_STAFF.map((s) => (
              <option key={s.id} value={s.id}>
                {s.ten}
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={handleDoiOwner}
            className="rounded bg-amber-400 px-4 py-1.5 text-xs font-bold text-stone-900 hover:bg-amber-500 transition shrink-0"
          >
            Đổi
          </button>
        </div>
        <p className="text-[11px] text-muted">
          Quản lý/admin (hoặc chủ lead hiện tại) mới đổi được; thao tác ghi vào lịch sử phân phối.
        </p>
      </div>

      {/* Khối 6: Chuyển thành hội viên */}
      <div className="border border-line/70 rounded-control p-3.5 bg-white space-y-2">
        <h3 className="font-bold text-ink text-sm">Chuyển thành hội viên</h3>
        <button
          type="button"
          onClick={handleChuyenHoiVien}
          className="rounded bg-amber-400 px-4 py-2 text-xs font-bold text-stone-900 hover:bg-amber-500 transition"
        >
          Chuyển lead này thành hội viên
        </button>
        <p className="text-[11px] text-muted">
          Biến lead thắng thành hội viên thật: tạo hồ sơ hội viên + liên kết tổ chức + chuyển stage sang “Chốt (Won)”.
        </p>
      </div>
    </div>
  </aside>
</>
  );
}
