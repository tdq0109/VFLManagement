'use client';

import { useId, useState } from 'react';
import { Pencil, Plus } from 'lucide-react';
import { Button, Card, ConfirmDialog, FormField, HopThoai, Pill, QueryState, Table, Td, Th, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { lopNhomApi } from './api';
import { useLenhLop, useStudio } from './hooks';
import type { Studio } from './types';

/* Studio tab of Group classes: list (including deactivated), add, edit name / capacity, deactivate / reactivate.
   Capacity and "still in use" rules are enforced by the backend (LopNhomService); the form shows its errors on the field. */

const DEFAULT_CAPACITY = 30;

export function StudioTab({ locationId, canManage }: { locationId?: string; canManage: boolean }) {
  const t = useT();
  const studios = useStudio(locationId, true);
  const [editing, setEditing] = useState<Studio | 'new' | null>(null);
  const [toggling, setToggling] = useState<Studio | null>(null);
  const toggle = useLenhLop((s: Studio) => lopNhomApi.updateStudio(s.id, { dangDung: !s.dangDung }));
  const rows = studios.data ?? [];

  if (!locationId) return null;

  return (
    <Card className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <h3 className="font-semibold text-ink">{t('lopNhom.studioClb')}</h3>
        {canManage ? (
          <Button size="sm" onClick={() => setEditing('new')}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('lopNhom.themStudio')}
          </Button>
        ) : null}
      </div>
      <QueryState
        isLoading={studios.isLoading}
        isError={studios.isError}
        error={studios.error}
        isEmpty={rows.length === 0}
        emptyText={t('lopNhom.chuaCoStudio')}
        onRetry={() => void studios.refetch()}
      >
        <Table>
          <thead>
            <tr>
              <Th>{t('lopNhom.tenStudioCot')}</Th>
              <Th>{t('lopNhom.maStudio')}</Th>
              <Th>{t('lopNhom.sucChuaNhan')}</Th>
              <Th>{t('chung.trangThai')}</Th>
              {canManage ? <Th>{''}</Th> : null}
            </tr>
          </thead>
          <tbody>
            {rows.map((s) => (
              <tr key={s.id} className={s.dangDung ? undefined : 'text-muted'}>
                <Td>{s.ten}</Td>
                <Td className="font-mono text-xs">{s.ma}</Td>
                <Td>{s.sucChua}</Td>
                <Td>
                  <Pill tone={s.dangDung ? 'ok' : 'default'}>{t(s.dangDung ? 'lopNhom.studioDangDung' : 'lopNhom.studioDaNgung')}</Pill>
                </Td>
                {canManage ? (
                  <Td>
                    <div className="flex justify-end gap-1">
                      <Button size="sm" variant="ghost" onClick={() => setEditing(s)}>
                        <Pencil className="h-3.5 w-3.5" aria-hidden />
                        {t('action.sua')}
                      </Button>
                      <Button size="sm" variant="ghost" onClick={() => (s.dangDung ? setToggling(s) : toggle.mutate(s))} disabled={toggle.isPending}>
                        {t(s.dangDung ? 'lopNhom.ngungDung' : 'lopNhom.dungLai')}
                      </Button>
                    </div>
                  </Td>
                ) : null}
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>

      {editing ? <StudioForm locationId={locationId} studio={editing === 'new' ? null : editing} onClose={() => setEditing(null)} /> : null}

      <ConfirmDialog
        open={toggling !== null}
        onOpenChange={(o) => !o && setToggling(null)}
        title={t('lopNhom.ngungStudio')}
        description={toggling ? t('lopNhom.ngungStudioMoTa', { ten: toggling.ten }) : undefined}
        confirmLabel={t('lopNhom.ngungDung')}
        danger
        pending={toggle.isPending}
        onConfirm={() => {
          if (toggling) toggle.mutate(toggling, { onSettled: () => setToggling(null) });
        }}
      />
    </Card>
  );
}

function StudioForm({ locationId, studio, onClose }: { locationId: string; studio: Studio | null; onClose: () => void }) {
  const t = useT();
  const uid = useId();
  const [name, setName] = useState(studio?.ten ?? '');
  const [capacity, setCapacity] = useState(String(studio?.sucChua ?? DEFAULT_CAPACITY));
  const save = useLenhLop((v: { ten: string; sucChua: number }) =>
    studio ? lopNhomApi.updateStudio(studio.id, v) : lopNhomApi.taoStudio({ locationId, ten: v.ten, sucChua: v.sucChua }),
  );
  const errors = save.error instanceof ApiError ? save.error.fieldErrors : {};
  const submit = () => save.mutate({ ten: name.trim(), sucChua: Number(capacity) }, { onSuccess: onClose });

  return (
    <HopThoai open onOpenChange={(o) => !o && onClose()} title={t(studio ? 'lopNhom.suaStudio' : 'lopNhom.themStudio')} size="md" focusODau>
      <VungNhap>
        <div className="space-y-3">
          <FormField label={t('lopNhom.tenStudioCot')} htmlFor={`${uid}-ten`} required error={errors.ten}>
            <input id={`${uid}-ten`} className="field" value={name} onChange={(e) => setName(e.target.value)} />
          </FormField>
          <FormField label={t('lopNhom.sucChuaNhan')} htmlFor={`${uid}-sc`} required error={errors.sucChua}>
            <input id={`${uid}-sc`} type="number" min={1} className="field" value={capacity} onChange={(e) => setCapacity(e.target.value)} />
          </FormField>
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={onClose}>
              {t('action.huy')}
            </Button>
            <Button data-nut-luu onClick={submit} disabled={save.isPending || !name.trim() || !(Number(capacity) > 0)}>
              {t('action.luu')}
            </Button>
          </div>
        </div>
      </VungNhap>
    </HopThoai>
  );
}
