import { api } from '@/lib/api';
import type { HrParameterList, NewParameterVersion } from './types';

/* The only place that knows the HR parameter endpoints.
     HrParameterController  @RequestMapping("/api/v1/hr-parameters") */

const BASE = '/v1/hr-parameters';

export const hrSettingsApi = {
  list(locationId?: string): Promise<HrParameterList> {
    return api.get<HrParameterList>(BASE, { query: { locationId } });
  },

  save(input: NewParameterVersion): Promise<HrParameterList> {
    return api.post<HrParameterList>(BASE, input);
  },
};
