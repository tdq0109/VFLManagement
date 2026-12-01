/* HR parameters (HR SRS v1.1, UC-NS-05). Mirrors backend `dto/hr/HrParameterViews.java`. */

export type ParameterUnit = 'days' | 'weekday' | 'minutes' | 'vnd' | 'ratio';
export type ParameterSource = 'club' | 'company' | 'default';

export interface HrParameter {
  key: string;
  group: 'leave' | 'attendance' | 'payroll';
  unit: ParameterUnit;
  min: number;
  max: number;
  defaultValue: number;
  value: number;
  source: ParameterSource;
  validFrom?: string;
  next?: { value: number; validFrom: string };
}

export interface HrParameterList {
  locationId?: string;
  items: HrParameter[];
  canEdit: boolean;
}

export interface NewParameterVersion {
  key: string;
  value: number;
  validFrom?: string;
  locationId?: string;
}
