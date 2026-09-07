'use client';

import { useState } from 'react';
import Link from 'next/link';
import { Button, Drawer } from '@/components/ui';
import { fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  Calendar,
  CheckCircle2,
  Clock,
  FileText,
  MessageSquare,
  Phone,
  PhoneCall,
  Send,
  User,
  Activity,
  CalendarCheck,
} from 'lucide-react';
import type { GiaiDoanLead, HinhThucTuVan, KetQuaLienHe, Lead, NhatKyChamSoc } from '../types';
import { GIAI_DOAN_LIST, NGUON_LABELS } from '../types';
import { MOCK_SALES_STAFF } from '../mockData';

let nextNkId = 100;
function taoIdNhatKy(): string {
  nextNkId += 1;
  return `nk-${nextNkId}`;
}

function taoMocThoiGian(): string {
  return new Date().toISOString();
}

interface Props {
  lead: Lead | null;
  open: boolean;
  onClose: () => void;
  onUpdateLead: (updated: Lead) => void;
}

export function LeadDetailDrawer({ lead, open, onClose, onUpdateLead }: Props) {
  const [noiDungNhatKy, setNoiDungNhatKy] = useState('');
  const [hinhThuc, setHinhThuc] = useState<HinhThucTuVan>('cuoc-goi');
  const [ketQua, setKetQua] = useState<KetQuaLienHe>('nghe-may');
  const [henLaiNgay, setHenLaiNgay] = useState('');
  const [henLaiGio, setHenLaiGio] = useState('');
  const [ghiChuHen, setGhiChuHen] = useState('');

  if (!lead) return null;

  const giaiDoanHienTai = GIAI_DOAN_LIST.find((g) => g.id === lead.giaiDoan);
  const nguonConfig = NGUON_LABELS[lead.nguon];

  function handleThemNhatKy() {
    if (!lead || !noiDungNhatKy.trim()) return;

    const henLaiMoc =
      henLaiNgay && henLaiGio ? `${henLaiNgay}T${henLaiGio}:00` : undefined;

    const entry: NhatKyChamSoc = {
      id: taoIdNhatKy(),
      leadId: lead.id,
      thoiDiem: taoMocThoiGian(),
      nhanVienTen: lead.nhanVienPhuTrachTen ?? 'Tôi (Tư vấn viên)',
      hinhThuc,
      ketQua: hinhThuc === 'cuoc-goi' ? ketQua : undefined,
      noiDung: noiDungNhatKy.trim(),
      henLaiLuc: henLaiMoc,
    };

    const nextLichHen = henLaiMoc
      ? {
          thoiDiem: henLaiMoc,
          noiDung: ghiChuHen.trim() || `Hẹn liên hệ lại với ${lead.hoTen}`,
          hoanThanh: false,
        }
      : lead.lichHenTiepTheo;

    const updated: Lead = {
      ...lead,
      nhatKy: [entry, ...lead.nhatKy],
      lichHenTiepTheo: nextLichHen,
      capNhatLuc: taoMocThoiGian(),
    };

    onUpdateLead(updated);
    setNoiDungNhatKy('');
    setHenLaiNgay('');
    setHenLaiGio('');
    setGhiChuHen('');
  }

  function handleChuyenGiaiDoan(nextStage: GiaiDoanLead) {
    if (!lead) return;
    const entry: NhatKyChamSoc = {
      id: taoIdNhatKy(),
      leadId: lead.id,
      thoiDiem: taoMocThoiGian(),
      nhanVienTen: 'Hệ thống',
      hinhThuc: 'ghi-chu',
      noiDung: `Chuyển giai đoạn sang: ${GIAI_DOAN_LIST.find((g) => g.id === nextStage)?.label}`,
    };
    onUpdateLead({
      ...lead,
      giaiDoan: nextStage,
      nhatKy: [entry, ...lead.nhatKy],
      capNhatLuc: taoMocThoiGian(),
    });
  }

  function handleDoiNhanVien(nvId: string) {
    if (!lead) return;
    const nv = MOCK_SALES_STAFF.find((s) => s.id === nvId);
    const entry: NhatKyChamSoc = {
      id: taoIdNhatKy(),
      leadId: lead.id,
      thoiDiem: taoMocThoiGian(),
      nhanVienTen: 'Quản lý',
      hinhThuc: 'ghi-chu',
      noiDung: `Gán Lead cho: ${nv ? nv.ten : 'Chưa gán'}`,
    };
    onUpdateLead({
      ...lead,
      nhanVienPhuTrachId: nv ? nv.id : undefined,
      nhanVienPhuTrachTen: nv ? nv.ten : undefined,
      nhatKy: [entry, ...lead.nhatKy],
      capNhatLuc: taoMocThoiGian(),
    });
  }

  function handleHoanThanhLichHen() {
    if (!lead || !lead.lichHenTiepTheo) return;
    onUpdateLead({
      ...lead,
      lichHenTiepTheo: {
        ...lead.lichHenTiepTheo,
        hoanThanh: true,
      },
      capNhatLuc: taoMocThoiGian(),
    });
  }

  return (
    <Drawer
      open={open}
      onOpenChange={(mo) => {
        if (!mo) onClose();
      }}
      title={
        <div className="flex items-center gap-2">
          <span>{lead.hoTen}</span>
          <span
            className={cn(
              'inline-flex items-center rounded border px-2 py-0.5 text-xs font-medium',
              nguonConfig.badgeClass,
            )}
          >
            {nguonConfig.label}
          </span>
        </div>
      }
      description={`SĐT: ${lead.sdt} · Tiếp nhận lúc ${fmtDateTime(lead.taoLuc)}`}
      className="max-w-2xl"
    >
      <div className="space-y-5">
        {/* Stage progress bar & Quick stage change */}
        <div className="rounded-control bg-bg p-3">
          <div className="flex items-center justify-between text-xs font-medium text-muted mb-2">
            <span>Giai đoạn hiện tại:</span>
            <span className="font-bold text-ink">{giaiDoanHienTai?.label}</span>
          </div>

          <div className="flex flex-wrap gap-1">
            {GIAI_DOAN_LIST.map((stage) => {
              const isActive = lead.giaiDoan === stage.id;
              return (
                <button
                  key={stage.id}
                  type="button"
                  onClick={() => handleChuyenGiaiDoan(stage.id)}
                  className={cn(
                    'rounded px-2 py-1 text-xs font-medium transition',
                    isActive
                      ? 'bg-brand text-white shadow-sm font-semibold'
                      : 'bg-white text-muted border border-line hover:border-brand hover:text-ink',
                  )}
                >
                  {stage.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* Quick action buttons */}
        <div className="flex flex-wrap items-center gap-2 border-b border-line pb-4">
          <a
            href={`tel:${lead.sdt}`}
            className="inline-flex items-center gap-1.5 rounded-control bg-brand px-3 py-2 text-xs font-semibold text-white shadow hover:bg-brand-ink transition"
          >
            <PhoneCall className="h-3.5 w-3.5" />
            <span>Gọi {lead.sdt}</span>
          </a>

          <button
            type="button"
            onClick={() => handleChuyenGiaiDoan('hen-trai-nghiem')}
            className="inline-flex items-center gap-1.5 rounded-control border border-line bg-white px-3 py-2 text-xs font-semibold text-ink shadow-sm hover:bg-brand-soft hover:text-brand-ink transition"
          >
            <CalendarCheck className="h-3.5 w-3.5 text-warn" />
            <span>Hẹn đo InBody / Test</span>
          </button>

          <Link
            href="/ban-hang/hop-dong"
            className="inline-flex items-center gap-1.5 rounded-control border border-emerald-300 bg-emerald-50 px-3 py-2 text-xs font-semibold text-emerald-800 shadow-sm hover:bg-emerald-100 transition"
          >
            <FileText className="h-3.5 w-3.5 text-emerald-600" />
            <span>Lập Báo giá / Hợp đồng</span>
          </Link>
        </div>

        {/* Lead Profile Cards (2 columns) */}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div className="rounded-control border border-line bg-surface p-3 space-y-2">
            <div className="font-semibold text-ink uppercase tracking-wide text-[11px] border-b border-line pb-1">
              Thông tin liên hệ & Phụ trách
            </div>
            <div className="flex justify-between">
              <span className="text-muted">Số điện thoại:</span>
              <span className="font-semibold text-ink">{lead.sdt}</span>
            </div>
            {lead.email && (
              <div className="flex justify-between">
                <span className="text-muted">Email:</span>
                <span className="font-medium text-ink truncate max-w-[160px]">{lead.email}</span>
              </div>
            )}
            <div className="flex justify-between items-center">
              <span className="text-muted">Người phụ trách:</span>
              <select
                value={lead.nhanVienPhuTrachId ?? ''}
                onChange={(e) => handleDoiNhanVien(e.target.value)}
                className="rounded border border-line bg-white px-2 py-0.5 text-xs text-brand-ink font-semibold focus:outline-none focus:border-brand"
              >
                <option value="">Chưa gán</option>
                {MOCK_SALES_STAFF.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.ten}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="rounded-control border border-line bg-surface p-3 space-y-2">
            <div className="font-semibold text-ink uppercase tracking-wide text-[11px] border-b border-line pb-1">
              Mục tiêu tập luyện & Ngân sách
            </div>
            <div>
              <span className="text-muted block">Nhu cầu chính:</span>
              <span className="font-medium text-ink mt-0.5 block">{lead.nhuCau}</span>
            </div>
            {lead.nganSachUocTinh && (
              <div className="flex justify-between">
                <span className="text-muted">Ngân sách dự kiến:</span>
                <span className="font-bold text-brand-ink tabular-nums">
                  {money(lead.nganSachUocTinh)}
                </span>
              </div>
            )}
            {lead.gioTapMongMuon && (
              <div className="flex justify-between">
                <span className="text-muted">Khung giờ tập:</span>
                <span className="font-medium text-ink">{lead.gioTapMongMuon}</span>
              </div>
            )}
          </div>
        </div>

        {/* Lịch hẹn kế tiếp */}
        {lead.lichHenTiepTheo && !lead.lichHenTiepTheo.hoanThanh ? (
          <div className="flex items-center justify-between rounded-control border border-amber-300 bg-amber-50/80 p-3 text-xs">
            <div className="flex items-start gap-2.5">
              <Clock className="h-4 w-4 text-amber-600 shrink-0 mt-0.5" />
              <div>
                <div className="font-bold text-amber-900">
                  Lịch nhắc hẹn: {fmtDateTime(lead.lichHenTiepTheo.thoiDiem)}
                </div>
                <div className="text-amber-800 mt-0.5">{lead.lichHenTiepTheo.noiDung}</div>
              </div>
            </div>
            <button
              type="button"
              onClick={handleHoanThanhLichHen}
              className="flex items-center gap-1 rounded bg-white px-2.5 py-1 font-semibold text-amber-800 border border-amber-200 hover:bg-amber-100 transition shrink-0"
            >
              <CheckCircle2 className="h-3.5 w-3.5 text-ok" />
              <span>Xong</span>
            </button>
          </div>
        ) : null}

        {/* Form ghi nhật ký chăm sóc mới */}
        <div className="rounded-card border border-line bg-surface p-3.5 shadow-sm space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-xs font-bold uppercase tracking-wide text-ink">
              Ghi nhận tư vấn & Chăm sóc
            </span>
            <span className="text-[11px] text-muted">Lưu tự động vào lịch sử Lead</span>
          </div>

          <div className="flex flex-wrap gap-1.5">
            {[
              { id: 'cuoc-goi', label: '📞 Cuộc gọi' },
              { id: 'tin-nhan', label: '💬 Tin nhắn Zalo' },
              { id: 'gap-truc-tiep', label: '🤝 Gặp tại quầy' },
              { id: 'inbody', label: '📊 Đo InBody' },
              { id: 'ghi-chu', label: '📝 Ghi chú nội bộ' },
            ].map((ht) => (
              <button
                key={ht.id}
                type="button"
                onClick={() => setHinhThuc(ht.id as HinhThucTuVan)}
                className={cn(
                  'rounded-control px-2.5 py-1 text-xs font-medium transition',
                  hinhThuc === ht.id
                    ? 'bg-brand text-white'
                    : 'bg-bg text-muted hover:text-ink',
                )}
              >
                {ht.label}
              </button>
            ))}
          </div>

          {hinhThuc === 'cuoc-goi' && (
            <div className="flex items-center gap-2 text-xs">
              <span className="text-muted">Kết quả cuộc gọi:</span>
              <div className="flex flex-wrap gap-1">
                {[
                  { id: 'nghe-may', label: 'Đã nghe máy' },
                  { id: 'ban', label: 'Máy bận' },
                  { id: 'khong-nghe', label: 'Không bắt máy' },
                  { id: 'sai-so', label: 'Sai số' },
                ].map((kq) => (
                  <button
                    key={kq.id}
                    type="button"
                    onClick={() => setKetQua(kq.id as KetQuaLienHe)}
                    className={cn(
                      'rounded px-2 py-0.5 text-xs transition',
                      ketQua === kq.id
                        ? 'bg-brand-soft text-brand-ink font-semibold'
                        : 'text-muted hover:text-ink',
                    )}
                  >
                    {kq.label}
                  </button>
                ))}
              </div>
            </div>
          )}

          <textarea
            rows={2}
            value={noiDungNhatKy}
            onChange={(e) => setNoiDungNhatKy(e.target.value)}
            placeholder="Nhập nội dung tư vấn, phản hồi của khách, mối quan tâm..."
            className="field text-xs resize-none"
          />

          {/* Lên lịch nhắc hẹn */}
          <div className="flex flex-wrap items-center gap-2 pt-1 border-t border-line/60">
            <span className="text-xs text-muted flex items-center gap-1">
              <Calendar className="h-3.5 w-3.5" />
              Đặt lịch hẹn lại:
            </span>
            <input
              type="date"
              value={henLaiNgay}
              onChange={(e) => setHenLaiNgay(e.target.value)}
              className="rounded border border-line bg-white px-2 py-1 text-xs text-ink"
            />
            <input
              type="time"
              value={henLaiGio}
              onChange={(e) => setHenLaiGio(e.target.value)}
              className="rounded border border-line bg-white px-2 py-1 text-xs text-ink"
            />
            <input
              type="text"
              placeholder="Nội dung nhắc hẹn..."
              value={ghiChuHen}
              onChange={(e) => setGhiChuHen(e.target.value)}
              className="rounded border border-line bg-white px-2 py-1 text-xs text-ink flex-1 min-w-[120px]"
            />
          </div>

          <div className="flex justify-end pt-1">
            <Button
              type="button"
              disabled={!noiDungNhatKy.trim()}
              onClick={handleThemNhatKy}
              className="h-8 text-xs"
            >
              <Send className="h-3.5 w-3.5" />
              <span>Lưu nhật ký chăm sóc</span>
            </Button>
          </div>
        </div>

        {/* Timeline lịch sử chăm sóc */}
        <div className="space-y-3">
          <div className="text-xs font-bold uppercase tracking-wide text-ink">
            Nhật ký chăm sóc ({lead.nhatKy.length})
          </div>

          <div className="relative border-l-2 border-line/80 ml-3 space-y-4 py-1">
            {lead.nhatKy.map((nk) => {
              const iconMap: Record<HinhThucTuVan, React.ReactNode> = {
                'cuoc-goi': <Phone className="h-3.5 w-3.5 text-brand" />,
                'tin-nhan': <MessageSquare className="h-3.5 w-3.5 text-emerald-600" />,
                'gap-truc-tiep': <User className="h-3.5 w-3.5 text-amber-600" />,
                inbody: <Activity className="h-3.5 w-3.5 text-purple-600" />,
                'ghi-chu': <FileText className="h-3.5 w-3.5 text-slate-500" />,
              };

              return (
                <div key={nk.id} className="relative pl-5">
                  <div className="absolute -left-[9px] top-1 grid h-4 w-4 place-items-center rounded-full bg-white border border-line shadow-xs">
                    {iconMap[nk.hinhThuc]}
                  </div>

                  <div className="rounded-control border border-line/70 bg-surface p-2.5 text-xs shadow-xs space-y-1">
                    <div className="flex items-center justify-between text-muted text-[11px]">
                      <span className="font-semibold text-ink">{nk.nhanVienTen}</span>
                      <span>{fmtDateTime(nk.thoiDiem)}</span>
                    </div>

                    <p className="text-ink leading-relaxed">{nk.noiDung}</p>

                    {nk.henLaiLuc && (
                      <div className="text-[11px] text-amber-700 font-medium flex items-center gap-1 pt-1">
                        <Clock className="h-3 w-3" />
                        <span>Hẹn lại lúc: {fmtDateTime(nk.henLaiLuc)}</span>
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </div>
    </Drawer>
  );
}
