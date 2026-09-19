'use client';

import { useState } from 'react';
import { ArrowLeft, Pencil, Plus } from 'lucide-react';
import { useRouter } from 'next/navigation';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { Button, Card, Drawer, FormField, Pagination, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { useHoiVienPermissions } from './hooks/useHoiVienPermissions';
import { useCatalogCommands, useCatalogProduct, useCatalogProducts, useCatalogVersions } from './hooks/useMembershipAdmin';
import type { CatalogProduct, CatalogVersionInput } from './types';

function VersionForm({ productId, pending, error, onCancel, onSubmit }: { productId: string; pending: boolean; error: unknown; onCancel: () => void; onSubmit: (productId: string, input: CatalogVersionInput) => void }) {
  const t = useT();
  const [input, setInput] = useState<CatalogVersionInput>({ versionLabel: '', price: '', taxRate: '0', durationDays: 0, maxParticipants: 1, bearerPolicy: 'named' });
  const fieldErrors = error instanceof ApiError ? error.fieldErrors : undefined;
  return <form className="space-y-4" onSubmit={(event) => { event.preventDefault(); onSubmit(productId, input); }}>
    <FormField label={t('catalog.field.versionLabel')} required error={fieldErrors?.versionLabel}><input className="field w-full" required value={input.versionLabel} onChange={(event) => setInput({ ...input, versionLabel: event.target.value })} /></FormField>
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
      <FormField label={t('catalog.field.price')} required error={fieldErrors?.price}><input className="field w-full" type="number" min="0" step="1" required value={input.price} onChange={(event) => setInput({ ...input, price: event.target.value })} /></FormField>
      <FormField label={t('catalog.field.taxRate')} error={fieldErrors?.taxRate}><input className="field w-full" type="number" min="0" step="0.01" value={input.taxRate} onChange={(event) => setInput({ ...input, taxRate: event.target.value })} /></FormField>
      <FormField label={t('catalog.field.durationDays')} error={fieldErrors?.durationDays}><input className="field w-full" type="number" min="0" value={input.durationDays} onChange={(event) => setInput({ ...input, durationDays: Number(event.target.value) })} /></FormField>
      <FormField label={t('catalog.field.maxParticipants')} error={fieldErrors?.maxParticipants}><input className="field w-full" type="number" min="1" value={input.maxParticipants} onChange={(event) => setInput({ ...input, maxParticipants: Number(event.target.value) })} /></FormField>
    </div>
    <FormField label={t('catalog.field.bearerPolicy')} error={fieldErrors?.bearerPolicy}><select className="field w-full" value={input.bearerPolicy} onChange={(event) => setInput({ ...input, bearerPolicy: event.target.value })}><option value="named">{t('catalog.bearer.named')}</option><option value="bearer">{t('catalog.bearer.bearer')}</option><option value="family">{t('catalog.bearer.family')}</option></select></FormField>
    {error instanceof ApiError && !fieldErrors ? <p className="text-sm text-bad">{error.message}</p> : null}
    <div className="flex justify-end gap-2"><Button variant="ghost" onClick={onCancel}>{t('action.huy')}</Button><Button type="submit" disabled={pending}>{t('catalog.addVersion')}</Button></div>
  </form>;
}

function ProductEditForm({ product, pending, error, onCancel, onSubmit }: { product: CatalogProduct; pending: boolean; error: unknown; onCancel: () => void; onSubmit: (name: string, status: string) => void }) {
  const t = useT();
  const [name, setName] = useState(product.name);
  const [status, setStatus] = useState(product.status);
  return <form className="space-y-4" onSubmit={(event) => { event.preventDefault(); onSubmit(name, status); }}><FormField label={t('catalog.field.name')} required><input className="field w-full" required maxLength={150} value={name} onChange={(event) => setName(event.target.value)} /></FormField><FormField label={t('chung.trangThai')}><select className="field w-full" value={status} onChange={(event) => setStatus(event.target.value)}><option value="active">{t('catalog.status.active')}</option><option value="discontinued">{t('catalog.status.discontinued')}</option></select></FormField>{error instanceof ApiError ? <p className="text-sm text-bad">{error.message}</p> : null}<div className="flex justify-end gap-2"><Button variant="ghost" onClick={onCancel}>{t('action.huy')}</Button><Button type="submit" disabled={pending}>{t('action.luu')}</Button></div></form>;
}

export function ProductPackageManagementScreen() {
  const t = useT();
  const router = useRouter();
  const { current } = useLocationScope();
  const permissions = useHoiVienPermissions(current);
  const canView = permissions.canReadCatalog(current) || permissions.canManagePackage(current);
  const canManage = permissions.canManageCatalog(current);
  const [page, setPage] = useState(1);
  const [versionPage, setVersionPage] = useState(1);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [mode, setMode] = useState<'closed' | 'detail' | 'edit' | 'version'>('closed');
  const list = useCatalogProducts(page, permissions.queryScope, canView);
  const detail = useCatalogProduct(selectedId, permissions.queryScope, canView && mode !== 'closed');
  const versions = useCatalogVersions(selectedId, versionPage, permissions.queryScope, canView && mode !== 'closed');
  const commands = useCatalogCommands();
  const close = () => { setMode('closed'); setSelectedId(null); setVersionPage(1); commands.update.reset(); commands.createVersion.reset(); };

  if (!canView && !permissions.query.isLoading) return <Card className="text-sm text-bad">{t('catalog.noPermission')}</Card>;
  return <div className="space-y-4">
    <div className="flex flex-wrap items-center justify-between gap-2"><Button size="sm" variant="ghost" onClick={() => router.push('/hoi-vien')}><ArrowLeft className="h-4 w-4" />{t('membership.management.back')}</Button>{canManage ? <Button disabled title={t('catalog.createUnavailable')}><Plus className="h-4 w-4" />{t('catalog.addProduct')}</Button> : null}</div>
    {canManage ? <Card className="text-sm text-muted">{t('catalog.createUnavailable')}</Card> : null}
    <QueryState isLoading={list.isLoading} isError={list.isError} error={list.error} isEmpty={list.data?.items.length === 0} emptyText={t('catalog.empty')} onRetry={() => list.refetch()}><div className="space-y-3"><Table><thead><tr><Th>{t('chung.ma')}</Th><Th>{t('catalog.field.name')}</Th><Th>{t('chung.loai')}</Th><Th>{t('chung.trangThai')}</Th></tr></thead><tbody>{(list.data?.items ?? []).map((item) => <tr key={item.id} className="cursor-pointer hover:bg-brand-tint" onClick={() => { setSelectedId(item.id); setMode('detail'); }}><Td className="font-medium">{item.code}</Td><Td>{item.name}</Td><Td>{t(`catalog.type.${item.productType}`)}</Td><Td><Pill tone={item.status === 'active' ? 'ok' : 'default'}>{t(`catalog.status.${item.status}`)}</Pill></Td></tr>)}</tbody></Table><Pagination page={page} pageCount={list.data?.totalPages ?? 0} onPageChange={setPage} /></div></QueryState>
    <Drawer open={mode !== 'closed'} onOpenChange={(open) => { if (!open) close(); }} title={mode === 'version' ? t('catalog.addVersion') : mode === 'edit' ? t('catalog.editProduct') : t('catalog.detail')}>
      <QueryState isLoading={detail.isLoading} isError={detail.isError} error={detail.error} onRetry={() => detail.refetch()}>
        {detail.data && mode === 'edit' ? <ProductEditForm key={`${detail.data.name}-${detail.data.status}`} product={detail.data} pending={commands.update.isPending} error={commands.update.error} onCancel={() => setMode('detail')} onSubmit={(name, status) => commands.update.mutate({ id: detail.data.id, name, status }, { onSuccess: () => { setMode('detail'); detail.refetch(); list.refetch(); } })} /> : null}
        {detail.data && mode === 'version' ? <VersionForm productId={detail.data.id} pending={commands.createVersion.isPending} error={commands.createVersion.error} onCancel={() => setMode('detail')} onSubmit={(productId, input) => commands.createVersion.mutate({ productId, input }, { onSuccess: () => { setMode('detail'); versions.refetch(); } })} /> : null}
        {detail.data && mode === 'detail' ? <div className="space-y-4"><div className="flex items-start justify-between gap-3"><div><p className="font-semibold text-ink">{detail.data.name}</p><p className="text-sm text-muted">{detail.data.code} · {t(`catalog.type.${detail.data.productType}`)}</p></div>{canManage ? <Button size="sm" variant="ghost" onClick={() => setMode('edit')}><Pencil className="h-4 w-4" />{t('action.sua')}</Button> : null}</div><div className="flex items-center justify-between gap-2"><h3 className="text-sm font-semibold text-ink">{t('catalog.versions')}</h3>{canManage ? <Button size="sm" onClick={() => setMode('version')}><Plus className="h-4 w-4" />{t('catalog.addVersion')}</Button> : null}</div><QueryState isLoading={versions.isLoading} isError={versions.isError} error={versions.error} isEmpty={versions.data?.items.length === 0} emptyText={t('catalog.emptyVersions')} onRetry={() => versions.refetch()}><div className="space-y-3"><Table><thead><tr><Th>{t('catalog.field.versionLabel')}</Th><Th align="right">{t('catalog.field.price')}</Th><Th>{t('catalog.field.durationDays')}</Th><Th>{t('catalog.field.maxParticipants')}</Th></tr></thead><tbody>{(versions.data?.items ?? []).map((version) => <tr key={version.id}><Td className="font-medium">{version.versionLabel}</Td><Td align="right">{money(Number(version.price))}</Td><Td>{version.durationDays ?? '—'}</Td><Td>{version.maxParticipants ?? '—'}</Td></tr>)}</tbody></Table><Pagination page={versionPage} pageCount={versions.data?.totalPages ?? 0} onPageChange={setVersionPage} /></div></QueryState></div> : null}
      </QueryState>
    </Drawer>
  </div>;
}
