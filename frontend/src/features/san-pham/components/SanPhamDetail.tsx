'use client';

import type { ReactNode } from 'react';
import { AlertTriangle, Receipt, Tag } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { Button, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { hasMinRole } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { fmtDate, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  BIEN_MONG,
  bienGia,
  canhBaoSanPham,
  donGiaMoiBuoi,
  dongBangGia,
  giaBanCua,
  giaMoiNguoi,
  tienThue,
  thueSuatCua,
} from '../gia';
import {
  LOAI_SAN_PHAM_KHOA,
  SAN_PHAM_STATUS_KHOA,
  type KhuyenMai,
  type NguongGiaInput,
  type SanPham,
  type SanPhamStatus,
} from '../types';
import { GiaSanPanel } from './GiaSanPanel';
import { CanhBaoPills, NhomCon, PhamViClb, QuyCach } from './NhanSanPham';

/* Ngăn chi tiết một sản phẩm, đọc từ trên xuống theo đúng thứ tự người dùng
   quan tâm:

   1. Nó là gì và còn bán không (đầu ngăn).
   2. Giá: khách trả bao nhiêu, thuế bao nhiêu, giảm được tới đâu — kèm ô đặt
      giá sàn cho Giám đốc.
   3. Khuyến mãi nào đang kéo giá món này, ra còn bao nhiêu, có phá sàn không.
   4. Quy cách, phạm vi CLB, mô tả — phần ít đổi nhất nên để cuối.

   Không có khối doanh số: đã bán bao nhiêu là câu hỏi của màn Báo cáo & thống
   kê, không phải của ngăn sửa giá.

   HAI RANH GIỚI GIẢM GIÁ nằm cạnh nhau trong khối giá, cố ý: giá sàn là ranh
   giới tài chính (Giám đốc đặt), trần ưu đãi là ranh giới thương mại (chính
   sách của gói). Sale chạm cái nào trước thì dừng ở đó, và "mức thấp nhất được
   bán" là số cao hơn trong hai số ấy. */

interface Props {
  sanPham: SanPham;
  actor: UserProfile;
  khuyenMai: KhuyenMai[];
  changingStatus?: boolean;
  settingFloor?: boolean;
  floorFieldErrors?: Record<string, string>;
  onDatGiaSan: (input: NguongGiaInput) => void;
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
      <p className="text-[11px] text-muted">{nhan}</p>
      <p className="mt-0.5 text-sm font-semibold tabular-nums text-ink">{children}</p>
      {phu ? <p className="text-[11px] text-muted">{phu}</p> : null}
    </div>
  );
}

export function SanPhamDetail({
  sanPham,
  actor,
  khuyenMai,
  changingStatus,
  settingFloor,
  floorFieldErrors,
  onDatGiaSan,
  onDoiTrangThai,
  onEdit,
}: Props) {
  const t = useT();
  const duocSua = hasMinRole(actor, 'manager');
  const dangBan = sanPham.trangThai === 'dang-ban';

  const { ap, giaTotNhat } = dongBangGia(sanPham, khuyenMai);
  /* Chỉ dùng cho thanh dư địa và ngưỡng "biên mỏng"; không còn là một ô riêng. */
  const duDia = bienGia(sanPham);
  const canhBao = canhBaoSanPham(sanPham, khuyenMai);
  const tiLeSan = sanPham.giaNiemYet > 0 ? Math.min(100, (sanPham.giaSan / sanPham.giaNiemYet) * 100) : 0;
  const thue = thueSuatCua(sanPham);
  const soThue = tienThue(sanPham.giaNiemYet, thue);
  const moiBuoi = donGiaMoiBuoi(sanPham);
  const moiNguoi = giaMoiNguoi(sanPham);

  return (
    <div className="space-y-5">
      <div className="space-y-2">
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
        <CanhBaoPills canhBao={canhBao} bo={['ngung-ban']} />
      </div>

      <Khoi tieuDe={t('sanPham.khoiGia')} icon={Receipt}>
        <div className="grid grid-cols-3 gap-2">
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
          {/* MỘT ô cho ngưỡng bán thấp nhất. Trước đây chỗ này có bốn ô — biên
              giá, giá sàn, ưu đãi tối đa, thấp nhất được bán — mà cả bốn nói
              cùng một con số, chỉ khác đơn vị. */}
          <OSo
            nhan={t('sanPham.giaSan')}
            phu={
              duDia !== null ? t('sanPham.giamToiDaLa', { phanTram: Math.round(duDia * 100) }) : undefined
            }
          >
            {sanPham.giaSan > 0 ? (
              money(sanPham.giaSan)
            ) : (
              <span className="text-bad">{t('sanPham.chuaDat')}</span>
            )}
          </OSo>
        </div>

        {/* Phần tô là khoảng còn được phép giảm; hết phần tô là chạm sàn. */}
        <div className="h-1.5 w-full overflow-hidden rounded-full bg-bg" aria-hidden>
          <div
            className={cn(
              'h-full rounded-full',
              duDia !== null && duDia < BIEN_MONG ? 'bg-warn' : 'bg-brand',
            )}
            style={{ width: `${tiLeSan}%` }}
          />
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

        <GiaSanPanel
          sanPham={sanPham}
          actor={actor}
          fieldErrors={floorFieldErrors}
          submitting={settingFloor}
          onSubmit={onDatGiaSan}
        />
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
                  <span className="flex flex-wrap items-center gap-1.5 text-[11px] text-muted">
                    <span className="font-mono">{x.khuyenMai.ma}</span>
                    <span aria-hidden>·</span>
                    <span>{t('sanPham.giamBaoNhieu', { soTien: money(x.giamBaoNhieu) })}</span>
                    <span aria-hidden>·</span>
                    <span>{fmtDate(x.khuyenMai.denNgay)}</span>
                  </span>
                </span>
                <span className="shrink-0 text-right">
                  <span
                    className={cn(
                      'block text-sm font-semibold tabular-nums',
                      x.duoiGiaSan ? 'text-bad' : 'text-ok',
                    )}
                  >
                    {money(Math.round(x.giaSauGiam * (1 + thue)))}
                  </span>
                  {x.duoiGiaSan ? (
                    <span className="inline-flex items-center gap-1 text-[11px] font-medium text-bad">
                      <AlertTriangle className="h-3 w-3" aria-hidden />
                      {t('sanPham.duoiGiaSan')}
                    </span>
                  ) : x.quaUuDaiToiDa ? (
                    <span className="text-[11px] font-medium text-warn">{t('sanPham.quaUuDaiToiDa')}</span>
                  ) : null}
                </span>
              </li>
            ))}
          </ul>
        )}
        {ap.length > 0 ? (
          <p className="text-xs text-muted">
            {t('sanPham.giaBanThapNhat', { soTien: money(Math.round(giaTotNhat * (1 + thue))) })}
          </p>
        ) : null}
      </Khoi>

      <div className="divide-y divide-line border-t border-line pt-1">
        <Row label={t('sanPham.quyCach')}>
          <QuyCach sanPham={sanPham} /> {sanPham.soThang || sanPham.soBuoi || sanPham.thoiHanNgay ? null : '—'}
        </Row>
        <Row label={t('sanPham.hanDung')}>
          {sanPham.thoiHanNgay ? t('sanPham.soNgayGiaTri', { so: sanPham.thoiHanNgay }) : '—'}
        </Row>
        <Row label={t('sanPham.gioiHanMua')}>
          {sanPham.gioiHanMoiNguoi
            ? t('sanPham.gioiHanMuaGiaTri', { so: sanPham.gioiHanMoiNguoi })
            : t('sanPham.khongGioiHanMua')}
        </Row>
        <Row label={t('chung.cauLacBo')}>
          <PhamViClb sanPham={sanPham} />
        </Row>
        <Row label={t('sanPham.ngayTao')}>{fmtDate(sanPham.ngayTao)}</Row>
        <Row label={t('chung.moTa')}>{sanPham.moTa ?? '—'}</Row>
      </div>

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
