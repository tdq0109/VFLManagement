import { useRef, useState } from 'react';
import { HeartHandshake } from 'lucide-react';
import {
  Button,
  FormField,
  HopThoai,
  NgayGioInput,
  NhomChon,
  Pagination,
  Pill,
  QueryState,
} from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useGhiTakeCare, useLichSuTakeCare } from '../hooks/useTakeCare';
import type { HoiVien, VaiTroTakeCare } from '../types';

/* Tab Take care của hồ sơ hội viên: lịch sử (mới nhất trước) + ghi một lần take care.
   Ai ghi được và ghi vai trò nào do backend trả trong `takeCareDuocGhi`. */
interface Props {
  hoiVien: HoiVien;
  queryScope: object;
}

const GHI_CHU_TOI_DA = 500;
const FORM_ID = 'hoi-vien-ghi-take-care';

export function TakeCarePanel({ hoiVien, queryScope }: Props) {
  const t = useT();
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [mo, setMo] = useState(false);
  /* Mỗi lần mở là một form mới (key đổi): vai trò đầu tiên được ghi, thời điểm = bây giờ. */
  const [lanMo, setLanMo] = useState(0);
  const khung = useRef<HTMLDivElement>(null);
  const lichSu = useLichSuTakeCare(hoiVien.id, page, pageSize, queryScope);
  const duocGhi = hoiVien.takeCareDuocGhi;
  const data = lichSu.data;

  return (
    <div ref={khung} className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted">
          {t('hoiVien.takeCare.phuTrach', {
            sale: hoiVien.saleTakeCareTen ?? '—',
            pt: hoiVien.ptTakeCareTen ?? '—',
          })}
        </p>
        {duocGhi.length > 0 ? (
          <Button
            size="sm"
            onClick={() => {
              setLanMo((n) => n + 1);
              setMo(true);
            }}
          >
            <HeartHandshake className="h-4 w-4" aria-hidden />
            {t('hoiVien.takeCare.ghi')}
          </Button>
        ) : null}
      </div>

      <QueryState
        isLoading={lichSu.isLoading}
        isError={lichSu.isError}
        error={lichSu.error}
        onRetry={() => lichSu.refetch()}
        isEmpty={data !== undefined && data.items.length === 0}
        emptyText={t('hoiVien.takeCare.chuaCo')}
      >
        {data ? (
          <>
            <ul className="divide-y divide-line">
              {data.items.map((lan) => (
                <li key={lan.id} className="space-y-1 py-2.5">
                  <div className="flex flex-wrap items-center gap-2 text-sm">
                    <Pill tone={lan.vaiTro === 'pt' ? 'ok' : 'default'}>
                      {t(lan.vaiTro === 'pt' ? 'hoiVien.takeCare.vaiTroPt' : 'hoiVien.takeCare.vaiTroSale')}
                    </Pill>
                    <span className="font-medium text-ink">{lan.nhanVienTen}</span>
                    <span className="tabular-nums text-muted">{fmtDateTime(lan.thoiDiem)}</span>
                  </div>
                  <p className="whitespace-pre-wrap break-words text-sm text-ink">{lan.ghiChu}</p>
                </li>
              ))}
            </ul>
            {data.total > 20 ? (
              <Pagination
                page={data.page}
                pageCount={data.totalPages}
                onPageChange={setPage}
                tongSo={data.total}
                kichThuoc={pageSize}
                onKichThuoc={(k) => {
                  setPageSize(k);
                  setPage(1);
                }}
                cuonToi={khung}
              />
            ) : null}
          </>
        ) : null}
      </QueryState>

      {duocGhi.length > 0 ? (
        <GhiTakeCareHop
          key={lanMo}
          open={mo}
          onOpenChange={setMo}
          memberId={hoiVien.id}
          hoTen={hoiVien.hoTen}
          duocGhi={duocGhi}
          onXong={() => {
            setMo(false);
            setPage(1);
          }}
        />
      ) : null}
    </div>
  );
}

/** 'YYYY-MM-DDTHH:mm' theo giờ máy (người dùng ở VN) — giá trị của NgayGioInput. */
function bayGioCucBo(): string {
  const d = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

interface HopProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  memberId: string;
  hoTen: string;
  duocGhi: VaiTroTakeCare[];
  onXong: () => void;
}

function GhiTakeCareHop({ open, onOpenChange, memberId, hoTen, duocGhi, onXong }: HopProps) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const m = useGhiTakeCare(memberId);
  const [banDau] = useState<{ vaiTro: VaiTroTakeCare; thoiDiem: string; ghiChu: string }>(() => ({
    vaiTro: duocGhi[0] ?? 'sale',
    thoiDiem: bayGioCucBo(),
    ghiChu: '',
  }));
  const [form, setForm] = useState(banDau);
  const chuaLuu = useChuaLuu(banDau, form);
  const loi = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef, open);
  useFocusLoiDau(formRef, m.error);

  function gui(e: React.FormEvent) {
    e.preventDefault();
    if (m.isPending) return;
    m.mutate(
      {
        vaiTro: form.vaiTro,
        /* Giờ nhập là giờ Việt Nam; gửi kèm múi giờ để backend lưu đúng thời điểm. */
        thoiDiem: form.thoiDiem ? `${form.thoiDiem}:00+07:00` : undefined,
        ghiChu: form.ghiChu.trim(),
      },
      { onSuccess: onXong },
    );
  }

  return (
    <HopThoai
      open={open}
      onOpenChange={onOpenChange}
      title={t('hoiVien.takeCare.ghi')}
      description={hoTen}
      chuaLuu={chuaLuu && !m.isPending}
      focusODau
    >
      <form id={FORM_ID} ref={formRef} onSubmit={gui} className="space-y-3">
        <FormField label={t('hoiVien.takeCare.vaiTro')} required error={loi?.fieldError('vaiTro')}>
          {duocGhi.length > 1 ? (
            <NhomChon
              aria-label={t('hoiVien.takeCare.vaiTro')}
              value={form.vaiTro}
              onChange={(v) => setForm({ ...form, vaiTro: v })}
              options={[
                { value: 'sale', label: t('hoiVien.takeCare.vaiTroSale') },
                { value: 'pt', label: t('hoiVien.takeCare.vaiTroPt') },
              ]}
            />
          ) : (
            <p className="text-sm text-ink">
              {t(form.vaiTro === 'pt' ? 'hoiVien.takeCare.vaiTroPt' : 'hoiVien.takeCare.vaiTroSale')}
            </p>
          )}
        </FormField>
        <FormField
          label={t('hoiVien.takeCare.thoiDiem')}
          htmlFor="take-care-thoi-diem"
          required
          error={loi?.fieldError('thoiDiem')}
        >
          <NgayGioInput
            id="take-care-thoi-diem"
            className="field"
            value={form.thoiDiem}
            onChange={(e) => setForm({ ...form, thoiDiem: e.target.value })}
          />
        </FormField>
        <FormField
          label={t('hoiVien.takeCare.ghiChu')}
          htmlFor="take-care-ghi-chu"
          required
          hint={t('hoiVien.takeCare.ghiChuConLai', { n: GHI_CHU_TOI_DA - form.ghiChu.length })}
          error={loi?.fieldError('ghiChu')}
        >
          <textarea
            id="take-care-ghi-chu"
            className="field min-h-24"
            maxLength={GHI_CHU_TOI_DA}
            value={form.ghiChu}
            onChange={(e) => setForm({ ...form, ghiChu: e.target.value })}
          />
        </FormField>
        <div className="flex justify-end gap-2 pt-1">
          <Button variant="ghost" onClick={() => onOpenChange(false)} disabled={m.isPending}>
            {t('action.huy')}
          </Button>
          <Button type="submit" form={FORM_ID} disabled={m.isPending || form.ghiChu.trim() === ''}>
            {t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
