'use client';

import { useState } from 'react';
import { Button, Drawer } from '@/components/ui';
import type { Lead, MucDoUuTien, NguonLead } from '../types';
import { MOCK_SALES_STAFF } from '../mockData';

let nextLeadSeq = 100;
function taoIdLead(): string {
  nextLeadSeq += 1;
  return `lead-${nextLeadSeq}`;
}

function taoIdNk(): string {
  nextLeadSeq += 1;
  return `nk-${nextLeadSeq}`;
}

function taoMocThoiGian(): string {
  return new Date().toISOString();
}

interface Props {
  open: boolean;
  onClose: () => void;
  onThem: (lead: Lead) => void;
}

export function ThemLeadDrawer({ open, onClose, onThem }: Props) {
  const [hoTen, setHoTen] = useState('');
  const [sdt, setSdt] = useState('');
  const [email, setEmail] = useState('');
  const [gioiTinh, setGioiTinh] = useState<'nam' | 'nu' | 'khac'>('nam');
  const [nguon, setNguon] = useState<NguonLead>('walk-in');
  const [uuTien, setUuTien] = useState<MucDoUuTien>('nong');
  const [nhuCau, setNhuCau] = useState('');
  const [nganSach, setNganSach] = useState('');
  const [gioTap, setGioTap] = useState('');
  const [nhanVienId, setNhanVienId] = useState('');

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!hoTen.trim() || !sdt.trim()) return;

    const nv = MOCK_SALES_STAFF.find((s) => s.id === nhanVienId);
    const now = taoMocThoiGian();
    const newId = taoIdLead();

    const newLead: Lead = {
      id: newId,
      hoTen: hoTen.trim(),
      sdt: sdt.trim(),
      email: email.trim() || undefined,
      gioiTinh,
      nguon,
      giaiDoan: 'moi',
      uuTien,
      nhuCau: nhuCau.trim() || 'Tìm hiểu thông tin gói tập tổng quát',
      nganSachUocTinh: nganSach ? Number(nganSach) : undefined,
      gioTapMongMuon: gioTap.trim() || undefined,
      locationId: 'loc-01',
      nhanVienPhuTrachId: nv ? nv.id : undefined,
      nhanVienPhuTrachTen: nv ? nv.ten : undefined,
      taoLuc: now,
      capNhatLuc: now,
      nhatKy: [
        {
          id: taoIdNk(),
          leadId: newId,
          thoiDiem: now,
          nhanVienTen: 'Lễ tân / Tiếp nhận',
          hinhThuc: 'ghi-chu',
          noiDung: `Tiếp nhận Lead mới qua nguồn: ${nguon}. Mục tiêu: ${nhuCau.trim() || 'Tư vấn chung'}`,
        },
      ],
    };

    onThem(newLead);
    onClose();
    // Reset
    setHoTen('');
    setSdt('');
    setEmail('');
    setNhuCau('');
    setNganSach('');
    setGioTap('');
    setNhanVienId('');
  }

  return (
    <Drawer
      open={open}
      onOpenChange={(mo) => {
        if (!mo) onClose();
      }}
      title="Tiếp nhận Lead mới"
      description="Nhập thông tin khách hàng tiềm năng đến quầy hoặc đăng ký tư vấn"
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        <div className="space-y-1">
          <label className="text-xs font-semibold text-ink">
            Họ và tên khách hàng <span className="text-bad">*</span>
          </label>
          <input
            type="text"
            required
            placeholder="VD: Nguyễn Thị Lan"
            value={hoTen}
            onChange={(e) => setHoTen(e.target.value)}
            className="field text-sm"
          />
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">
              Số điện thoại <span className="text-bad">*</span>
            </label>
            <input
              type="tel"
              required
              placeholder="VD: 0912345678"
              value={sdt}
              onChange={(e) => setSdt(e.target.value)}
              className="field text-sm"
            />
          </div>

          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">Email (nếu có)</label>
            <input
              type="email"
              placeholder="lan.nguyen@email.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className="field text-sm"
            />
          </div>
        </div>

        <div className="grid grid-cols-3 gap-2">
          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">Giới tính</label>
            <select
              value={gioiTinh}
              onChange={(e) => setGioiTinh(e.target.value as 'nam' | 'nu' | 'khac')}
              className="field text-xs"
            >
              <option value="nu">Nữ</option>
              <option value="nam">Nam</option>
              <option value="khac">Khác</option>
            </select>
          </div>

          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">Nguồn Lead</label>
            <select
              value={nguon}
              onChange={(e) => setNguon(e.target.value as NguonLead)}
              className="field text-xs"
            >
              <option value="walk-in">Vãng lai (Quầy)</option>
              <option value="hotline">Hotline / Zalo</option>
              <option value="facebook">Facebook Ads</option>
              <option value="tiktok">TikTok</option>
              <option value="gioi-thieu">Bạn bè giới thiệu</option>
            </select>
          </div>

          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">Mức độ ưu tiên</label>
            <select
              value={uuTien}
              onChange={(e) => setUuTien(e.target.value as MucDoUuTien)}
              className="field text-xs"
            >
              <option value="nong">🔥 Nóng (Muốn tập ngay)</option>
              <option value="am">⚡ Ấm (Đang cân nhắc)</option>
              <option value="lanh">❄️ Lạnh (Hỏi tham khảo)</option>
            </select>
          </div>
        </div>

        <div className="space-y-1">
          <label className="text-xs font-semibold text-ink">Nhu cầu / Mục tiêu thể hình</label>
          <textarea
            rows={2}
            placeholder="VD: Muốn giảm 5kg mỡ bụng, cải thiện đau lưng, muốn tập thử với PT nữ..."
            value={nhuCau}
            onChange={(e) => setNhuCau(e.target.value)}
            className="field text-sm resize-none"
          />
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">Ngân sách ước tính (VNĐ)</label>
            <input
              type="number"
              placeholder="VD: 15000000"
              value={nganSach}
              onChange={(e) => setNganSach(e.target.value)}
              className="field text-sm"
            />
          </div>

          <div className="space-y-1">
            <label className="text-xs font-semibold text-ink">Khung giờ tập ưu tiên</label>
            <input
              type="text"
              placeholder="VD: 18:00 - 19:30 các ngày chẵn"
              value={gioTap}
              onChange={(e) => setGioTap(e.target.value)}
              className="field text-sm"
            />
          </div>
        </div>

        <div className="space-y-1">
          <label className="text-xs font-semibold text-ink">Gán nhân viên phụ trách</label>
          <select
            value={nhanVienId}
            onChange={(e) => setNhanVienId(e.target.value)}
            className="field text-sm"
          >
            <option value="">Chưa gán (để vào danh sách Chia bài)</option>
            {MOCK_SALES_STAFF.map((nv) => (
              <option key={nv.id} value={nv.id}>
                {nv.ten} ({nv.vaiTro})
              </option>
            ))}
          </select>
        </div>

        <div className="flex justify-end gap-2 border-t border-line pt-4">
          <Button variant="ghost" type="button" onClick={onClose}>
            Hủy
          </Button>
          <Button type="submit">Lưu Lead & Bắt đầu chăm sóc</Button>
        </div>
      </form>
    </Drawer>
  );
}
