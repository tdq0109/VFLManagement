'use client';

import { useState } from 'react';
import { Eye, FileText, RefreshCw } from 'lucide-react';
import { Button, ConfirmDialog } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { hopDongApi } from '../api';
import { moPdf } from '../moPdf';
import { usePhatHanhLai, useTaoTaiLieu } from '../hooks/useHopDongMutations';
import type { HopDong, TaiLieuHopDong } from '../types';

/* Bản PDF của hợp đồng.

   Có tệp thì chỉ mở bản đã lưu. Hợp đồng ký một bước ("Xác nhận đã thanh toán")
   không qua phát hành/ký nên chưa có tệp: nút "Xem hợp đồng" tạo + LƯU tệp ở lần
   bấm đầu rồi mở, các lần sau mở lại đúng bản đã lưu. Không tự tạo ở đâu khác.
   Trước khi phát hành thì có "Xem trước" — dựng từ dữ liệu hiện tại, chữ chìm,
   không lưu gì.

   Tải bằng fetch rồi mở blob, không dùng <a href> trần: link trần không đi qua
   đường refresh 401 của api client, phiên hết hạn sẽ mở ra một trang JSON lỗi. */

interface Props {
  hopDong: HopDong;
}

/* Trạng thái mà nội dung đã khoá và lẽ ra đã có PDF. Trước phát hành chỉ có xem trước;
   hợp đồng huỷ thì không in (backend cũng chặn). */
const DA_QUA_PHAT_HANH = new Set([
  'da-phat-hanh',
  'da-ky',
  'cho-kich-hoat',
  'da-kich-hoat',
  'da-cham-dut',
]);

/** Còn thiếu bản nào so với tiến trình không — tức bấm "Xem hợp đồng" sẽ tạo tệp. Backend
    là nơi quyết định cuối; đây chỉ để biết bày nút nào. */
function thieuBan(hd: HopDong): boolean {
  if (!DA_QUA_PHAT_HANH.has(hd.trangThai)) return false;
  const co = new Set((hd.taiLieu ?? []).map((d) => d.loai));
  return !co.has('phat-hanh') || (!!hd.ngayKy && !co.has('da-ky'));
}

export function TaiLieuHopDongPanel({ hopDong }: Props) {
  const t = useT();
  const [dangMo, setDangMo] = useState<string | null>(null);
  const [loi, setLoi] = useState<string | null>(null);
  const taiLieu = hopDong.taiLieu ?? [];
  const tao = useTaoTaiLieu();
  const canTao = thieuBan(hopDong);
  const user = useSession();
  /* Backend chỉ nhận quản trị cấp công ty; đây chỉ để ẩn nút. */
  const laAdmin = user.role === 'admin' || (user.roles ?? []).includes('ADMIN');
  const phatHanhLai = usePhatHanhLai();
  const [hoiPhatHanhLai, setHoiPhatHanhLai] = useState(false);

  async function mo(khoa: string, tai: () => Promise<Blob>) {
    setLoi(null);
    setDangMo(khoa);
    try {
      await moPdf(tai);
    } catch (e) {
      const thongDiep = e instanceof ApiError && e.khoaThongDiep
        ? t(e.khoaThongDiep, { ma: e.status })
        : (e as Error).message;
      setLoi(t('hopDong.taiLieu.loiTai', { loi: thongDiep }));
    } finally {
      setDangMo(null);
    }
  }

  return (
    <div className="space-y-1">
      <h3 className="text-sm font-bold text-ink">{t('hopDong.taiLieu')}</h3>

      {taiLieu.length === 0 && !canTao ? (
        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="ghost"
            size="sm"
            disabled={dangMo !== null}
            onClick={() => mo('xem-truoc', () => hopDongApi.xemTruocPdf(hopDong.id))}
          >
            <Eye className="h-4 w-4" />
            {t('hopDong.taiLieu.xemTruoc')}
          </Button>
          <span className="text-xs text-muted">{t('hopDong.taiLieu.chuaCo')}</span>
        </div>
      ) : (
        <ul className="space-y-1 text-sm">
          {taiLieu.map((d: TaiLieuHopDong) => (
            <li key={d.loai} className="flex flex-wrap items-center justify-between gap-2">
              <div className="min-w-0">
                <div className="font-medium text-ink">
                  {t(`hopDong.taiLieu.${d.loai}`)} · {d.tenTep}
                  {d.inBu ? (
                    <span className="ml-1 text-xs font-normal text-warn">({t('hopDong.taiLieu.nhanInBu')})</span>
                  ) : null}
                </div>
                {/* Mã băm in ra để đối chiếu với tệp tải về — cắt ngắn cho vừa dòng, bản
                    đầy đủ nằm trong title và ở chân trang của bản đã ký. */}
                <div className="truncate text-xs text-muted" title={d.sha256}>
                  {fmtDateTime(d.luc)} · {Math.max(1, Math.round(d.kichThuoc / 1024))} KB ·{' '}
                  {t('hopDong.taiLieu.maBam')} {d.sha256.slice(0, 16)}…
                </div>
              </div>
              <Button
                variant="ghost"
                size="sm"
                disabled={dangMo !== null}
                onClick={() => mo(d.loai, () => hopDongApi.taiLieu(hopDong.id, d.loai))}
              >
                <FileText className="h-4 w-4" />
                {t('hopDong.taiLieu.mo')}
              </Button>
            </li>
          ))}
        </ul>
      )}

      {canTao ? (
        <Button
          variant="ghost"
          size="sm"
          disabled={tao.isPending || dangMo !== null}
          onClick={() =>
            mo('tao', async () => {
              /* Tạo + lưu tệp còn thiếu, rồi mở bản mới nhất (đã ký nếu có). Lần sau nút
                 này không còn: danh sách tệp đã lưu hiện thay cho nó. */
              await tao.mutateAsync(hopDong.id);
              return hopDongApi.taiLieu(hopDong.id);
            })
          }
        >
          <FileText className="h-4 w-4" />
          {t('hopDong.taiLieu.xemHopDong')}
        </Button>
      ) : null}

      {laAdmin && DA_QUA_PHAT_HANH.has(hopDong.trangThai) ? (
        <Button
          variant="ghost"
          size="sm"
          disabled={phatHanhLai.isPending || dangMo !== null}
          onClick={() => setHoiPhatHanhLai(true)}
        >
          <RefreshCw className="h-4 w-4" />
          {t('hopDong.taiLieu.phatHanhLai')}
        </Button>
      ) : null}

      <ConfirmDialog
        open={hoiPhatHanhLai}
        onOpenChange={setHoiPhatHanhLai}
        danger
        title={t('hopDong.taiLieu.phatHanhLaiHoi', { so: hopDong.maHopDong })}
        description={t('hopDong.taiLieu.phatHanhLaiMoTa')}
        confirmLabel={t('hopDong.taiLieu.phatHanhLai')}
        pending={phatHanhLai.isPending}
        onConfirm={() =>
          phatHanhLai.mutate(hopDong.id, { onSettled: () => setHoiPhatHanhLai(false) })
        }
      />

      {loi ? <p className="text-xs text-bad">{loi}</p> : null}
    </div>
  );
}
