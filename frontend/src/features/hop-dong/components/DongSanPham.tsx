'use client';

import { useId, useState } from 'react';
import { AlertTriangle, Plus, Trash2 } from 'lucide-react';
import { Button, MoneyInput, Table, Td, Th } from '@/components/ui';
import type { SanPham } from '@/features/san-pham';
import type { KhachHang } from '@/features/khach-hang/types';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useT } from '@/components/shell/NgonNguProvider';
import { canhBaoGiaSanKhiSoan, dongViPhamGiaSanKhiSoan, thanhTienDong } from '../hop-dong';
import { lyDoThanhChu } from '../lyDo';
import type { DongHopDong, KhuyenMaiApDung, NguoiThamGiaHopDong } from '../types';

/* Chọn sản phẩm, số lượng và đơn giá cho hợp đồng. Giá niêm yết và giá sàn
   được chụp lại vào dòng ngay lúc thêm, để bảng giá đổi sau đó không làm hợp
   đồng cũ đọc ra con số khác. Cảnh báo phá giá sàn hiện ngay khi gõ. */

interface Props {
  dong: DongHopDong[];
  sanPham: SanPham[];
  khuyenMai?: KhuyenMaiApDung;
  khachHangId: string;
  khachHangOptions: Pick<KhachHang, 'id' | 'hoTen' | 'soDienThoai'>[];
  onChange: (dong: DongHopDong[]) => void;
}

export function DongSanPham({
  dong,
  sanPham,
  khuyenMai,
  khachHangId,
  khachHangOptions,
  onChange,
}: Props) {
  const t = useT();
  const uid = useId();
  const [chon, setChon] = useState('');
  /* Dòng Family đang mở form "người mới" (theo sanPhamId); null = không mở. */
  const [dangThemMoi, setDangThemMoi] = useState<string | null>(null);

  /* Dòng đang soạn: donGia chưa áp khuyến mãi toàn hợp đồng. */
  const pham = new Set(dongViPhamGiaSanKhiSoan(dong, khuyenMai).map((d) => d.sanPhamId));
  const canhBao = canhBaoGiaSanKhiSoan(dong, khuyenMai);

  function them() {
    const sp = sanPham.find((s) => s.id === chon);
    if (!sp) return;
    const daCo = dong.find((d) => d.sanPhamId === sp.id);
    if (daCo) {
      onChange(dong.map((d) => (d.sanPhamId === sp.id ? { ...d, soLuong: d.soLuong + 1 } : d)));
    } else {
      onChange([
        ...dong,
        {
          sanPhamId: sp.id,
          phienBanId: sp.phienBanId,
          ten: sp.ten,
          giaNiemYet: sp.giaNiemYet,
          giaSan: sp.giaSan,
          donGia: sp.giaNiemYet,
          soLuong: 1,
          soNguoiToiDa: sp.soNguoi ?? 1,
          nguoiThamGia: [],
        },
      ]);
    }
    setChon('');
  }

  function sua(sanPhamId: string, thayDoi: Partial<DongHopDong>) {
    onChange(dong.map((d) => (d.sanPhamId === sanPhamId ? { ...d, ...thayDoi } : d)));
  }

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-end gap-2">
        <div className="min-w-0 flex-1">
          <label htmlFor={`${uid}-chon`} className="text-sm font-medium text-ink">
            {t('chung.sanPham')}
          </label>
          <select
            id={`${uid}-chon`}
            className="field mt-1"
            value={chon}
            onChange={(e) => setChon(e.target.value)}
          >
            <option value="">{t('hopDong.chonSanPham')}</option>
            {sanPham.map((sp) => (
              <option key={sp.id} value={sp.id}>
                {sp.ten} — {money(sp.giaNiemYet)}
              </option>
            ))}
          </select>
        </div>
        <Button variant="ghost" onClick={them} disabled={chon === ''}>
          <Plus className="h-4 w-4" />
          {t('hopDong.themDong')}
        </Button>
      </div>

      {dong.length === 0 ? (
        <p className="rounded-control border border-dashed border-line px-3 py-6 text-center text-sm text-muted">
          {t('hopDong.chuaCoDongNao')}
        </p>
      ) : (
        <Table>
          <thead>
            <tr>
              <Th>{t('chung.sanPham')}</Th>
              <Th align="right">{t('hopDong.niemYet')}</Th>
              <Th align="right">{t('hopDong.donGiaBan')}</Th>
              <Th align="right">{t('chung.soLuongTat')}</Th>
              <Th align="right">{t('hopDong.thanhTien')}</Th>
              <Th align="right" className="w-10">
                <span className="sr-only">{t('chung.xoa')}</span>
              </Th>
            </tr>
          </thead>
          <tbody>
            {dong.map((d) => (
              <tr key={d.sanPhamId} className={cn(pham.has(d.sanPhamId) && 'bg-pill-bad-bg')}>
                <Td>
                  <div className="font-medium text-ink">{d.ten}</div>
                  <div className="text-xs text-muted">
                    {t('hopDong.san')} {money(d.giaSan)}
                  </div>
                </Td>
                <Td align="right" className="text-muted">
                  {money(d.giaNiemYet)}
                </Td>
                <Td align="right">
                  <MoneyInput
                    aria-label={t('hopDong.donGiaCua', { ten: d.ten })}
                    className="w-32"
                    value={d.donGia}
                    onValueChange={(v) => sua(d.sanPhamId, { donGia: v })}
                  />
                </Td>
                <Td align="right">
                  <input
                    type="number"
                    min={1}
                    aria-label={t('hopDong.soLuongCua', { ten: d.ten })}
                    className="field w-16 text-right tabular-nums"
                    value={d.soLuong}
                    disabled={(d.soNguoiToiDa ?? 1) > 1}
                    onChange={(e) => sua(d.sanPhamId, { soLuong: Number(e.target.value) })}
                  />
                </Td>
                <Td align="right" className="font-semibold">
                  {money(thanhTienDong(d))}
                </Td>
                <Td align="right">
                  <button
                    type="button"
                    aria-label={t('hopDong.xoaDong', { ten: d.ten })}
                    className="rounded-control p-1 text-muted hover:bg-pill-bad-bg hover:text-bad"
                    onClick={() => onChange(dong.filter((x) => x.sanPhamId !== d.sanPhamId))}
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      )}

      {dong.filter((d) => (d.soNguoiToiDa ?? 1) > 1).map((d) => {
        const extras = (d.nguoiThamGia ?? []).filter((n) => n.customerId !== khachHangId);
        const payer = khachHangOptions.find((k) => k.id === khachHangId);
        const used = new Set([khachHangId, ...extras.map((n) => n.customerId)]);
        const count = (khachHangId ? 1 : 0) + extras.length;
        const max = d.soNguoiToiDa ?? 1;
        return (
          <section key={`${d.sanPhamId}-family`} className="border-t border-line pt-3">
            <div className="mb-2 flex items-baseline justify-between gap-2">
              <div>
                <h4 className="text-sm font-semibold text-ink">{t('hopDong.nguoiDungGoi', { ten: d.ten })}</h4>
                <p className="text-xs text-muted">{t('hopDong.sucChuaGoi', { daChon: count, toiDa: max })}</p>
              </div>
            </div>
            <div className="space-y-2">
              {khachHangId ? (
                <div className="flex min-h-9 items-center justify-between border-b border-line px-2 text-sm">
                  <span>{payer?.hoTen ?? t('hopDong.nguoiMua')} <span className="text-muted">({t('hopDong.nguoiMua')})</span></span>
                </div>
              ) : null}
              {extras.map((n) => (
                <div key={n.customerId} className="flex min-h-9 items-center justify-between border-b border-line px-2 text-sm">
                  <span>
                    {n.hoTen}
                    {n.soDienThoai ? ` · ${n.soDienThoai}` : ''}
                    {n.relationshipLabel ? <span className="text-muted"> ({n.relationshipLabel})</span> : null}
                    {n.moi ? <span className="ml-1 text-xs text-brand-ink">{t('hopDong.family.nhanMoi')}</span> : null}
                  </span>
                  <button
                    type="button"
                    className="rounded-control p-1 text-muted hover:bg-pill-bad-bg hover:text-bad"
                    aria-label={t('hopDong.xoaNguoi', { ten: n.hoTen })}
                    onClick={() => sua(d.sanPhamId, { nguoiThamGia: extras.filter((x) => x.customerId !== n.customerId) })}
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              ))}
              {count < max && dangThemMoi === d.sanPhamId ? (
                <NguoiMoiForm
                  onHuy={() => setDangThemMoi(null)}
                  onThem={(n) => {
                    sua(d.sanPhamId, { nguoiThamGia: [...extras, n] });
                    setDangThemMoi(null);
                  }}
                />
              ) : null}
              {count < max && dangThemMoi !== d.sanPhamId ? (
                <Button type="button" variant="ghost" size="sm" onClick={() => setDangThemMoi(d.sanPhamId)}>
                  <Plus className="h-4 w-4" />
                  {t('hopDong.family.themNguoiMoi')}
                </Button>
              ) : null}
              {count < max ? (
                <select
                  className="field"
                  value=""
                  aria-label={t('hopDong.themNguoiVaoGoi', { ten: d.ten })}
                  onChange={(e) => {
                    const k = khachHangOptions.find((x) => x.id === e.target.value);
                    if (k) sua(d.sanPhamId, { nguoiThamGia: [...extras, {
                      customerId: k.id,
                      hoTen: k.hoTen,
                      soDienThoai: k.soDienThoai,
                    }] });
                  }}
                >
                  <option value="">{t('hopDong.themNguoi')}</option>
                  {khachHangOptions.filter((k) => !used.has(k.id)).map((k) => (
                    <option key={k.id} value={k.id}>{k.hoTen}{k.soDienThoai ? ` · ${k.soDienThoai}` : ''}</option>
                  ))}
                </select>
              ) : null}
            </div>
          </section>
        );
      })}

      {canhBao ? (
        <div className="flex items-start gap-2 rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
          {/* `canhBao` là LÝ DO (khoá + tham số + dòng vi phạm) — ghép ở đây. */}
          <span className="font-semibold">{lyDoThanhChu(t, canhBao)}</span>
        </div>
      ) : null}
    </div>
  );
}

/* Người đi kèm CHƯA có hồ sơ — gia đình mua Family thường có người tập lần đầu. Không phải
   <form> (đang nằm trong form hợp đồng, form lồng nhau là HTML sai): nút "Thêm" là type=button.
   Id tạm `moi:…` chỉ để React phân biệt dòng và để xoá; api.ts gửi thông tin thay cho id. */
function NguoiMoiForm({
  onThem,
  onHuy,
}: {
  onThem: (n: NguoiThamGiaHopDong) => void;
  onHuy: () => void;
}) {
  const t = useT();
  const uid = useId();
  const [hoTen, setHoTen] = useState('');
  const [sdt, setSdt] = useState('');
  const [ngaySinh, setNgaySinh] = useState('');
  const [gioiTinh, setGioiTinh] = useState('');
  const [quanHe, setQuanHe] = useState('');

  function them() {
    const ten = hoTen.trim();
    if (!ten) return;
    onThem({
      customerId: `moi:${globalThis.crypto?.randomUUID?.() ?? Date.now()}`,
      hoTen: ten,
      soDienThoai: sdt.trim() || null,
      relationshipLabel: quanHe.trim() || undefined,
      moi: { ngaySinh: ngaySinh || undefined, gioiTinh: gioiTinh || undefined },
    });
  }

  return (
    <div className="space-y-2 rounded-control border border-line p-2">
      <p className="text-xs text-muted">{t('hopDong.family.moTaNguoiMoi')}</p>
      <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
        <label className="space-y-1 text-sm" htmlFor={`${uid}-ten`}>
          <span>
            {t('chung.hoTen')} <span className="text-bad">*</span>
          </span>
          <input id={`${uid}-ten`} className="field" value={hoTen} onChange={(e) => setHoTen(e.target.value)} />
        </label>
        <label className="space-y-1 text-sm" htmlFor={`${uid}-qh`}>
          <span>{t('hopDong.family.quanHe')}</span>
          <input
            id={`${uid}-qh`}
            className="field"
            maxLength={50}
            placeholder={t('hopDong.family.quanHeGoiY')}
            value={quanHe}
            onChange={(e) => setQuanHe(e.target.value)}
          />
        </label>
        <label className="space-y-1 text-sm" htmlFor={`${uid}-sdt`}>
          <span>{t('chung.dienThoai')}</span>
          <input
            id={`${uid}-sdt`}
            className="field"
            inputMode="tel"
            value={sdt}
            onChange={(e) => setSdt(e.target.value)}
          />
        </label>
        <label className="space-y-1 text-sm" htmlFor={`${uid}-ns`}>
          <span>{t('chung.ngaySinh')}</span>
          <input
            id={`${uid}-ns`}
            className="field"
            type="date"
            value={ngaySinh}
            onChange={(e) => setNgaySinh(e.target.value)}
          />
        </label>
        <label className="space-y-1 text-sm" htmlFor={`${uid}-gt`}>
          <span>{t('chung.gioiTinh')}</span>
          <select id={`${uid}-gt`} className="field" value={gioiTinh} onChange={(e) => setGioiTinh(e.target.value)}>
            <option value="">—</option>
            <option value="nam">{t('gioiTinh.nam')}</option>
            <option value="nu">{t('gioiTinh.nu')}</option>
            <option value="khac">{t('gioiTinh.khac')}</option>
          </select>
        </label>
      </div>
      <div className="flex justify-end gap-2">
        <Button type="button" variant="ghost" size="sm" onClick={onHuy}>
          {t('action.huy')}
        </Button>
        <Button type="button" size="sm" disabled={hoTen.trim() === ''} onClick={them}>
          {t('hopDong.family.themVaoGoi')}
        </Button>
      </div>
    </div>
  );
}
