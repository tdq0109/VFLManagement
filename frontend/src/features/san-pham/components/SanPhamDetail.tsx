'use client';

import type { ReactNode } from 'react';
import { Receipt, Tag } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { Button, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { hasMinRole } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { fmtDate, money } from '@/lib/format';
import {
  donGiaMoiBuoi,
  giaBanCua,
  giaGomVat,
  giaMoiNguoi,
  giaTheoKhuyenMai,
  tienThue,
  thueSuatCua,
} from '../gia';
import {
  LOAI_SAN_PHAM_KHOA,
  SAN_PHAM_STATUS_KHOA,
  type KhuyenMai,
  type SanPham,
  type SanPhamStatus,
} from '../types';
import { NhomCon, PhamViClb, QuyCach } from './NhanSanPham';
import { FreeServiceUsesPanel } from './FreeServiceUsesPanel';
import { PhienBanGiaPanel } from './PhienBanGiaPanel';

/* Ngăn chi tiết một sản phẩm, đọc từ trên xuống theo đúng thứ tự người dùng
   quan tâm:

   1. Nó là gì và còn bán không (đầu ngăn).
   2. Giá niêm yết — giá bán duy nhất: khách trả bao nhiêu, thuế bao nhiêu.
   3. Khuyến mãi nào đang áp lên món này, ra còn bao nhiêu.
   4. Quy cách, phạm vi CLB, mô tả — phần ít đổi nhất nên để cuối.

   Không có khối doanh số: đã bán bao nhiêu là câu hỏi của màn Báo cáo & thống
   kê, không phải của ngăn sửa giá. */

interface Props {
  sanPham: SanPham;
  actor: UserProfile;
  khuyenMai: KhuyenMai[];
  changingStatus?: boolean;
  onDoiTrangThai: (status: SanPhamStatus) => void;
  onEdit: () => void;
}

function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="grid grid-cols-[9rem_1fr] gap-2 py-1.5 text-sm">
      <span className="text-muted">{label}</span>
      <span className="text-ink">{children}</span>
    </div>
  );
}

function Khoi({ tieuDe, icon: Icon, children }: { tieuDe: string; icon: LucideIcon; children: ReactNode }) {
  return (
    <section className="space-y-2">
      <h3 className="flex items-center gap-1.5 text-sm font-semibold text-muted">
        <Icon className="h-4 w-4 text-brand" aria-hidden />
        {tieuDe}
      </h3>
      {children}
    </section>
  );
}

function OSo({ nhan, children, phu }: { nhan: string; children: ReactNode; phu?: ReactNode }) {
  return (
    <div className="rounded-control border border-line bg-bg/60 px-2.5 py-2">
      <p className="text-xs text-muted">{nhan}</p>
      <p className="mt-0.5 text-sm font-semibold tabular-nums text-ink">{children}</p>
      {phu ? <p className="text-xs text-muted">{phu}</p> : null}
    </div>
  );
}

export function SanPhamDetail({
  sanPham,
  actor,
  khuyenMai,
  changingStatus,
  onDoiTrangThai,
  onEdit,
}: Props) {
  const t = useT();
  const duocSua = hasMinRole(actor, 'manager');
  const dangBan = sanPham.trangThai === 'dang-ban';

  const ap = giaTheoKhuyenMai(sanPham, khuyenMai);
  const thue = thueSuatCua(sanPham);
  const soThue = tienThue(sanPham.giaNiemYet, thue);
  const moiBuoi = donGiaMoiBuoi(sanPham);
  const moiNguoi = giaMoiNguoi(sanPham);

  return (
    <div className="space-y-5">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="text-base font-bold text-ink">{sanPham.ten}</h2>
          <p className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-muted">
            <span className="font-mono">{sanPham.maSanPham}</span>
            <span aria-hidden>·</span>
            <span>{t(LOAI_SAN_PHAM_KHOA[sanPham.loai])}</span>
            <span aria-hidden>·</span>
            <NhomCon sanPham={sanPham} />
          </p>
        </div>
        <div className="flex shrink-0 items-center gap-2">
          <Pill tone={dangBan ? 'ok' : 'default'}>{t(SAN_PHAM_STATUS_KHOA[sanPham.trangThai])}</Pill>
          {duocSua ? (
            <Button size="sm" variant="ghost" onClick={onEdit}>
              {t('action.sua')}
            </Button>
          ) : null}
        </div>
      </div>

      <Khoi tieuDe={t('sanPham.khoiGia')} icon={Receipt}>
        <div className="grid grid-cols-2 gap-2">
          <OSo
            nhan={t('sanPham.giaBan')}
            phu={
              thue > 0
                ? t('sanPham.vatLa', { phanTram: Math.round(thue * 100), soTien: money(soThue) })
                : t('sanPham.khongChiuThue')
            }
          >
            {money(giaBanCua(sanPham))}
          </OSo>
          <OSo nhan={t('sanPham.giaNiemYetChuaVat')}>{money(sanPham.giaNiemYet)}</OSo>
        </div>

        {moiBuoi !== null || moiNguoi !== null ? (
          <p className="text-xs text-muted">
            {[
              moiBuoi !== null ? t('sanPham.moiBuoiLa', { soTien: money(moiBuoi) }) : null,
              moiNguoi !== null ? t('sanPham.moiNguoiLa', { soTien: money(moiNguoi) }) : null,
            ]
              .filter(Boolean)
              .join(' · ')}
          </p>
        ) : null}
      </Khoi>

      <Khoi tieuDe={t('sanPham.khoiKhuyenMai')} icon={Tag}>
        {ap.length === 0 ? (
          <p className="rounded-control border border-line bg-bg/60 px-3 py-2 text-sm text-muted">
            {t('sanPham.khongCoKhuyenMai')}
          </p>
        ) : (
          <ul className="divide-y divide-line rounded-control border border-line">
            {ap.map((x) => (
              <li key={x.khuyenMai.id} className="flex items-center justify-between gap-3 px-3 py-2">
                <span className="min-w-0">
                  <span className="block truncate text-sm text-ink">{x.khuyenMai.ten}</span>
                  <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted">
                    <span className="font-mono">{x.khuyenMai.ma}</span>
                    <span aria-hidden>·</span>
                    <span>{t('sanPham.giamBaoNhieu', { soTien: money(x.giamBaoNhieu) })}</span>
                    <span aria-hidden>·</span>
                    <span>{fmtDate(x.khuyenMai.denNgay)}</span>
                  </span>
                </span>
                <span className="shrink-0 text-right text-sm font-semibold tabular-nums text-ok">
                  {money(giaGomVat(x.giaSauGiam, thue))}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Khoi>

      <div className="divide-y divide-line border-t border-line pt-1">
        <Row label={t('sanPham.quyCach')}>
          <QuyCach sanPham={sanPham} /> {sanPham.soThang || sanPham.soBuoi || sanPham.thoiHanNgay ? null : '—'}
        </Row>
        <Row label={t('sanPham.gioiHanMua')}>
          {sanPham.gioiHanMoiNguoi
            ? t('sanPham.gioiHanMuaGiaTri', { so: sanPham.gioiHanMoiNguoi })
            : t('sanPham.khongGioiHanMua')}
        </Row>
        {sanPham.activationMinAmount != null ? (
          <Row label={t('sanPham.thuToiThieu')}>{money(sanPham.activationMinAmount)}</Row>
        ) : sanPham.thuToiThieuPhanTram != null && sanPham.thuToiThieuPhanTram < 100 ? (
          <Row label={t('sanPham.thuToiThieu')}>{`${sanPham.thuToiThieuPhanTram}%`}</Row>
        ) : null}
        {sanPham.ve ? (
          <Row label={t('sanPham.ve.cauHinh')}>
            {t(`sanPham.ve.dichVu.${sanPham.ve.dichVu}`)} ·{' '}
            {sanPham.ve.cachTinh === 'theo-buoi'
              ? t('sanPham.ve.moTaTheoBuoi', { so: sanPham.ve.soBuoi ?? 0 })
              : t(
                  sanPham.ve.tinhTu === 'lan-dau' ? 'sanPham.ve.moTaTheoNgayLanDau' : 'sanPham.ve.moTaTheoNgay',
                  { so: sanPham.ve.soNgay ?? 0 },
                )}
            {sanPham.ve.hanDung ? ` · ${t('sanPham.ve.moTaHanDung', { so: sanPham.ve.hanDung })}` : ''}
          </Row>
        ) : null}
        <Row label={t('sanPham.canHopDongNhan')}>
          {(sanPham.canHopDong ?? (sanPham.loai === 'mbs' || sanPham.loai === 'pt'))
            ? t('chung.co')
            : t('chung.khong')}
        </Row>
        {sanPham.loai === 'phi-dich-vu' ? (
          <Row label={t('sanPham.phiDung.nhan')}>
            {sanPham.phiDung ? t(`sanPham.phiDung.${sanPham.phiDung}`) : t('sanPham.phiDung.khong')}
          </Row>
        ) : null}
        <Row label={t('chung.cauLacBo')}>
          <PhamViClb sanPham={sanPham} />
        </Row>
        <Row label={t('sanPham.ngayTao')}>{fmtDate(sanPham.ngayTao)}</Row>
        <Row label={t('chung.moTa')}>{sanPham.moTa ?? '—'}</Row>
      </div>

      {sanPham.loai === 'mbs' || sanPham.loai === 'pt' ? (
        <FreeServiceUsesPanel productId={sanPham.id} duocSua={duocSua} />
      ) : null}

      <PhienBanGiaPanel sanPham={sanPham} duocSua={duocSua} />

      {duocSua ? (
        <Button
          variant={dangBan ? 'danger' : 'primary'}
          size="sm"
          disabled={changingStatus}
          onClick={() => onDoiTrangThai(dangBan ? 'ngung-ban' : 'dang-ban')}
        >
          {/* NÚT, không phải trạng thái — khoá riêng, xem ghi chú ở `types.ts`. */}
          {dangBan ? t('sanPham.ngungBanNut') : t('sanPham.moBanLai')}
        </Button>
      ) : null}
    </div>
  );
}
