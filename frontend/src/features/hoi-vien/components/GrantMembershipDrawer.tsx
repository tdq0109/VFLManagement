'use client';

import { useMemo, useState } from 'react';
import { Button, Drawer, FormField, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useConfirmedOrders, useCustomerOptions } from '../hooks/useMembershipQueries';
import { newMembershipCommandKey, useGrantMembership } from '../hooks/useMembershipMutations';

export function GrantMembershipDrawer({
  open,
  onOpenChange,
  queryScope,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  queryScope: object;
}) {
  const t = useT();
  const orders = useConfirmedOrders(queryScope, open);
  const grant = useGrantMembership();
  const [orderItemId, setOrderItemId] = useState('');
  const [payerIsUser, setPayerIsUser] = useState(true);
  const [customerSearch, setCustomerSearch] = useState('');
  const [customerId, setCustomerId] = useState('');
  const [relationship, setRelationship] = useState('');
  const [commandKey, setCommandKey] = useState(() => newMembershipCommandKey('grant'));
  const customers = useCustomerOptions(customerSearch, queryScope, open && !payerIsUser);
  const fields = grant.error instanceof ApiError ? grant.error.fieldErrors : {};
  const items = useMemo(
    () => (orders.data ?? []).flatMap((order) => order.items.map((item) => ({ order, item }))),
    [orders.data],
  );
  const selected = items.find(({ item }) => item.id === orderItemId);
  const ready = orderItemId !== '' && (payerIsUser || customerId !== '');

  function changed() {
    setCommandKey(newMembershipCommandKey('grant'));
  }

  function reset() {
    setOrderItemId('');
    setPayerIsUser(true);
    setCustomerSearch('');
    setCustomerId('');
    setRelationship('');
    setCommandKey(newMembershipCommandKey('grant'));
    grant.reset();
  }

  return (
    <Drawer
      open={open}
      onOpenChange={(next) => {
        if (!next && !grant.isPending) reset();
        onOpenChange(next);
      }}
      title={t('membership.grant.title')}
      description={t('membership.grant.description')}
    >
      <QueryState
        isLoading={orders.isLoading}
        isError={orders.isError}
        error={orders.error}
        isEmpty={orders.data?.length === 0}
        emptyText={t('membership.grant.noConfirmedOrders')}
        onRetry={() => orders.refetch()}
      >
        <div className="space-y-4">
          <FormField label={t('membership.grant.orderItem')} htmlFor="grant-order-item" error={fields.orderItemId} required>
            <select id="grant-order-item" className="field" value={orderItemId} onChange={(event) => { setOrderItemId(event.target.value); changed(); }}>
              <option value="">{t('membership.grant.chooseOrderItem')}</option>
              {items.map(({ order, item }) => (
                <option key={item.id} value={item.id}>{order.orderNo} · {item.description} · ×{item.quantity}</option>
              ))}
            </select>
          </FormField>
          {selected ? (
            <div className="border-y border-line py-3 text-sm">
              <p><span className="text-muted">{t('membership.grant.payer')}: </span><span className="font-medium text-ink">{selected.order.customerName}</span></p>
              <p className="mt-1 text-xs text-muted">{selected.order.branchName ?? selected.order.branchId}</p>
            </div>
          ) : null}
          <label className="flex items-center gap-2 text-sm text-ink">
            <input type="checkbox" checked={payerIsUser} onChange={(event) => { setPayerIsUser(event.target.checked); setCustomerId(''); changed(); }} />
            {t('membership.grant.payerIsUser')}
          </label>
          {!payerIsUser ? (
            <>
              <FormField label={t('membership.change.findCustomer')} htmlFor="grant-customer-search">
                <input id="grant-customer-search" className="field" value={customerSearch} onChange={(event) => setCustomerSearch(event.target.value)} />
              </FormField>
              <QueryState isLoading={customers.isLoading} isError={customers.isError} error={customers.error} onRetry={() => customers.refetch()}>
                <FormField label={t('membership.grant.user')} htmlFor="grant-customer" error={fields.participants} required>
                  <select id="grant-customer" className="field" value={customerId} onChange={(event) => { setCustomerId(event.target.value); changed(); }}>
                    <option value="">{t('membership.change.chooseCustomer')}</option>
                    {(customers.data ?? []).map((customer) => <option key={customer.id} value={customer.id}>{customer.customerCode} · {customer.fullName} · {customer.phone ?? '—'}</option>)}
                  </select>
                </FormField>
                <FormField label={t('membership.grant.relationship')} htmlFor="grant-relationship">
                  <input id="grant-relationship" className="field" value={relationship} onChange={(event) => { setRelationship(event.target.value); changed(); }} />
                </FormField>
              </QueryState>
            </>
          ) : null}
          <p className="text-xs text-muted">{t('membership.grant.pendingAfterGrant')}</p>
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => onOpenChange(false)}>{t('action.huy')}</Button>
            <Button disabled={!ready || grant.isPending} onClick={() => {
              if (!ready) return;
              grant.mutate({ orderItemId, idempotencyKey: commandKey, participants: payerIsUser ? undefined : [{ customerId, relationshipLabel: relationship.trim() || undefined }] }, { onSuccess: () => { reset(); onOpenChange(false); } });
            }}>{grant.isPending ? t('state.dangXuLy') : t('membership.grant.submit')}</Button>
          </div>
        </div>
      </QueryState>
    </Drawer>
  );
}
