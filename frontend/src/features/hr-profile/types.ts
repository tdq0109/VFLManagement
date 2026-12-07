/* Positions and pay terms of one employee (HR SRS v1.1, UC-NS-03 / UC-NS-04).
   Mirrors backend `dto/hr/EmployeeHrViews.java`. Ids are strings, dates yyyy-MM-dd, money in whole VND. */

export type Rank = 'junior' | 'senior' | 'master';

export interface Position {
  id: string;
  jobRoleId: string;
  jobRoleCode: string;
  jobRoleName: string;
  locationId: string;
  locationName: string;
  rank?: Rank;
  managerId?: string;
  managerCode?: string;
  managerName?: string;
  primary: boolean;
  validFrom: string;
  validTo?: string;
  active: boolean;
}

export interface PositionList {
  items: Position[];
  canEdit: boolean;
}

export interface NewPosition {
  jobRoleId: string;
  locationId: string;
  rank?: Rank | null;
  managerId?: string | null;
  validFrom?: string;
  primary?: boolean;
}

export interface PositionChange {
  rank?: Rank | null;
  managerId?: string | null;
  primary?: boolean;
}

export interface ManagerCandidate {
  id: string;
  code: string;
  fullName: string;
}

export type EmploymentType = 'official' | 'probation' | 'part_time' | 'collaborator';
export type PayBasis = 'monthly' | 'daily';
export type PtRateMode = 'fixed' | 'percent';

export interface PayTerm {
  id: string;
  validFrom: string;
  validUntil?: string;
  employmentType: EmploymentType;
  payBasis: PayBasis | 'hourly';
  baseAmount: number;
  insuranceBase?: number;
  standardDays?: number;
  ptRateMode?: PtRateMode;
  ptSessionRate?: number;
  /** Share of the session value, 0..1. */
  ptSessionPercent?: number;
  classRate?: number;
  current: boolean;
}

export interface PayTermList {
  items: PayTerm[];
  canEdit: boolean;
}

export interface NewPayTerm {
  validFrom?: string;
  employmentType: EmploymentType;
  payBasis: PayBasis;
  baseAmount: number | null;
  insuranceBase?: number | null;
  standardDays?: number | null;
  ptRateMode?: PtRateMode | null;
  ptSessionRate?: number | null;
  ptSessionPercent?: number | null;
  classRate?: number | null;
}

/** Job role codes that carry a PT / class teacher rank (backend RANKED_ROLES). */
export const RANKED_ROLES: readonly string[] = ['PT', 'GIAO_VIEN'];
export const RANKS: readonly Rank[] = ['junior', 'senior', 'master'];
export const EMPLOYMENT_TYPES: readonly EmploymentType[] = ['official', 'probation', 'part_time', 'collaborator'];
