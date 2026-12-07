import { useMutation, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys, type DomainEvent } from '@/lib/query/keys';
import { hoSoLeadApi, leadApi, parqApi } from '../api';
import type {
  CapNhatLichHenInput,
  CapNhatViecInput,
  ChotDangKyInput,
  ChuyenGiaiDoanInput,
  HoSoMoRongInput,
  TaoViecInput,
  ViecLead,
  KetQuaLapHopDong,
  LapHopDongInput,
  ThuTienInput,
  DenClbInput,
  DongLeadInput,
  GiaoSaleInput,
  HoSoInput,
  HoatDongInput,
  KetQuaTapThuInput,
  LeadChiTiet,
  LichHenInput,
  TaoLeadInput,
  TapThuInput,
  ParqInput,
} from '../types';

/* Toàn bộ lệnh ghi của màn Khách tiềm năng. Mỗi bước của Lead Flow là một hook
   riêng, cùng một khuôn: gọi API → đặt lại cache chi tiết → làm mới danh sách
   và phễu → toast. */

async function sauKhiGhi(qc: QueryClient, lead: LeadChiTiet, suKien: DomainEvent = 'leadThayDoi') {
  qc.setQueryData(keys.lead.detail(lead.id), lead);
  await invalidateAffected(qc, suKien);
}

/** Khuôn chung cho lệnh ghi trên một lead. */
function useLenhLead<V>(
  goi: (vars: V) => Promise<LeadChiTiet>,
  khoaThanhCong: string,
  suKien: DomainEvent = 'leadThayDoi',
) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (lead: LeadChiTiet) => {
        await sauKhiGhi(qc, lead, suKien);
        toast.ok(t(khoaThanhCong, { ten: lead.khachHang.hoTen }));
      },
      onError: baoLoi,
    }),
  );
}

export function useTaoLead() {
  return useLenhLead((input: TaoLeadInput) => leadApi.create(input), 'lead.tb.daThem');
}

export function useCapNhatHoSo() {
  return useLenhLead(
    (v: { id: string; input: HoSoInput }) => leadApi.capNhatHoSo(v.id, v.input),
    'lead.tb.daLuuHoSo',
  );
}

export function useCapNhatHoSoMoRong() {
  return useLenhLead(
    (v: { id: string; input: HoSoMoRongInput }) => hoSoLeadApi.capNhatHoSoMoRong(v.id, v.input),
    'lead.tb.daLuuHoSoMoRong',
  );
}

export function useConfirmParq() {
  return useLenhLead((v: { id: string; input: ParqInput }) => parqApi.confirm(v.id, v.input), 'lead.parq.saved');
}

/** Tạo / sửa việc cần làm. Việc lên dòng thời gian nên làm mới cả chi tiết lead
    (nằm dưới tiền tố 'lead' — leadThayDoi quét hết). */
function useLenhViec<V>(goi: (vars: V) => Promise<ViecLead>, khoaThanhCong: string) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (viec: ViecLead) => {
        await invalidateAffected(qc, 'leadThayDoi');
        toast.ok(t(khoaThanhCong, { ten: viec.tieuDe }));
      },
      onError: baoLoi,
    }),
  );
}

export function useTaoViec() {
  return useLenhViec(
    (v: { leadId: string; input: TaoViecInput }) => hoSoLeadApi.taoViec(v.leadId, v.input),
    'lead.tb.daThemViec',
  );
}

export function useCapNhatViec() {
  return useLenhViec(
    (v: { viecId: string; input: CapNhatViecInput }) => hoSoLeadApi.capNhatViec(v.viecId, v.input),
    'lead.tb.daCapNhatViec',
  );
}

export function useGiaoSale() {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: GiaoSaleInput) => leadApi.giaoSale(input),
      onSuccess: async (_: void, input: GiaoSaleInput) => {
        await invalidateAffected(qc, 'leadThayDoi');
        toast.ok(t('lead.tb.daGiaoSale', { so: input.leadIds.length }));
      },
      onError: baoLoi,
    }),
  );
}

export function useGhiHoatDong() {
  return useLenhLead(
    (v: { id: string; input: HoatDongInput }) => leadApi.ghiHoatDong(v.id, v.input),
    'lead.tb.daGhiHoatDong',
  );
}

export function useDatLichHen() {
  return useLenhLead(
    (v: { id: string; input: LichHenInput }) => leadApi.datLichHen(v.id, v.input),
    'lead.tb.daDatHen',
  );
}

export function useCapNhatLichHen() {
  return useLenhLead(
    (v: { id: string; lichHenId: string; input: CapNhatLichHenInput }) =>
      leadApi.capNhatLichHen(v.id, v.lichHenId, v.input),
    'lead.tb.daCapNhatHen',
  );
}

export function useGhiNhanDen() {
  return useLenhLead(
    (v: { id: string; input: DenClbInput }) => leadApi.ghiNhanDen(v.id, v.input),
    'lead.tb.daGhiNhanDen',
  );
}

export function useDatTapThu() {
  return useLenhLead(
    (v: { id: string; input: TapThuInput }) => leadApi.datTapThu(v.id, v.input),
    'lead.tb.daDatTapThu',
  );
}

export function useKetQuaTapThu() {
  return useLenhLead(
    (v: { id: string; tapThuId: string; input: KetQuaTapThuInput }) =>
      leadApi.ketQuaTapThu(v.id, v.tapThuId, v.input),
    'lead.tb.daLuuKetQua',
  );
}

/* Lập hợp đồng và thu tiền trả về { hopDong, lead } chứ không phải LeadChiTiet
   trần, nên không dùng được useLenhLead — màn cần id hợp đồng vừa lập để tự
   chọn sẵn, còn cache chi tiết vẫn phải cập nhật như mọi lệnh ghi khác. */
function useLenhHopDong<V>(goi: (vars: V) => Promise<KetQuaLapHopDong>, khoaThanhCong: string) {
  const qc = useQueryClient();
  const t = useT();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: goi,
      onSuccess: async (kq: KetQuaLapHopDong) => {
        await sauKhiGhi(qc, kq.lead);
        await qc.invalidateQueries({ queryKey: keys.lead.hopDongChoChot(kq.lead.id) });
        toast.ok(t(khoaThanhCong, { ma: kq.hopDong.maHopDong }));
      },
      onError: baoLoi,
    }),
  );
}

export function useLapHopDong() {
  return useLenhHopDong(
    (v: { id: string; input: LapHopDongInput }) => leadApi.lapHopDong(v.id, v.input),
    'lead.tb.daLapHopDong',
  );
}

export function useThuTienHopDong() {
  return useLenhHopDong(
    (v: { id: string; hopDongId: string; input: ThuTienInput }) =>
      leadApi.thuTienHopDong(v.id, v.hopDongId, v.input),
    'lead.tb.daThuTien',
  );
}

export function useChotDangKy() {
  return useLenhLead(
    (v: { id: string; input: ChotDangKyInput }) => leadApi.chotDangKy(v.id, v.input),
    'lead.tb.daChot',
    'leadChot',
  );
}

export function useDongLead() {
  return useLenhLead(
    (v: { id: string; input: DongLeadInput }) => leadApi.dongLead(v.id, v.input),
    'lead.tb.daDong',
  );
}

/** CRM-10: sale chuyển giai đoạn (chỉ tiến). */
export function useChuyenGiaiDoan() {
  return useLenhLead(
    (v: { id: string; input: ChuyenGiaiDoanInput }) => leadApi.chuyenGiaiDoan(v.id, v.input),
    'lead.tb.daChuyenGiaiDoan',
  );
}

export function useDoVeMbs() {
  return useLenhLead((id: string) => leadApi.doVeMbs(id), 'lead.tb.daVeMbs', 'leadChot');
}

export function useMoCoHoiMoi() {
  return useLenhLead((id: string) => leadApi.moCoHoiMoi(id), 'lead.tb.daMoCoHoi');
}
