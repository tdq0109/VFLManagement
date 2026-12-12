'use client';

import { useState } from 'react';
import { ConfirmDialog, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useGiaoSale } from '../hooks/useLeadMutations';
import type { NguoiPhuTrach } from '../types';

/* Chia bài: giao một hoặc nhiều lead cho một Sale hoặc HLV PT (lead_owner_history).
   Lead đang ở "Lead mới" sẽ tự sang "Sale take care". */

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  leadIds: string[];
  nguoiNhan: NguoiPhuTrach[];
  saleHienTai?: string;
  onDone: () => void;
}

export function ChiaBaiModal({ open, onOpenChange, leadIds, nguoiNhan, saleHienTai, onDone }: Props) {
  const t = useT();
  const giao = useGiaoSale();
  const [saleId, setSaleId] = useState(saleHienTai ?? '');
  const [lyDo, setLyDo] = useState('');
  const [loi, setLoi] = useState<string | null>(null);

  function xacNhan() {
    if (!saleId) {
      setLoi(t('lead.chiaBai.chonSale'));
      return;
    }
    giao.mutate(
      { leadIds, saleId, lyDo },
      {
        onSuccess: () => {
          setLyDo('');
          setLoi(null);
          onOpenChange(false);
          onDone();
        },
      },
    );
  }

  return (
    <ConfirmDialog
      open={open}
      onOpenChange={(o) => {
        if (!o) setLoi(null);
        onOpenChange(o);
      }}
      title={leadIds.length > 1 ? t('lead.chiaBai.tieuDeNhieu', { so: leadIds.length }) : t('lead.chiaBai.tieuDe')}
      description={t('lead.chiaBai.moTa')}
      confirmLabel={t('lead.chiaBai.xacNhan')}
      pending={giao.isPending}
      onConfirm={xacNhan}
    >
      <div className="space-y-3">
        <FormField label={t('lead.truong.nguoiPhuTrach')} htmlFor="chia-bai-sale" required error={loi ?? undefined}>
          <select
            id="chia-bai-sale"
            className="field"
            value={saleId}
            onChange={(e) => {
              setSaleId(e.target.value);
              setLoi(null);
            }}
          >
            <option value="">{t('lead.chiaBai.chonSale')}</option>
            {(['sale', 'pt'] as const).map((nhom) => {
              const ds = nguoiNhan.filter((n) => n.nhom === nhom);
              if (ds.length === 0) return null;
              return (
                <optgroup key={nhom} label={t(`lead.nhom.${nhom}`)}>
                  {ds.map((s) => (
                    <option key={`${s.id}@${s.locationId}`} value={s.id}>
                      {s.hoTen}
                    </option>
                  ))}
                </optgroup>
              );
            })}
          </select>
        </FormField>
        <FormField label={t('lead.truong.lyDoGiao')} htmlFor="chia-bai-ly-do">
          <input
            id="chia-bai-ly-do"
            className="field"
            value={lyDo}
            onChange={(e) => setLyDo(e.target.value)}
            placeholder={t('lead.chiaBai.lyDoGoiY')}
          />
        </FormField>
      </div>
    </ConfirmDialog>
  );
}
