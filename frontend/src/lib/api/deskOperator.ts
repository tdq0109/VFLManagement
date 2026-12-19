/* V87: token of the receptionist on duty on this desk computer. The API client sends it in the
   X-Desk-Operator header with every call so the backend can log who worked the shared desk account.
   Kept per computer (localStorage), so every tab of the desk shares it. Storage may throw (private
   mode, blocked storage): then nobody is on duty, which the backend allows. */

const KEY = 'vfl.deskOperator';
export const DESK_OPERATOR_HEADER = 'X-Desk-Operator';

export function getDeskOperatorToken(): string | null {
  try {
    return typeof window === 'undefined' ? null : window.localStorage.getItem(KEY);
  } catch {
    return null;
  }
}

export function setDeskOperatorToken(token: string | null): void {
  try {
    if (token) window.localStorage.setItem(KEY, token);
    else window.localStorage.removeItem(KEY);
  } catch {
    /* ignore: see above */
  }
}
