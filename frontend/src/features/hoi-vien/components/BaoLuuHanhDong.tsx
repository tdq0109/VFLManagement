'use client';

/* Đợt C (MEM-05/06, PTP-10) — nhãn trạng thái + nút Duyệt / Từ chối / Mở lại cho MỘT bảo lưu.
   Nút chỉ hiện theo cờ backend trả (`duyetDuoc`, `moLaiDuoc`); backend vẫn kiểm lại khi ghi. */

import { useState } from 'react';
import { Check, Play, X } from 'lucide-react';
import { Button, ConfirmDialog, FormField, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useDecideMembershipFreeze } from '../hooks/useMembershipMutations';
import type { MembershipFreeze, TrangThaiBaoLuu } from '../types';

const TONE: Record<TrangThaiBaoLuu, 'default' | 'ok' | 'warn' | 'bad'> = {
  'cho-duyet': 'warn',
  'cho-bat-dau': 'default',
  'dang-khoa': 'warn',
  'da-mo-lai': 'ok',
  'tu-choi': 'bad',
  'da-huy': 'default',
};

type HanhDong = 'approve' | 'reject' | 'resume';

export function BaoLuuTrangThai({ freeze }: { freeze: MembershipFreeze }) {
  const t = useT();
  if (!freeze.trangThaiBaoLuu) return null;
  return (
    <Pill tone={TONE[freeze.trangThaiBaoLuu]}>
      {t(`dcGoi.baoLuu.trangThai.${freeze.trangThaiBaoLuu}`)}
      {freeze.soNgay !== undefined ? ` · ${t('dcGoi.baoLuu.soNgay', { n: freeze.soNgay })}` : ''}
    </Pill>
  );
}

export function BaoLuuHanhDong({ freeze, onXong }: { freeze: MembershipFreeze; onXong?: () => void }) {
  const t = useT();
  const mut = useDecideMembershipFreeze();
  const [dang, setDang] = useState<HanhDong | null>(null);
  const [lyDo, setLyDo] = useState('');

  if (!freeze.duyetDuoc && !freeze.moLaiDuoc) return null;

  return (
    <div className="flex flex-wrap gap-2 pt-1">
      {freeze.duyetDuoc ? (
        <>
          <Button size="sm" onClick={() => { setLyDo(''); setDang('approve'); }}><Check className="h-4 w-4" />{t('dcGoi.baoLuu.duyet')}</Button>
          <Button size="sm" variant="danger" onClick={() => { setLyDo(''); setDang('reject'); }}><X className="h-4 w-4" />{t('dcGoi.baoLuu.tuChoi')}</Button>
        </>
      ) : null}
      {freeze.moLaiDuoc ? (
        <Button size="sm" variant="ghost" onClick={() => { setLyDo(''); setDang('resume'); }}><Play className="h-4 w-4" />{t('dcGoi.baoLuu.moLai')}</Button>
      ) : null}
      <ConfirmDialog
        open={dang !== null}
        onOpenChange={(open) => { if (!mut.isPending && !open) setDang(null); }}
        title={dang ? t(`dcGoi.baoLuu.xacNhan.${dang}`) : ''}
        description={dang === 'resume' ? t('dcGoi.baoLuu.moLaiGiaiThich') : dang === 'approve' ? t('dcGoi.baoLuu.duyetGiaiThich') : undefined}
        confirmLabel={dang ? t(`dcGoi.baoLuu.${dang === 'approve' ? 'duyet' : dang === 'reject' ? 'tuChoi' : 'moLai'}`) : undefined}
        danger={dang === 'reject'}
        pending={mut.isPending}
        onConfirm={() => {
          if (!dang) return;
          if (dang === 'reject' && lyDo.trim() === '') return;
          mut.mutate({ freezeId: freeze.id, action: dang, reason: lyDo.trim() || undefined }, {
            onSuccess: () => { setDang(null); onXong?.(); },
          });
        }}
      >
        {dang === 'reject' ? (
          <FormField label={t('membership.field.reason')} htmlFor={`bl-ly-do-${freeze.id}`} required>
            <textarea id={`bl-ly-do-${freeze.id}`} className="field min-h-20" value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
          </FormField>
        ) : null}
      </ConfirmDialog>
    </div>
  );
}
