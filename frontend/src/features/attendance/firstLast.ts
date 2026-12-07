/** Of a day's punches (oldest first), only the first (in) and the last (out); one punch → in only. */
export function firstAndLast<T>(punches: T[]): { punch: T; kind: 'in' | 'out' }[] {
  const first = punches[0];
  const last = punches[punches.length - 1];
  if (first === undefined || last === undefined) return [];
  return punches.length === 1 ? [{ punch: first, kind: 'in' }] : [{ punch: first, kind: 'in' }, { punch: last, kind: 'out' }];
}
