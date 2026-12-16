'use client';

import { useState } from 'react';
import { Ban, CheckCircle2, Pencil, UserCog } from 'lucide-react';
import { Button, Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { PHUONG_THUC_KHOA } from '@/features/ban-hang-quay/types';
import type { UserProfile } from '@/lib/auth/types';
import type { TaiKhoanNhanTien } from '@/lib/api/types';
import { fmtDate, fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  buocKeTiep,
  coTheThuTien,
  conPhaiThu,
  daDatNguong,
  daThuDu,
  ngayKetThucGoi,
  suaDuocNoiDung,
  thanhTienDong,
  tienChoXacMinh,
  tienDaThu,
  trangThaiHienThi,
  viSaoKhongChuyenDuoc,
} from '../hop-dong';
import { lyDoThanhChu } from '../lyDo';
import {
  HANH_DONG_KHOA,
  TRANG_THAI_HOP_DONG_KHOA,
  type HopDong,
  type ThanhToanInput,
  type TrangThaiHopDong,
} from '../types';
import { BangTongTien } from './BangTongTien';
import { KyHopDongForm } from './KyHopDongForm';
import { StepHopDong } from './StepHopDong';
import { TaiLieuHopDongPanel } from './TaiLieuHopDongPanel';
import { PhuLucPanel } from './PhuLucPanel';
import { ThuTienForm } from './ThuTienForm';
import { LichTraGopPanel } from './LichTraGopPanel';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { EarlyActivateButton, StartApprovalActions } from '@/features/contract-start';
import { TrangThaiPill } from './TrangThaiPill';
/* ĐIỂM MÓC ĐỢT C (giám sát): khu của c_tien và c_donhang — không xoá dòng import / thẻ gắn. */
import { BienNhanNut, CongNoHopDong } from '@/features/tien';
import { BoSungThoiHan } from '@/features/hoi-vien';
import { DuyetGiamTayKhu } from './DuyetGiamTayKhu';
import { SaleBanChon, type NguoiBan } from './SaleBanChon';

/* Chi tiết hợp đồng + nút đi tiếp trong máy trạng thái.

   Mọi quyết định "được đi tiếp hay không" lấy từ viSaoKhongChuyenDuoc(), đừng
   viết lại điều kiện ở đây. Nút bị chặn thì hiện luôn câu lý do bên dưới. */

interface Props {
  hopDong: HopDong;
  actor: Pick<UserProfile, 'id' | 'role' | 'permissions' | 'branchPermissions'>;
  /** Tài khoản của CLB BÁN hợp đồng — xem ghi chú ở `ThuTienForm`. */
  taiKhoanNhanTien?: TaiKhoanNhanTien;
  chuyenPending?: boolean;
  thuPending?: boolean;
  /** Người dùng có grant PAYMENT_CONFIRM tại CLB bán không. Backend vẫn kiểm lại. */
  duocXacNhanThu?: boolean;
  xacNhanPending?: boolean;
  thuFieldErrors?: Record<string, string>;
  onEdit: () => void;
  /** `chuKy` chỉ đi kèm ở bước ký; các bước khác bỏ trống. */
  onChuyen: (den: TrangThaiHopDong, chuKy?: string | null) => void;
  /** `khoaLanThu`: khoá chống lặp của phiên thu đang mở (ThuTienForm giữ). */
  onThanhToan: (input: ThanhToanInput, khoaLanThu: string) => void;
  /** Nút "Xác nhận đã thanh toán". Bỏ trống = màn này không bày nút đó. */
  onXacNhanDaThanhToan?: () => void;
  /** 31/10: danh sách Sale + PT để gán người bán. Bỏ trống = không cho đổi ở đây. */
  saleOptions?: readonly NguoiBan[];
  onGanNguoiBan?: (saleBanIds: string[]) => void;
  ganNguoiBanPending?: boolean;
}

function Muc({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs uppercase tracking-wide text-muted">{label}</dt>
      <dd className="truncate text-sm text-ink">{children}</dd>
    </div>
  );
}

export function HopDongDetail({
  hopDong,
  actor,
  taiKhoanNhanTien,
  chuyenPending,
  thuPending,
  duocXacNhanThu = false,
  xacNhanPending,
  thuFieldErrors,
  onEdit,
  onChuyen,
  onThanhToan,
  onXacNhanDaThanhToan,
  saleOptions,
  onGanNguoiBan,
  ganNguoiBanPending,
}: Props) {
  /* Nhóm Hợp đồng chưa chuyển i18n; `t` ở đây chỉ để đọc bảng nhãn phương
     thức thanh toán, vốn đã thành khoá cùng nhóm Quầy. */
  const t = useT();
  const daThu = tienDaThu(hopDong);
  /* Tiền đã ghi phiếu nhưng chưa ai xác minh — hiện riêng, không tính là đã thu. */
  const choXacMinh = tienChoXacMinh(hopDong);
  const daHoanTat = daThuDu(hopDong);
  /* Hợp đồng cũ có thể đã được xác minh tiền trước khi workflow được chốt bán. Vì
     `cho-xac-minh` chỉ tồn tại khi còn phiếu pending, đừng bắt người dùng gửi lại một phiếu
     đã confirmed; bước thật tiếp theo của backend là phát hành. */
  /* "Chờ kích hoạt" chỉ còn việc cho người bấm khi có gói VƯỚNG điều kiện (pending) — bấm là
     thử kích hoạt lại. Gói chỉ hẹn ngày (scheduled) thì không có nút: hợp đồng tự sang "Đã kích
     hoạt" khi lượt quét kích hoạt gói tới ngày (QĐ10). */
  const coGoiVuong = (hopDong.goiDaCap ?? []).some((g) => g.trangThai === 'pending');
  const ke =
    /* 03/11: đạt "% thu tối thiểu" của gói (đặt cọc) là phát hành được — không đợi thu đủ. */
    hopDong.trangThai === 'cho-thu-tien' && daDatNguong(hopDong) && choXacMinh === 0
      ? 'da-phat-hanh'
      : hopDong.trangThai === 'cho-kich-hoat' && !coGoiVuong
        ? null
        : buocKeTiep(hopDong.trangThai);
  const lyDoChan = ke ? viSaoKhongChuyenDuoc(hopDong, ke, actor) : null;
  /* Nút huỷ: backend lọc sẵn theo mã huỷ của bước hiện tại (ORD-03) trong allowedActions —
     dùng nó khi có, để người chắc chắn nhận 403 không thấy một nút không quay lại được. */
  const huyDuoc =
    viSaoKhongChuyenDuoc(hopDong, 'da-huy', actor) === null &&
    (hopDong.allowedActions ? hopDong.allowedActions.includes('da-huy') : true);
  /* Bước ký có khung ký tay riêng, nút của nó thay cho nút đi tiếp chung —
     nếu không thì cùng một hành động có hai nút, một cái nuốt mất chữ ký. */
  const dangKy = ke === 'da-ky' && lyDoChan === null;
  /* Mỗi lúc MỘT nút đi tiếp (phản hồi 29/10: "Xác nhận đã thanh toán" và "Chốt bán" trông như cùng
     một việc).
     - "Xác nhận đã thanh toán" chỉ có việc khi còn phiếu thu CHỜ xác nhận: không có phiếu nào thì
       bấm chỉ nhận lỗi "chưa có phiếu thu", còn đã thu đủ thì bước kế là Phát hành.
     - Khi nút đó hiện, nó đã gồm luôn Chốt bán (báo giá → chờ thu tiền) và Phát hành khi thu đủ
       (ContractPaymentConfirmationService), nên ẩn nút bước kế Chốt bán / Phát hành để khỏi hai
       đường cho cùng một kết quả. Các bước khác (ký, kích hoạt) vẫn hiện như cũ.
     Người không giữ PAYMENT_CONFIRM tại CLB bán không thấy nút này (trước là nút xám): họ đi đường
     bước kế ("Gửi kế toán xác minh"), backend vẫn kiểm quyền. */
  const hienXacNhan = !!onXacNhanDaThanhToan && duocXacNhanThu && !daHoanTat && choXacMinh > 0;
  const anBuocVi1Nut =
    hienXacNhan && (ke === 'cho-thu-tien' || ke === 'cho-xac-minh' || ke === 'da-phat-hanh');
  /* Đã thu đủ nghĩa là không còn gì để xác nhận. Dùng cùng hàm mà bảng tổng tiền dùng, để
     nút và con số trên màn không bao giờ nói hai chuyện khác nhau. */

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div className="text-base font-bold text-ink">{hopDong.maHopDong}</div>
          <div className="text-sm text-muted">
            {hopDong.hoiVienTen}
            {hopDong.hoiVienSdt ? ` · ${hopDong.hoiVienSdt}` : ''}
          </div>
        </div>
        <TrangThaiPill status={trangThaiHienThi(hopDong)} />
      </div>

      <StepHopDong trangThai={hopDong.trangThai} />

      {/* Business 14/12: a contract may be created and printed without these; staff add them later. */}
      {hopDong.thongTinKhachThieu && hopDong.thongTinKhachThieu.length > 0 ? (
        <div role="status" className="rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
          {t('hopDong.thieuThongTinKhach', { truong: hopDong.thongTinKhachThieu.join(', ') })}
        </div>
      ) : null}

      <dl className="grid grid-cols-2 gap-3">
        <Muc label={t('chung.cauLacBo')}>{hopDong.locationName ?? '—'}</Muc>
        <Muc label={t('hopDong.nguoiLap')}>{hopDong.nguoiLapTen}</Muc>

        <Muc label={t('hopDong.ngayLap')}>{fmtDate(hopDong.ngayLap)}</Muc>
        <Muc label={t('hopDong.hieuLuc')}>
          {hopDong.ngayBatDau
            ? `${fmtDate(hopDong.ngayBatDau)} → ${hopDong.ngayKetThuc ? fmtDate(hopDong.ngayKetThuc) : '—'}`
            : '—'}
        </Muc>
        {hopDong.trangThai === 'cho-kich-hoat' && hopDong.ngayBatDauDuKien ? (
          <Muc label={t('dcHopDong.ngayBatDauDuKien')}>{fmtDate(hopDong.ngayBatDauDuKien)}</Muc>
        ) : null}
        {hopDong.ngayChamDut ? (
          <Muc label={t('dcHopDong.ngayChamDut')}>{fmtDate(hopDong.ngayChamDut)}</Muc>
        ) : null}
        {hopDong.nguoiXacMinhTen ? (
          <Muc label={t('hopDong.keToanXacMinh')}>{hopDong.nguoiXacMinhTen}</Muc>
        ) : null}
        {hopDong.ngayKy ? (
          <Muc label={t('hopDong.ngayKy')}>{fmtDate(hopDong.ngayKy)}</Muc>
        ) : null}
      </dl>

      {/* 31/10: người bán (nhân viên tư vấn) — doanh số tính theo người gán ở đây, KHÔNG theo người lập
          (admin, lễ tân lập hộ). Gán / đổi được ở mọi bước còn hiệu lực. */}
      <NguoiBanKhu
        hopDong={hopDong}
        saleOptions={saleOptions}
        onGan={onGanNguoiBan}
        pending={ganNguoiBanPending}
      />

      <Table>
        <thead>
          <tr>
            <Th>{t('chung.sanPham')}</Th>
            <Th align="right">{t('hopDong.donGia')}</Th>
            <Th align="right">{t('chung.soLuongTat')}</Th>
            <Th align="right">{t('hopDong.thanhTien')}</Th>
          </tr>
        </thead>
        <tbody>
          {hopDong.dong.map((d) => (
            <tr key={d.sanPhamId}>
              <Td>
                <div>{d.ten}</div>
                <HieuLucDong dong={d} />
                <NgayBatDauDong dong={d} hopDong={hopDong} actor={actor} />
                {d.nguoiThamGia && d.nguoiThamGia.length > 0 ? (
                  <div className="mt-1 text-xs text-muted">
                    {t('hopDong.nguoiThamGia')}: {d.nguoiThamGia.map((n) => n.hoTen).join(', ')}
                  </div>
                ) : null}
                {/* V48: quà tặng kèm của dòng (từ chương trình khuyến mãi hoặc nhập tay). */}
                {d.tangThang || d.tangNgay || d.tangBuoi || d.quaTang ? (
                  <div className="mt-1 text-xs font-medium text-brand-ink">
                    {[
                      d.tangThang ? t('khuyenMai.qua.thang', { n: d.tangThang }) : null,
                      d.tangNgay ? t('khuyenMai.qua.ngay', { n: d.tangNgay }) : null,
                      d.tangBuoi ? t('khuyenMai.qua.buoi', { n: d.tangBuoi }) : null,
                      d.quaTang ?? null,
                    ]
                      .filter(Boolean)
                      .join(' · ')}
                  </div>
                ) : null}
              </Td>
              <Td align="right">{money(d.donGia)}</Td>
              <Td align="right">{d.soLuong}</Td>
              <Td align="right" className="font-semibold">
                {money(thanhTienDong(d))}
              </Td>
            </tr>
          ))}
        </tbody>
      </Table>

      <BangTongTien
        dong={hopDong.dong}
        khuyenMai={hopDong.khuyenMai}
        daThu={daThu}
        choXacMinh={choXacMinh}
        nguonGiam={hopDong.nguonGiam}
      />

      {/* ĐIỂM MÓC ĐỢT C — PAY-12 công nợ (c_tien), ORD-01 duyệt giảm tay (c_donhang). */}
      <CongNoHopDong hopDongId={hopDong.id} locationId={hopDong.locationId} />
      <DuyetGiamTayKhu
        hopDongId={hopDong.id}
        locationId={hopDong.locationId}
        trangThai={hopDong.trangThai}
      />

      {hopDong.thanhToan.length > 0 ? (
        <div className="space-y-1">
          <h3 className="text-sm font-bold text-ink">{t('hopDong.phieuThu')}</h3>
          <ul className="divide-y divide-line text-sm">
            {/* Biến vòng lặp KHÔNG đặt tên `t` — `t` nay là hàm dịch của `useT()`. */}
            {hopDong.thanhToan.map((tt) => (
              <li key={tt.id} className="flex items-baseline justify-between gap-2 py-1.5">
                <span className={cn('text-muted', tt.daHuy && 'line-through')}>
                  {fmtDateTime(tt.luc)} · {t(PHUONG_THUC_KHOA[tt.phuongThuc])} · {tt.nguoiThuTen}
                  {tt.daHuy
                    ? tt.lyDoHuy
                      ? t('hopDong.daHuyPhieuCoLyDo', { lyDo: tt.lyDoHuy })
                      : t('hopDong.daHuyPhieu')
                    : ''}
                </span>
                <span
                  className={cn(
                    'shrink-0 font-semibold tabular-nums',
                    tt.daHuy ? 'text-muted line-through' : 'text-ink',
                  )}
                >
                  {money(tt.soTien)}
                </span>
                {/* ĐIỂM MÓC ĐỢT C — PAY-08 in biên nhận (c_tien). */}
                <BienNhanNut phieuThuId={tt.id} daHuy={!!tt.daHuy} />
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {/* 03/11 — đặt cọc / trả góp: mức thu tối thiểu và lịch kỳ góp. */}
      <LichTraGopPanel
        hopDong={hopDong}
        duocSua={
          hopDong.trangThai !== 'da-huy' &&
          hopDong.trangThai !== 'da-cham-dut' &&
          ['CONTRACT_CONFIRM', 'SALES_WRITE'].some((m) => coQuyenTaiClb(actor, m, hopDong.locationId))
        }
      />

      {/* 03/11: sau phát hành / ký / kích hoạt vẫn thu tiếp các kỳ còn lại. */}
      {hopDong.trangThai === 'cho-thu-tien' || (coTheThuTien(hopDong) && conPhaiThu(hopDong) > 0) ? (
        <ThuTienForm
          key={hopDong.id}
          hopDong={hopDong}
          taiKhoanNhanTien={taiKhoanNhanTien}
          submitting={thuPending}
          fieldErrors={thuFieldErrors}
          onSubmit={onThanhToan}
        />
      ) : null}

      {dangKy ? (
        <KyHopDongForm
          hopDong={hopDong}
          submitting={chuyenPending}
          onKy={(chuKy) => onChuyen('da-ky', chuKy)}
        />
      ) : null}

      {hopDong.chuKy ? (
        <div className="space-y-1">
          <h3 className="text-sm font-bold text-ink">{t('hopDong.chuKyHoiVien')}</h3>
          {/* Ảnh là data URL PNG nền trong do chính khung ký sinh ra —
              `next/image` không thêm được gì cho ảnh nhúng, chỉ thêm cấu hình. */}
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img
            src={hopDong.chuKy.anh}
            alt={t('hopDong.chuKyCua', {
              ten: hopDong.chuKy.nguoiKyTen ?? hopDong.hoiVienTen,
            })}
            className="h-24 w-full max-w-xs rounded-control border border-line bg-surface object-contain"
          />
          <p className="text-xs text-muted">
            {hopDong.chuKy.nguoiKyTen ?? hopDong.hoiVienTen} · {fmtDateTime(hopDong.chuKy.luc)}
          </p>
        </div>
      ) : null}

      {hopDong.lyDoChamDut ? (
        <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
          {t('dcHopDong.lyDoChamDut', { lyDo: hopDong.lyDoChamDut })}
        </p>
      ) : null}

      {hopDong.ghiChu ? (
        <p className="rounded-control bg-brand-tint px-3 py-2 text-sm text-ink">{hopDong.ghiChu}</p>
      ) : null}

      <TaiLieuHopDongPanel hopDong={hopDong} />

      <PhuLucPanel contractId={hopDong.id} />

      {/* Link sang gói đã sinh (§16.1).

          Thiếu khối này thì khi kích hoạt bị chặn, người dùng đọc được "Chờ kích hoạt" mà
          không có đường đi tới chỗ sửa. Trạng thái hiện ở đây là của GÓI, không phải của hợp
          đồng — hai thứ khác nhau, và gộp chúng chính là nhầm lẫn đang phải xoá. */}
      {(hopDong.goiDaCap?.length ?? 0) > 0 ? (
        <div className="space-y-1">
          <h3 className="text-sm font-bold text-ink">{t('hopDong.goiSinhRa')}</h3>
          <ul className="space-y-1 text-sm">
            {hopDong.goiDaCap!.map((g) => (
              <li key={g.id} className="space-y-1">
              <div className="flex items-center justify-between gap-2">
                {/* Mang theo CẢ hoiVienId: màn Hội viên mở hồ sơ theo id hồ sơ, không tra
                    ngược được từ id gói. Bản cũ chỉ gửi `?goi=` nên màn chỉ hiện danh sách và
                    người dùng phải tự tìm lại hội viên rồi bấm sang tab Gói (F-03).

                    Không có hoiVienId (khách chưa có hồ sơ) thì vẫn cho bấm — màn sẽ mở danh
                    sách, và đó là nơi gần nhất có ích. */}
                <a
                  href={hopDong.hoiVienId
                    ? `/hoi-vien?hoiVien=${hopDong.hoiVienId}&goi=${g.id}`
                    : `/hoi-vien?goi=${g.id}`}
                  className="font-medium text-brand-ink underline underline-offset-2"
                >
                  {g.maGoi}
                </a>
                <Pill tone={g.trangThai === 'active' ? 'ok' : 'warn'}>{g.trangThai}</Pill>
              </div>
              {/* Phản hồi 30/10: gói vướng thì nói vì sao NGAY ở đây, và nếu vướng thời hạn thì cho sửa
                  tại chỗ — trước đó phải sang màn Hội viên mới thấy lý do. Lưu xong thì chạy lại chính
                  lệnh "Kích hoạt gói" của hợp đồng: nó kích hoạt gói và đóng hợp đồng cùng lúc. */}
              {g.trangThai === 'pending' && g.lyDoVuong ? (
                <div className="rounded-control bg-pill-warn-bg px-3 py-2 text-xs text-pill-warn-fg">
                  <p>{t('hopDong.kichHoat.lyDo', { lyDo: g.lyDoVuong })}</p>
                  {g.maVuong === 'DURATION_DEFINED' ? (
                    <BoSungThoiHan
                      goiId={g.id}
                      dangThuLai={!!chuyenPending}
                      onXong={() => onChuyen('da-kich-hoat')}
                    />
                  ) : null}
                </div>
              ) : null}
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {hopDong.lichSu.length > 0 ? (
        <div className="space-y-1">
          <h3 className="text-sm font-bold text-ink">{t('hopDong.nhatKy')}</h3>
          <ul className="space-y-1 text-sm text-muted">
            {hopDong.lichSu.map((m, i) => (
              <li key={`${m.luc}-${i}`}>
                {fmtDateTime(m.luc)} · {t(TRANG_THAI_HOP_DONG_KHOA[m.trangThai])} · {m.nguoiTen}
                {m.ghiChu ? ` — ${m.ghiChu}` : ''}
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      <div className="space-y-2 border-t border-line pt-3">
        <div className="flex flex-wrap justify-end gap-2">
          {suaDuocNoiDung(hopDong) ? (
            <Button variant="ghost" onClick={onEdit}>
              <Pencil className="h-4 w-4" />
              {t('hopDong.suaBaoGia')}
            </Button>
          ) : null}
          {huyDuoc ? (
            <Button variant="ghost" onClick={() => onChuyen('da-huy')}>
              <Ban className="h-4 w-4" />
              {t(HANH_DONG_KHOA['da-huy'])}
            </Button>
          ) : null}
          {/* Nút một-bước: xác nhận đã thu tiền. Backend gộp phần còn lại của quy trình —
              xác nhận phiếu, đặt mốc Won, cấp gói nếu đã thu đủ — trong một transaction.

              Ẩn khi thiếu quyền là để người không có grant khỏi bấm rồi mới nhận 403; nó
              KHÔNG phải cơ chế bảo vệ, backend vẫn kiểm PAYMENT_CONFIRM tại CLB bán. */}
          {hienXacNhan ? (
            <Button
              disabled={xacNhanPending}
              onClick={onXacNhanDaThanhToan}
            >
              <CheckCircle2 className="h-4 w-4" />
              {xacNhanPending ? t('hopDong.xacNhan.dangXuLy') : t('hopDong.xacNhan.nut')}
            </Button>
          ) : null}
          {ke && !dangKy && !anBuocVi1Nut ? (
            <Button
              disabled={lyDoChan !== null || chuyenPending}
              onClick={() => onChuyen(ke)}
            >
              {chuyenPending ? t('hopDong.dangXuLy') : t(HANH_DONG_KHOA[ke])}
            </Button>
          ) : null}
        </div>
        {ke && lyDoChan ? (
          <p className="text-right text-xs text-warn">{lyDoThanhChu(t, lyDoChan)}</p>
        ) : null}
      </div>
    </div>
  );
}

/** Ngày bắt đầu → kết thúc của RIÊNG gói sinh từ dòng: mua cùng lúc nhiều gói thì mỗi gói một khoảng.
    Gói đã kích hoạt lấy hạn thật (backend); chưa kích hoạt thì tính từ ngày hẹn của dòng, cùng luật với
    form lập; không hẹn ngày thì tính từ lúc kích hoạt. Dòng không có thời hạn (bán lẻ) không hiện gì. */
function HieuLucDong({ dong: d }: { dong: HopDong['dong'][number] }) {
  const t = useT();
  if (d.hieuLucTu) {
    return (
      <div className="mt-1 text-xs text-muted">
        {t('hopDong.dong.hieuLuc', {
          tu: fmtDate(d.hieuLucTu),
          den: d.hieuLucDen ? fmtDate(d.hieuLucDen) : '—',
        })}
      </div>
    );
  }
  if (!d.soThang && !d.soNgay) return null;
  if (!d.ngayBatDau) {
    return <div className="mt-1 text-xs text-muted">{t('hopDong.dong.tuKichHoat')}</div>;
  }
  const ketThuc = ngayKetThucGoi(d.ngayBatDau, d.soThang, d.soNgay);
  return (
    <div className="mt-1 text-xs text-muted">
      {t('hopDong.dong.hieuLucDuKien', {
        tu: fmtDate(d.ngayBatDau),
        den: ketThuc ? fmtDate(ketThuc) : '—',
      })}
    </div>
  );
}

/** Bug log row 16: far start date waiting for a director, and early activation of a waiting package. */
function NgayBatDauDong({
  dong: d,
  hopDong,
  actor,
}: {
  dong: HopDong['dong'][number];
  hopDong: HopDong;
  actor: Pick<UserProfile, 'permissions' | 'branchPermissions'>;
}) {
  const t = useT();
  const duyet = d.startApprovalStatus === 'pending' && d.orderItemId
    && coQuyenTaiClb(actor, 'CONTRACT_START_APPROVE', hopDong.locationId);
  const kichHoatSom = d.earlyActivationMembershipId
    && coQuyenTaiClb(actor, 'MEMBERSHIP_EARLY_ACTIVATE', hopDong.locationId);
  if (!d.startApprovalStatus && !kichHoatSom) return null;
  return (
    <div className="mt-2 space-y-2">
      {d.startApprovalStatus ? (
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <Pill tone={d.startApprovalStatus === 'pending' ? 'warn' : d.startApprovalStatus === 'approved' ? 'ok' : 'bad'}>
            {t(`contractStart.status.${d.startApprovalStatus}`)}
          </Pill>
          {d.startApprovalNote ? <span className="text-muted">{d.startApprovalNote}</span> : null}
        </div>
      ) : null}
      {duyet && d.orderItemId ? <StartApprovalActions orderItemId={d.orderItemId} /> : null}
      {kichHoatSom && d.earlyActivationMembershipId ? (
        <EarlyActivateButton membershipId={d.earlyActivationMembershipId} packageName={d.ten} />
      ) : null}
    </div>
  );
}

/** Khối "Nhân viên tư vấn" của chi tiết hợp đồng: xem, gán, đổi (31/10). */
function NguoiBanKhu({
  hopDong,
  saleOptions,
  onGan,
  pending,
}: {
  hopDong: HopDong;
  saleOptions?: readonly NguoiBan[];
  onGan?: (saleBanIds: string[]) => void;
  pending?: boolean;
}) {
  const t = useT();
  const daGan = hopDong.saleBan ?? [];
  const [dangSua, setDangSua] = useState(false);
  const [chon, setChon] = useState<string[]>(daGan.map((s) => s.id));
  const doiDuoc =
    !!onGan && !!saleOptions && hopDong.trangThai !== 'da-huy' && hopDong.trangThai !== 'da-cham-dut';

  if (dangSua && saleOptions && onGan) {
    return (
      <div className="space-y-2 rounded-control border border-line p-3">
        <SaleBanChon value={chon} onChange={setChon} options={saleOptions} tenDaBiet={daGan} disabled={pending} />
        <div className="flex justify-end gap-2">
          <Button variant="ghost" size="sm" disabled={pending} onClick={() => setDangSua(false)}>
            {t('action.huy')}
          </Button>
          <Button
            size="sm"
            disabled={pending || chon.length === 0}
            onClick={() => {
              onGan(chon);
              setDangSua(false);
            }}
          >
            {pending ? t('state.dangLuu') : t('action.luu')}
          </Button>
        </div>
      </div>
    );
  }

  return (
    <div
      className={cn(
        'flex flex-wrap items-center justify-between gap-2 rounded-control px-3 py-2 text-sm',
        daGan.length === 0 ? 'bg-pill-warn-bg text-pill-warn-fg' : 'bg-surface',
      )}
    >
      <div className="min-w-0">
        <span className="text-xs uppercase tracking-wide text-muted">{t('hopDong.saleBan.nhan')}</span>
        <div className="font-medium">
          {daGan.length > 0 ? daGan.map((s) => s.hoTen).join(' · ') : t('hopDong.saleBan.chuaGan')}
        </div>
      </div>
      {doiDuoc ? (
        <Button
          variant="ghost"
          size="sm"
          onClick={() => {
            setChon(daGan.map((s) => s.id));
            setDangSua(true);
          }}
        >
          <UserCog className="h-4 w-4" aria-hidden />
          {daGan.length > 0 ? t('hopDong.saleBan.doi') : t('hopDong.saleBan.gan')}
        </Button>
      ) : null}
    </div>
  );
}
