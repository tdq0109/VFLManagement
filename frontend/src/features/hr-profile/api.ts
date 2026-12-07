import { api } from '@/lib/api';
import type {
  ManagerCandidate,
  NewPayTerm,
  NewPosition,
  PayTermList,
  PositionChange,
  PositionList,
} from './types';

/* The only place that knows the employee HR endpoints.
     EmployeeHrController  @RequestMapping("/api/v1/employees/{employeeId}") */

const base = (employeeId: string) => `/v1/employees/${encodeURIComponent(employeeId)}`;

export const hrProfileApi = {
  positions(employeeId: string): Promise<PositionList> {
    return api.get<PositionList>(`${base(employeeId)}/positions`);
  },

  addPosition(employeeId: string, input: NewPosition): Promise<PositionList> {
    return api.post<PositionList>(`${base(employeeId)}/positions`, input);
  },

  changePosition(employeeId: string, positionId: string, input: PositionChange): Promise<PositionList> {
    return api.patch<PositionList>(`${base(employeeId)}/positions/${encodeURIComponent(positionId)}`, input);
  },

  endPosition(employeeId: string, positionId: string, validTo?: string): Promise<PositionList> {
    return api.post<PositionList>(`${base(employeeId)}/positions/${encodeURIComponent(positionId)}/end`, { validTo });
  },

  managerCandidates(employeeId: string): Promise<ManagerCandidate[]> {
    return api.get<ManagerCandidate[]>(`${base(employeeId)}/manager-candidates`);
  },

  payTerms(employeeId: string): Promise<PayTermList> {
    return api.get<PayTermList>(`${base(employeeId)}/pay-terms`);
  },

  addPayTerm(employeeId: string, input: NewPayTerm): Promise<PayTermList> {
    return api.post<PayTermList>(`${base(employeeId)}/pay-terms`, input);
  },
};
