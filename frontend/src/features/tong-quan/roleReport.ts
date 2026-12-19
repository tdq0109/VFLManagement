import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { kyHopLe } from './tong-quan';
import { roleReportApi, type PeriodQuery } from './api';
import type { Ky } from './types';

/* Role reports (bug log rows 42/43) — Operations and Sales tabs of the Overview screen.
   Every figure is computed by the backend (RoleReportService) on the rules of the club's
   "WEST BAY 2026" sheet: revenue = receipts − refunds without VAT and POS fee, two sellers split
   a contract in half, a NEW / RENEW contract counts once. Never add these up again on the screen. */

export const OPERATION_METRICS = [
  'new-members',
  'renewals',
  'freezes',
  'extensions',
  'active-members',
  'expiring',
  'check-ins',
  'group-classes',
  'visits',
  'trials-fo',
  'trials-fa',
  'pt-shows',
] as const;
export type OperationMetric = (typeof OPERATION_METRICS)[number];

export interface Metric {
  code: OperationMetric;
  count: number;
  /** group-classes: attendees of all classes; 0 for the others. */
  quantity: number;
}

export interface Operations {
  fromDate: string;
  toDate: string;
  locationId: string | null;
  metrics: Metric[];
  /** null = the viewer has no revenue permission. */
  revenue: number | null;
}

export interface DetailRow {
  id: string;
  at: string | null;
  until: string | null;
  customerCode: string | null;
  name: string | null;
  item: string | null;
  staff: string | null;
  note: string | null;
  quantity: number | null;
  amount: number | null;
}

export interface Club {
  target: number;
  revenue: number;
  mbs: number;
  pt: number;
  retail: number;
  other: number;
  cash: number;
  transfer: number;
  card: number;
  otherMethod: number;
  newCount: number;
  newRevenue: number;
  renewCount: number;
  renewRevenue: number;
  unassigned: number;
}

export type Team = 'sale' | 'pt';

export interface SellerRow {
  employeeId: string;
  name: string;
  team: Team;
  target: number | null;
  revenue: number;
  newCount: number;
  newRevenue: number;
  renewCount: number;
  renewRevenue: number;
  trials: number;
  sessions: number;
}

export interface TeamTotal {
  team: Team;
  target: number;
  revenue: number;
  newCount: number;
  newRevenue: number;
  renewCount: number;
  renewRevenue: number;
  trials: number;
  sessions: number;
}

/** Tabs the viewer may open at the club in view; team: the only seller table shown, null = both. */
export interface Access {
  operations: boolean;
  sales: boolean;
  team: Team | null;
}

export interface Sales {
  fromDate: string;
  toDate: string;
  locationId: string | null;
  club: Club;
  sellers: SellerRow[];
  teams: TeamTotal[];
}

export interface SaleLine {
  id: string;
  at: string;
  receiptNo: string;
  customerCode: string | null;
  customerName: string | null;
  item: string;
  kind: string | null;
  category: 'mbs' | 'pt' | 'retail' | 'other';
  amount: number;
  credited: number;
}

export interface Paged<T> {
  items: T[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
}

function period(ky: Ky, locationId: string | undefined): PeriodQuery {
  return { fromDate: ky.tuNgay, toDate: ky.denNgay, locationId };
}

/* Hooks. keepPreviousData: changing the period fades the old figures instead of blanking them. */

export function useOperations(ky: Ky, locationId: string | undefined) {
  const q = period(ky, locationId);
  return useQuery({
    queryKey: keys.tongQuan.roleReport('operations', q),
    queryFn: () => roleReportApi.operations(q),
    enabled: kyHopLe(ky),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}

export function useOperationsDetail(
  metric: OperationMetric | null,
  ky: Ky,
  locationId: string | undefined,
  page: number,
  pageSize: number,
) {
  const q = period(ky, locationId);
  return useQuery({
    queryKey: keys.tongQuan.roleReport('operations-detail', {
      metric,
      ...q,
      page,
      pageSize,
    }),
    queryFn: () => roleReportApi.operationsDetail(metric as OperationMetric, q, page, pageSize),
    enabled: metric !== null && kyHopLe(ky),
    placeholderData: keepPreviousData,
  });
}

export function useRoleReportAccess(locationId: string | undefined) {
  return useQuery({
    queryKey: keys.tongQuan.roleReport('access', { locationId }),
    queryFn: () => roleReportApi.access(locationId),
    staleTime: 60_000,
  });
}

export function useSales(ky: Ky, locationId: string | undefined) {
  const q = period(ky, locationId);
  return useQuery({
    queryKey: keys.tongQuan.roleReport('sales', q),
    queryFn: () => roleReportApi.sales(q),
    enabled: kyHopLe(ky),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}

export function useSellerLines(
  employeeId: string | null,
  ky: Ky,
  locationId: string | undefined,
  page: number,
  pageSize: number,
) {
  const q = period(ky, locationId);
  return useQuery({
    queryKey: keys.tongQuan.roleReport('seller-lines', {
      employeeId,
      ...q,
      page,
      pageSize,
    }),
    queryFn: () => roleReportApi.sellerLines(employeeId as string, q, page, pageSize),
    enabled: employeeId !== null && kyHopLe(ky),
    placeholderData: keepPreviousData,
  });
}
