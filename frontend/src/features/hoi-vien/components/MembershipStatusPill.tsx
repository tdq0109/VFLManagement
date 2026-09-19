import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { MembershipChangeStatus, MembershipFreeze, MembershipStatus } from '../types';

type Status = MembershipStatus | MembershipChangeStatus | MembershipFreeze['status'];

const LABELS: Record<Status, string> = {
  pending: 'membership.status.pending',
  active: 'membership.status.active',
  expired: 'membership.status.expired',
  frozen: 'membership.status.frozen',
  cancelled: 'membership.status.cancelled',
  requested: 'membership.status.requested',
  approved: 'membership.status.approved',
  rejected: 'membership.status.rejected',
  applied: 'membership.status.applied',
  unknown: 'membership.status.unknown',
};

function tone(status: Status): 'default' | 'ok' | 'warn' | 'bad' {
  if (status === 'active' || status === 'approved' || status === 'applied') return 'ok';
  if (status === 'pending' || status === 'requested' || status === 'frozen') return 'warn';
  if (status === 'cancelled' || status === 'rejected') return 'bad';
  return 'default';
}

export function MembershipStatusPill({ status }: { status: Status }) {
  const t = useT();
  return <Pill tone={tone(status)}>{t(LABELS[status])}</Pill>;
}
