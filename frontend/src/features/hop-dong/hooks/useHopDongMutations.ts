import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { money } from '@/lib/format';
import { hopDongApi } from '../api';
import {
  HANH_DONG_KHOA,
  type ChuyenTrangThaiInput,
  type HopDong,
  type HopDongInput,
  type KyTraGopNhap,
  type OnlineProvider,
  type ThanhToanInput,
} from '../types';
import type { KetQuaXacNhanThanhToan } from '../giaHopDong';

/* Toàn bộ logic ghi của nhóm Hợp đồng. Mọi thao tác đều phát sự kiện banHopDong
   để invalidate hợp đồng, hội viên, công nợ và tổng quan cùng lúc — bán một hợp
   đồng đụng tới cả bốn nhánh.

   Lỗi ProblemDetails không nuốt: màn đọc từ mutation.error để gắn vào ô nhập
   hoặc hiện nguyên câu backend trả về. */

function useLuuVaLamMoi() {
  const qc = useQueryClient();
  return async (hd: HopDong) => {
    qc.setQueryData(keys.hopDong.detail(hd.id), hd);
    await invalidateAffected(qc, 'banHopDong');
  };
}

export function useCreateHopDong() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      /* `phien` = mốc của lần mở form, để hai hợp đồng giống hệt nhau vẫn là hai hợp đồng.
         Xem `HopDongScreen.moPhienSoan`. */
      mutationFn: (vars: { input: HopDongInput; phien: string }) =>
        hopDongApi.create(vars.input, vars.phien),
      onSuccess: async (hd: HopDong) => {
        await luu(hd);
        toast.ok(t('hopDong.daLapBaoGia', { ma: hd.maHopDong }));
      },
      onError: baoLoi,
    }),
  );
}

export function useUpdateHopDong() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: HopDongInput }) =>
        hopDongApi.update(vars.id, vars.input),
      onSuccess: async (hd: HopDong) => {
        await luu(hd);
        toast.ok(t('hopDong.daLuuThayDoi'));
      },
      onError: baoLoi,
    }),
  );
}

/** Một hook cho MỌI bước của máy trạng thái — chốt bán, gửi xác minh, phát
    hành, ký, kích hoạt, huỷ. Thêm bước mới không phải thêm hook. */
export function useChuyenTrangThai() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: ChuyenTrangThaiInput }) =>
        hopDongApi.chuyenTrangThai(vars.id, vars.input),
      onSuccess: async (hd: HopDong, vars) => {
        await luu(hd);
        /* Phản hồi 30/10 (HD-00006 / MEM-000003): lệnh "Kích hoạt gói" trả 200 cả khi gói vẫn vướng —
           tiền đã thu thì không cuộn lại, nên backend không ném. Bản cũ vẫn báo "Kích hoạt gói: HD-…"
           như thể đã xong, người bấm không biết vì sao gói vẫn pending. Còn gói vướng thì nói lý do. */
        const vuong = vars.input.den === 'da-kich-hoat'
          ? (hd.goiDaCap ?? []).find((g) => g.trangThai === 'pending')
          : undefined;
        if (vuong) {
          toast(
            t('hopDong.kichHoat.vanVuong', {
              ma: vuong.maGoi,
              lyDo: vuong.lyDoVuong ?? t('hopDong.xacNhan.chuaKichHoatKhongRo'),
            }),
            'bad',
            10000,
          );
          return;
        }
        toast.ok(
          t('hopDong.daChuyenBuoc', {
            hanhDong: t(HANH_DONG_KHOA[vars.input.den]),
            ma: hd.maHopDong,
          }),
        );
      },
      onError: baoLoi,
    }),
  );
}

export function useThanhToanHopDong() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; input: ThanhToanInput; khoaLanThu: string }) =>
        hopDongApi.thanhToan(vars.id, vars.input, vars.khoaLanThu),
      onSuccess: async (hd: HopDong, vars) => {
        await luu(hd);
        toast.ok(t('hopDong.daGhiNhan', { soTien: money(vars.input.soTien) }));
      },
      onError: baoLoi,
    }),
  );
}

/**
 * Nút "Xác nhận đã thanh toán".
 *
 * `idempotencyKey` do chỗ gọi giữ ỔN ĐỊNH qua các lần bấm lại. Sinh khoá mới mỗi lần bấm sẽ
 * biến một lần retry sau khi mất mạng thành một lệnh thứ hai — và lệnh thứ hai đó cấp gói lần
 * nữa. Backend có chặn bằng trạng thái hợp đồng, nhưng khoá ổn định là lớp đầu tiên.
 *
 * Thông báo phân biệt hai kết quả: thu đủ thì hợp đồng xong và gói đã cấp; thu một phần thì
 * tiền đã vào sổ nhưng chưa có gói nào. Báo "đã hoàn tất" cho cả hai là nói sai với người bán.
 */
export function useXacNhanDaThanhToan() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; idempotencyKey: string }) =>
        hopDongApi.xacNhanDaThanhToan(vars.id, vars.idempotencyKey),
      onSuccess: async (res: KetQuaXacNhanThanhToan) => {
        /* Hợp đồng, công nợ, hội viên và gói đều vừa đổi. Làm mới hết thay vì đoán cái nào
           người dùng sẽ mở tiếp. */
        await Promise.all([
          qc.invalidateQueries({ queryKey: keys.hopDong.all }),
          qc.invalidateQueries({ queryKey: keys.congNo.all }),
          qc.invalidateQueries({ queryKey: keys.tongQuan.all }),
        ]);
        /* Một câu cho mỗi sự việc, rẽ theo `outcome` chứ không tự ghép cờ.

           Bản cũ rẽ theo `idempotentReplay` rồi `daHoanTat`, nên "đã thu đủ nhưng gói chưa
           kích hoạt được" rơi vào nhánh cuối và báo "Còn phải thu 0 ₫ — gói chưa được cấp":
           sai ở cả hai vế, vì đã thu đủ và gói ĐÃ được cấp, chỉ chưa sống.

           Bấm lại một lệnh đã chạy vẫn KHÔNG được nói y như lần đầu: người dùng sẽ tin là vừa
           cấp thêm một gói nữa. Đây đúng cái bẫy mà nút "Cấp gói từ đơn" đã mắc. */
        switch (res.outcome) {
          case 'REPLAY':
            toast.ok(t('hopDong.xacNhan.daXuLyTruocDo'));
            break;
          case 'ACTIVATED':
            toast.ok(t('dcHopDong.xacNhan.daKichHoat'));
            break;
          case 'SCHEDULED':
            /* QĐ10: hợp đồng nay LƯU "Chờ kích hoạt" tới ngày bắt đầu của gói. */
            toast.ok(t('dcHopDong.xacNhan.choKichHoat'));
            break;
          case 'AWAITING_ACTIVATION':
            /* Tông `bad` và để lâu hơn, dù không lệnh nào thất bại: hệ thống đã cầm tiền mà
               khách chưa dùng được gói, và chuyện đó cần ai đó xử lý chứ không phải một dòng
               thông báo trôi qua trong bốn giây. Không dùng `toast.error` vì đây không phải
               lỗi của người bấm. */
            toast(
              t('hopDong.xacNhan.chuaKichHoat', {
                lyDo: res.vuongMacKichHoat[0] ?? t('hopDong.xacNhan.chuaKichHoatKhongRo'),
              }),
              'bad',
              10000,
            );
            break;
          case 'PARTIAL':
            toast.ok(t('hopDong.xacNhan.conPhaiThu', { soTien: res.conPhaiThu }));
            break;
          case 'AWAITING_SIGNATURE':
            /* TC-18: thu đủ chỉ phát hành; ký ở bước riêng (ký trên màn / ký giấy), ký xong mới kích hoạt. */
            toast.ok(t('hopDong.xacNhan.choKy'));
            break;
        }
      },
      onError: baoLoi,
    }),
  );
}

/** 31/10: gán / đổi người bán của hợp đồng — doanh số tính theo người được gán, không theo người lập. */
export function useGanNguoiBan() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; saleBanIds: string[] }) =>
        hopDongApi.ganNguoiBan(vars.id, vars.saleBanIds),
      onSuccess: async (hd: HopDong) => {
        await luu(hd);
        toast.ok(t('hopDong.saleBan.daGan'));
      },
      onError: baoLoi,
    }),
  );
}

/** Tạo PDF còn thiếu khi bấm "Xem hợp đồng". Chỉ làm mới chi tiết hợp đồng — không đụng
    tiền hay gói, nên không phát banHopDong. Lỗi do màn tự hiện cạnh nút. */
export function useTaoTaiLieu() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => hopDongApi.taoPdf(id),
    onSuccess: (hd: HopDong) => {
      qc.setQueryData(keys.hopDong.detail(hd.id), hd);
    },
  });
}

/** Chỉ admin: in lại + ghi đè PDF đã lưu bằng thông tin khách mới nhất. */
export function usePhatHanhLai() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMutation({
    mutationFn: (id: string) => hopDongApi.phatHanhLai(id),
    onSuccess: async (hd: HopDong) => {
      await luu(hd);
      toast.ok(t('hopDong.taiLieu.phatHanhLaiXong'));
    },
    onError: baoLoi,
  });
}

/** 03/11 — lưu lịch kỳ góp của hợp đồng (thay toàn bộ). Lỗi ô (tổng ≠ tổng hợp đồng…) do panel tự hiện. */
export function useLuuLichTraGop() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMotLuot(
    useMutation({
      mutationFn: (vars: { id: string; ky: KyTraGopNhap[] }) => hopDongApi.luuLichTraGop(vars.id, vars.ky),
      onSuccess: async (hd: HopDong) => {
        await luu(hd);
        toast.ok(t('hopDong.traGop.daLuu'));
      },
      onError: baoLoi,
    }),
  );
}

/** Tạo link / QR VNPAY hoặc MoMo cho khách (V81). Chưa ghi gì vào sổ: tiền về mới ghi phiếu thu. */
export function useCreateOnlinePayment() {
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (vars: { id: string; amount: number; provider: OnlineProvider }) =>
      hopDongApi.createOnlinePayment(vars.id, vars.amount, vars.provider),
    onError: baoLoi,
  });
}

/** Cổng đã báo tiền về → ghi phiếu thu BN-. Khoá là mã giao dịch nên gọi lại không ghi hai lần. */
export function useRecordOnlineReceipt() {
  const luu = useLuuVaLamMoi();
  const baoLoi = useBaoLoiGhi();
  const t = useT();
  return useMutation({
    mutationFn: (vars: { id: string; txnRef: string; amount: number }) =>
      hopDongApi.recordOnlineReceipt(vars.id, vars.txnRef),
    onSuccess: async (hd: HopDong, vars) => {
      await luu(hd);
      toast.ok(t('hopDong.daGhiNhan', { soTien: money(vars.amount) }));
    },
    onError: baoLoi,
  });
}
