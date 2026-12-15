import { api } from '@/lib/api';
import { mapChange, mapFreeze, type ChangeRequestWire, type FreezeWire } from '@/features/hoi-vien/api';
import type { PackageOption, PackageServiceListParams, PackageServicePage, PackageServiceRow } from './types';

/* PackageServiceController @RequestMapping("/api/v1/package-services"). Creating, approving and applying use
   the change-request and freeze endpoints through the hoi-vien hooks. */
const BASE = '/v1/package-services';

interface RowWire extends Omit<PackageServiceRow, 'changeRequest' | 'freeze'> {
  changeRequest?: ChangeRequestWire | null;
  freeze?: FreezeWire | null;
}

export const packageServicesApi = {
  async list(params: PackageServiceListParams): Promise<PackageServicePage> {
    const wire = await api.get<Omit<PackageServicePage, 'items'> & { items: RowWire[] }>(BASE, {
      query: {
        locationId: params.locationId,
        kind: params.kind,
        pending: params.pending ? 'true' : undefined,
        page: params.page,
        pageSize: params.pageSize,
      },
    });
    return {
      ...wire,
      items: wire.items.map((r) => ({
        ...r,
        changeRequest: r.changeRequest ? mapChange(r.changeRequest) : undefined,
        freeze: r.freeze ? mapFreeze(r.freeze) : undefined,
      })),
    };
  },

  packages(search: string, locationId?: string): Promise<PackageOption[]> {
    return api.get<PackageOption[]>(`${BASE}/packages`, { query: { search, locationId } });
  },
};
