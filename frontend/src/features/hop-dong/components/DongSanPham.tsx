'use client';

import { Fragment, useId, useState } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { Button, NgayInput, Table, Td, Th } from '@/components/ui';
import { NGAY_MOI_BUOI_PT, type SanPham } from '@/features/san-pham';
import type { KhachHang } from '@/features/khach-hang/types';
import { money } from '@/lib/format';
import { useT } from '@/components/shell/NgonNguProvider';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { ngayKetThucGoi, thanhTienDong } from '../hop-dong';
import { useKhachHangChon } from '../hooks/useNguonChon';
import type { DongHopDong, NguoiThamGiaHopDong } from '../types';

/* Chọn sản phẩm và số lượng cho hợp đồng. Toàn hệ thống bán theo MỘT giá
   niêm yết: đơn giá = giá niêm yết, chụp lại vào dòng ngay lúc thêm để bảng giá
   đổi sau đó không làm hợp đồng cũ đọc ra con số khác. Sales không sửa đơn giá;
   muốn giảm thì áp khuyến mãi / voucher cho cả hợp đồng. */

interface Props {
  dong: DongHopDong[];
  sanPham: SanPham[];
  khachHangId: string;
  khachHangOptions: Pick<KhachHang, 'id' | 'hoTen' | 'soDienThoai'>[];
  onChange: (dong: DongHopDong[]) => void;
  /** Lỗi ngày bắt đầu theo vị trí dòng (`items[i].requestedStartAt` của backend). */
  loiNgay?: Record<number, string>;
  /** V48: tháng / ngày (V80) / buổi PT tặng của chương trình khuyến mãi đang chọn — cộng vào ngày kết thúc của gói
      trong phạm vi, khớp đúng cách backend chụp xuống `order_items.bonus_months / bonus_sessions`
      (gói PT: mỗi buổi tặng thêm 4 ngày hạn dùng). 31/10: nhiều chương trình — quà CỘNG lại theo dòng. */
  quaKm?: readonly QuaKm[];
  /** Bug log #39: an "extension" contract only sells PT packages — the picker lists PT only. */
  chiGoiPt?: boolean;
}

type QuaKm = { tangThang?: number; tangNgay?: number; tangBuoi?: number; sanPhamIds?: string[] };

export function DongSanPham({
  dong,
  sanPham,
  khachHangId,
  khachHangOptions,
  onChange,
  loiNgay = {},
  quaKm,
  chiGoiPt = false,
}: Props) {
  const t = useT();
  const uid = useId();
  const [chon, setChon] = useState('');
  /* Dòng Family đang mở form "người mới" (theo sanPhamId); null = không mở. */
  const [dangThemMoi, setDangThemMoi] = useState<string | null>(null);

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
          donGia: sp.giaNiemYet,
          thueSuat: sp.thueSuat ?? 0,
          soLuong: 1,
          soNguoiToiDa: sp.soNguoi ?? 1,
          nguoiThamGia: [],
          soThang: sp.soThang || undefined,
          soNgay: sp.thoiHanNgay || undefined,
        },
      ]);
    }
    setChon('');
  }

  function sua(sanPhamId: string, thayDoi: Partial<DongHopDong>) {
    onChange(dong.map((d) => (d.sanPhamId === sanPhamId ? { ...d, ...thayDoi } : d)));
  }

  /* Thời hạn của dòng: dòng đã lưu mang sẵn (backend), dòng nháp chụp từ sản phẩm lúc thêm; backend
     cũ chưa trả thì tra lại sản phẩm đang bán. */
  function laPt(d: DongHopDong): boolean {
    return sanPham.find((x) => x.id === d.sanPhamId)?.loai === 'pt';
  }

  function thoiHanGoc(d: DongHopDong): { soThang?: number; soNgay?: number } {
    /* Dòng đã lưu: `soThang` đã gồm tháng tặng cũ (`tangThang`), `soNgay` đã gồm ngày tặng cũ (`tangNgay`) và
       (gói PT) buổi tặng cũ × 4 ngày — trừ ra, vì quà được tính lại (chương trình đang chọn + nhập tay) mỗi lần lưu. */
    if (d.soThang || d.soNgay) {
      const goc = (d.soThang ?? 0) - (d.tangThang ?? 0);
      const ngay = (d.soNgay ?? 0) - (d.tangNgay ?? 0) - (laPt(d) ? (d.tangBuoi ?? 0) * NGAY_MOI_BUOI_PT : 0);
      return { soThang: goc > 0 ? goc : undefined, soNgay: ngay > 0 ? ngay : undefined };
    }
    const sp = sanPham.find((x) => x.id === d.sanPhamId);
    return { soThang: sp?.soThang || undefined, soNgay: sp?.thoiHanNgay || undefined };
  }

  /** Dòng có thuộc phạm vi chương trình không (phạm vi rỗng = mọi sản phẩm). */
  function trongPhamVi(q: QuaKm, d: DongHopDong): boolean {
    const ds = q.sanPhamIds;
    return !ds || ds.length === 0 || ds.includes(d.sanPhamId);
  }

  /** Tháng tặng của các chương trình cho dòng này (0 khi ngoài phạm vi hoặc không phải gói hội viên / PT). */
  function thangTang(d: DongHopDong): number {
    const loai = sanPham.find((x) => x.id === d.sanPhamId)?.loai;
    if (loai !== 'mbs' && loai !== 'pt') return 0;
    return (quaKm ?? []).reduce(
      (s, q) => s + (q.tangThang && q.tangThang > 0 && trongPhamVi(q, d) ? q.tangThang : 0), 0);
  }

  /** Ngày tặng của các chương trình (V80) — cùng phạm vi như tháng tặng. */
  function ngayTang(d: DongHopDong): number {
    const loai = sanPham.find((x) => x.id === d.sanPhamId)?.loai;
    if (loai !== 'mbs' && loai !== 'pt') return 0;
    return (quaKm ?? []).reduce(
      (s, q) => s + (q.tangNgay && q.tangNgay > 0 && trongPhamVi(q, d) ? q.tangNgay : 0), 0);
  }

  /** Buổi PT tặng của các chương trình — chỉ gói PT; mỗi buổi thêm 4 ngày hạn dùng. */
  function buoiTang(d: DongHopDong): number {
    if (!laPt(d)) return 0;
    return (quaKm ?? []).reduce(
      (s, q) => s + (q.tangBuoi && q.tangBuoi > 0 && trongPhamVi(q, d) ? q.tangBuoi : 0), 0);
  }

  type ThoiHanDong = { soThang?: number; soNgay?: number; tang?: number; tangNgay?: number; buoi?: number };

  /* Quà = chương trình + nhập tay trên dòng (bug log #12). */
  function thoiHan(d: DongHopDong): ThoiHanDong {
    const goc = thoiHanGoc(d);
    const tang = thangTang(d) + (d.tangTayThang ?? 0);
    const tangNgay = ngayTang(d) + (d.tangTayNgay ?? 0);
    const buoi = buoiTang(d) + (laPt(d) ? d.tangTayBuoi ?? 0 : 0);
    if (tang <= 0 && tangNgay <= 0 && buoi <= 0) return goc;
    const ngay = (goc.soNgay ?? 0) + tangNgay + buoi * NGAY_MOI_BUOI_PT;
    return {
      soThang: (goc.soThang ?? 0) + tang || undefined,
      soNgay: ngay || undefined,
      tang: tang || undefined,
      tangNgay: tangNgay || undefined,
      buoi: buoi || undefined,
    };
  }

  /** Ô số quà nhập tay: số nguyên ≥ 0, trống = 0. */
  function soTang(v: string, toiDa: number): number | undefined {
    const n = Math.min(toiDa, Math.max(0, Math.floor(Number(v) || 0)));
    return n > 0 ? n : undefined;
  }

  function nhanThoiHan(th: ThoiHanDong): string {
    const chinh = [
      th.soThang ? t('hopDong.dong.soThang', { so: th.soThang }) : null,
      th.soNgay ? t('hopDong.dong.soNgay', { so: th.soNgay }) : null,
    ].filter(Boolean).join(' + ');
    const qua = [
      th.tang ? t('khuyenMai.qua.thang', { n: th.tang }) : null,
      th.tangNgay ? t('khuyenMai.qua.ngay', { n: th.tangNgay }) : null,
      th.buoi
        ? `${t('khuyenMai.qua.buoi', { n: th.buoi })} = +${t('hopDong.dong.soNgay', { so: th.buoi * NGAY_MOI_BUOI_PT })}`
        : null,
    ].filter(Boolean).join(', ');
    return qua ? `${chinh} (${t('khuyenMai.qua.tang', { ds: qua })})` : chinh;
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
            {sanPham.filter((sp) => !chiGoiPt || sp.loai === 'pt').map((sp) => (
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

      {dong.length > 0 ? (
        <p className="text-xs text-muted">{t('hopDong.batBuocTruocKichHoat')}</p>
      ) : null}

      {dong.length === 0 ? (
        <p className="rounded-control border border-dashed border-line px-3 py-6 text-center text-sm text-muted">
          {t('hopDong.chuaCoDongNao')}
        </p>
      ) : (
        <Table>
          <thead>
            <tr>
              <Th>{t('chung.sanPham')}</Th>
              <Th align="right">{t('hopDong.donGia')}</Th>
              <Th align="right">{t('chung.soLuongTat')}</Th>
              <Th align="right">{t('hopDong.thanhTien')}</Th>
              <Th align="right" className="w-10">
                <span className="sr-only">{t('chung.xoa')}</span>
              </Th>
            </tr>
          </thead>
          <tbody>
            {dong.map((d, i) => {
              const th = thoiHan(d);
              const coThoiHan = !!(th.soThang || th.soNgay);
              /* Gói hội viên / PT luôn có ô ngày bắt đầu, kể cả khi sản phẩm chưa khai thời hạn
                 (Supabase 29/10: cả 23 gói PT đều chưa khai "Hạn dùng (ngày)"). */
              const loai = sanPham.find((x) => x.id === d.sanPhamId)?.loai;
              const coNgay = coThoiHan || loai === 'mbs' || loai === 'pt';
              const ketThuc = ngayKetThucGoi(d.ngayBatDau, th.soThang, th.soNgay);
              return (
              <Fragment key={d.sanPhamId}>
              <tr className={coNgay ? '[&>td]:border-b-0' : undefined}>
                <Td>
                  <div className="font-medium text-ink">{d.ten}</div>
                </Td>
                <Td align="right" className="tabular-nums">
                  {money(d.donGia)}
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
                  <Button variant="ghost" size="icon"
                    aria-label={t('hopDong.xoaDong', { ten: d.ten })}
                    className="border-0 text-muted hover:bg-pill-bad-bg hover:text-bad"
                    onClick={() => onChange(dong.filter((x) => x.sanPhamId !== d.sanPhamId))}
                  >
                    <Trash2 className="h-4 w-4" aria-hidden />
                  </Button>
                </Td>
              </tr>
              {/* Mỗi gói một ngày bắt đầu, ngày kết thúc tự nhảy theo thời hạn của gói. Dòng không có
                  thời hạn (bán lẻ…) không sinh gói có hạn nên không có hàng này. */}
              {coNgay ? (
                <tr>
                  <Td colSpan={5} className="pt-0">
                    <div className="grid grid-cols-1 gap-2 rounded-control bg-brand-tint/50 p-2 sm:grid-cols-[1fr_1fr_auto] sm:items-end">
                      <label className="space-y-1 text-xs" htmlFor={`${uid}-bd-${i}`}>
                        <span className="font-medium text-ink">{t('hopDong.dong.ngayBatDau')}</span>
                        <NgayInput
                          id={`${uid}-bd-${i}`}
                          className="field"
                          value={d.ngayBatDau ?? ''}
                          aria-invalid={loiNgay[i] ? true : undefined}
                          onChange={(e) => sua(d.sanPhamId, { ngayBatDau: e.target.value || undefined })}
                        />
                      </label>
                      <label className="space-y-1 text-xs" htmlFor={`${uid}-kt-${i}`}>
                        <span className="font-medium text-ink">{t('hopDong.ngayKetThuc')}</span>
                        {/* Ô ngày chỉ đọc (cùng định dạng với ô bắt đầu): hạn gói do backend tính theo thời
                            hạn của gói, không nhập tay được. */}
                        {ketThuc ? (
                          <NgayInput
                            id={`${uid}-kt-${i}`}
                            readOnly
                            tabIndex={-1}
                            className="field bg-surface text-ink"
                            value={ketThuc}
                            aria-live="polite"
                          />
                        ) : (
                          <p id={`${uid}-kt-${i}`} className="field flex items-center bg-surface text-muted">
                            {coThoiHan ? t('hopDong.dong.tuKichHoat') : t('hopDong.dong.chuaKhaiThoiHan')}
                          </p>
                        )}
                      </label>
                      <p className="pb-2 text-xs text-muted sm:text-right">
                        {coThoiHan
                          ? t('hopDong.dong.thoiHan', { thoiHan: nhanThoiHan(th) })
                          : t('hopDong.dong.thoiHanTrong')}
                      </p>
                      {/* Bug log row 16: empty = automatic start after signing; far dates need a director. */}
                      {coThoiHan ? (
                        <p className="text-xs text-muted sm:col-span-3">{t('contractStart.formHint')}</p>
                      ) : null}
                      {/* Bug log #12 — gifts typed by hand: PT package → sessions + days, membership → months + days. */}
                      {loai === 'mbs' || loai === 'pt' ? (
                        <div className="grid grid-cols-2 gap-2 sm:col-span-3 sm:max-w-md">
                          {loai === 'pt' ? (
                            <label className="space-y-1 text-xs" htmlFor={`${uid}-tb-${i}`}>
                              <span className="font-medium text-ink">{t('hopDong.dong.tangTayBuoi')}</span>
                              <input
                                id={`${uid}-tb-${i}`}
                                type="number"
                                min={0}
                                max={200}
                                inputMode="numeric"
                                className="field text-right tabular-nums"
                                value={d.tangTayBuoi ?? ''}
                                onChange={(e) => sua(d.sanPhamId, { tangTayBuoi: soTang(e.target.value, 200) })}
                              />
                            </label>
                          ) : (
                            <label className="space-y-1 text-xs" htmlFor={`${uid}-tt-${i}`}>
                              <span className="font-medium text-ink">{t('hopDong.dong.tangTayThang')}</span>
                              <input
                                id={`${uid}-tt-${i}`}
                                type="number"
                                min={0}
                                max={60}
                                inputMode="numeric"
                                className="field text-right tabular-nums"
                                value={d.tangTayThang ?? ''}
                                onChange={(e) => sua(d.sanPhamId, { tangTayThang: soTang(e.target.value, 60) })}
                              />
                            </label>
                          )}
                          <label className="space-y-1 text-xs" htmlFor={`${uid}-tn-${i}`}>
                            <span className="font-medium text-ink">{t('hopDong.dong.tangTayNgay')}</span>
                            <input
                              id={`${uid}-tn-${i}`}
                              type="number"
                              min={0}
                              max={366}
                              inputMode="numeric"
                              className="field text-right tabular-nums"
                              value={d.tangTayNgay ?? ''}
                              onChange={(e) => sua(d.sanPhamId, { tangTayNgay: soTang(e.target.value, 366) })}
                            />
                          </label>
                        </div>
                      ) : null}
                      {loiNgay[i] ? (
                        <p role="alert" className="text-xs text-bad sm:col-span-3">{loiNgay[i]}</p>
                      ) : null}
                    </div>
                  </Td>
                </tr>
              ) : null}
              </Fragment>
              );
            })}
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
                  <Button variant="ghost" size="icon"
                    className="border-0 text-muted hover:bg-pill-bad-bg hover:text-bad"
                    aria-label={t('hopDong.xoaNguoi', { ten: n.hoTen })}
                    onClick={() => sua(d.sanPhamId, { nguoiThamGia: extras.filter((x) => x.customerId !== n.customerId) })}
                  >
                    <Trash2 className="h-4 w-4" />
                  </Button>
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
                <ChonNguoiCoSan
                  label={t('hopDong.themNguoiVaoGoi', { ten: d.ten })}
                  goiY={khachHangOptions}
                  boQua={used}
                  onChon={(k) =>
                    sua(d.sanPhamId, {
                      nguoiThamGia: [...extras, { customerId: k.id, hoTen: k.hoTen, soDienThoai: k.soDienThoai }],
                    })
                  }
                />
              ) : null}
            </div>
          </section>
        );
      })}
    </div>
  );
}

/* 03/11: thêm người ĐÃ CÓ hồ sơ (khách hàng / hội viên) vào gói — gõ tên, SĐT hoặc mã để tìm trong toàn bộ
   khách của hệ thống. Trước đây là ô chọn chỉ lấy danh sách truyền vào, mà màn Lead (nơi duy nhất lập hợp
   đồng) truyền danh sách rỗng nên không chọn được ai. */
function ChonNguoiCoSan({
  label,
  goiY,
  boQua,
  onChon,
}: {
  label: string;
  goiY: Pick<KhachHang, 'id' | 'hoTen' | 'soDienThoai'>[];
  boQua: Set<string>;
  onChon: (k: Pick<KhachHang, 'id' | 'hoTen' | 'soDienThoai'>) => void;
}) {
  const t = useT();
  const uid = useId();
  const [tim, setTim] = useState('');
  const [mo, setMo] = useState(false);
  const tu = useDebouncedValue(tim.trim(), 300);
  const timDuoc = useKhachHangChon(tu, mo && tu.length >= 2);
  const ketQua: Pick<KhachHang, 'id' | 'hoTen' | 'soDienThoai' | 'maKhachHang'>[] = (
    tu.length >= 2 ? (timDuoc.data?.items ?? []) : goiY.map((k) => ({ ...k, maKhachHang: '' }))
  ).filter((k) => !boQua.has(k.id));

  return (
    <div className="relative">
      <input
        id={`${uid}-tim`}
        className="field"
        value={tim}
        placeholder={t('hopDong.themNguoiCoSan')}
        aria-label={label}
        autoComplete="off"
        onFocus={() => setMo(true)}
        onBlur={() => setTimeout(() => setMo(false), 150)}
        onChange={(e) => {
          setTim(e.target.value);
          setMo(true);
        }}
      />
      {mo && (tu.length >= 2 || ketQua.length > 0) ? (
        <ul className="absolute z-20 mt-1 max-h-64 w-full overflow-y-auto rounded-control border border-line bg-surface py-1 shadow-lg">
          {tu.length >= 2 && timDuoc.isFetching && ketQua.length === 0 ? (
            <li className="px-3 py-2 text-sm text-muted">{t('state.dangTai')}</li>
          ) : null}
          {tu.length >= 2 && !timDuoc.isFetching && ketQua.length === 0 ? (
            <li className="px-3 py-2 text-sm text-muted">{t('hopDong.khongThayNguoi')}</li>
          ) : null}
          {ketQua.map((k) => (
            <li key={k.id}>
              <button
                type="button"
                className="flex w-full flex-col items-start px-3 py-1.5 text-left hover:bg-brand-soft"
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => {
                  onChon(k);
                  setTim('');
                  setMo(false);
                }}
              >
                <span className="text-sm font-medium text-ink">{k.hoTen}</span>
                <span className="text-xs text-muted">
                  {[k.maKhachHang, k.soDienThoai].filter(Boolean).join(' · ')}
                </span>
              </button>
            </li>
          ))}
        </ul>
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
          <NgayInput
            id={`${uid}-ns`}
            className="field"
            value={ngaySinh}
            onChange={(e) => setNgaySinh(e.target.value)}
          />
        </label>
        <label className="space-y-1 text-sm" htmlFor={`${uid}-gt`}>
          <span>{t('chung.gioiTinh')}</span>
          <select id={`${uid}-gt`} className="field" value={gioiTinh} onChange={(e) => setGioiTinh(e.target.value)}>
            <option value="">—</option>
            <option value="nam">{t('hoiVien.gioiTinh.nam')}</option>
            <option value="nu">{t('hoiVien.gioiTinh.nu')}</option>
            <option value="khac">{t('hoiVien.gioiTinh.khac')}</option>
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
