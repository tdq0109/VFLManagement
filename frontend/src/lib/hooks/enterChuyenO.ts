/* Enter chuyển ô — phần thuần DOM, không phụ thuộc React (để kiểm được trên một
   trang HTML trần, xem docs/CHUAN_UI.md §4).

   Quy tắc đã chốt (17/11/2026):
   - Enter ở một ô → sang ô kế tiếp.
   - Enter ở ô CUỐI → nhảy tới nút Lưu, KHÔNG tự lưu. Enter tại nút Lưu (hành vi
     gốc của nút) hoặc Ctrl/⌘+Enter ở bất kỳ đâu mới lưu.
   - Shift+Enter → lùi một ô.
   - Textarea: Enter xuống dòng như thường; Ctrl+Enter vẫn lưu.

   Không giành phím của ai:
   - Phím đã bị component khác xử lý (`defaultPrevented`) — ô tìm-và-chọn, ô
     nhập mã… gọi preventDefault khi tự dùng Enter. Hook nghe ở `window` nên chạy
     SAU mọi handler của React.
   - Ô hoặc vùng có `data-enter="rieng"`.
   - Combobox đang mở (`aria-expanded="true"`): Enter là để chọn mục.
   - Đang gõ dở bằng bộ gõ (IME, chữ gạch chân): chặn Enter để form không lưu
     nhầm, nhưng không chuyển ô — Enter đó là để chốt chữ. */

/** Phần tử được coi là "ô" để Enter đi qua. Nút không phải ô: Enter trên nút là bấm nút. */
const CHON_O = 'input, select, textarea, [role="combobox"], [contenteditable="true"]';

const LOAI_KHONG_PHAI_O = new Set(['hidden', 'button', 'submit', 'reset', 'image', 'file']);

function laO(el: Element | null): el is HTMLElement {
  if (!(el instanceof HTMLElement) || !el.matches(CHON_O)) return false;
  return !(el instanceof HTMLInputElement && LOAI_KHONG_PHAI_O.has(el.type));
}

/** Ô có thể đặt con trỏ vào và gõ / chọn được. */
function dungDuoc(el: HTMLElement): boolean {
  if (el.tabIndex < 0) return false;
  if ((el as HTMLInputElement).disabled) return false;
  if ((el as HTMLInputElement).readOnly) return false;
  if (el.closest('[aria-hidden="true"], [inert], fieldset[disabled]')) return false;
  return el.getClientRects().length > 0;
}

/** Các ô trong vùng theo thứ tự trên trang. Nhóm radio chỉ tính một ô (ô đang chọn, hoặc ô đầu). */
export function danhSachO(vung: ParentNode): HTMLElement[] {
  const ra: HTMLElement[] = [];
  const nhomRadio = new Set<string>();
  for (const el of Array.from(vung.querySelectorAll(CHON_O))) {
    if (!laO(el) || !dungDuoc(el)) continue;
    if (el instanceof HTMLInputElement && el.type === 'radio' && el.name) {
      if (nhomRadio.has(el.name)) continue;
      nhomRadio.add(el.name);
      const dangChon = (el.form ?? vung).querySelector<HTMLInputElement>(
        `input[type="radio"][name="${CSS.escape(el.name)}"]:checked`,
      );
      ra.push(dangChon && dungDuoc(dangChon) ? dangChon : el);
      continue;
    }
    ra.push(el);
  }
  return ra;
}

/** Nút Lưu của vùng: `[data-nut-luu]`, rồi nút submit của form (kể cả nút ở chân
    Drawer gắn bằng thuộc tính `form="…"`), rồi nút submit trong cùng hộp thoại. */
export function timNutLuu(vung: HTMLElement): HTMLButtonElement | null {
  const form = vung instanceof HTMLFormElement ? vung : vung.querySelector('form');
  const cacNoi: (ParentNode | null)[] = [vung, vung.closest('[role="dialog"]')];
  for (const noi of cacNoi) {
    const nut = noi?.querySelector<HTMLButtonElement>('[data-nut-luu]');
    if (nut) return nut;
  }
  if (form) {
    const nut = Array.from(form.elements).find(
      (el): el is HTMLButtonElement => el instanceof HTMLButtonElement && el.type === 'submit',
    );
    if (nut) return nut;
  }
  for (const noi of cacNoi) {
    const nut = noi?.querySelector<HTMLButtonElement>('button[type="submit"]');
    if (nut) return nut;
  }
  return null;
}

function datConTro(el: HTMLElement) {
  el.focus();
  el.scrollIntoView?.({ block: 'nearest' });
}

function luu(vung: HTMLElement) {
  const nut = timNutLuu(vung);
  if (nut) {
    if (!nut.disabled) nut.click();
    return;
  }
  const form = vung instanceof HTMLFormElement ? vung : vung.querySelector('form');
  form?.requestSubmit();
}

/** Ô ngay sau `tu` theo thứ tự trên trang (dùng khi `tu` không nằm trong danh sách ô). */
function oSau(ds: HTMLElement[], tu: HTMLElement): HTMLElement | undefined {
  return ds.find((o) => tu.compareDocumentPosition(o) & Node.DOCUMENT_POSITION_FOLLOWING);
}

/**
 * Xử lý một lần nhấn phím trong `vung`. Trả `true` nếu đã xử lý (đã chặn hành vi gốc).
 */
export function xuLyEnter(e: KeyboardEvent, vung: HTMLElement): boolean {
  if (e.key !== 'Enter' || e.defaultPrevented) return false;
  const dich = e.target instanceof HTMLElement ? e.target : null;
  if (!dich || !vung.contains(dich)) return false;
  if (dich.closest('[data-enter="rieng"]')) return false;

  /* Vùng có nhiều form (Drawer chi tiết có form ghi chăm sóc + form thêm việc…): ô kế tiếp,
     ô cuối và nút Lưu tính trong FORM chứa ô đang gõ, không lẫn sang form khác. */
  const form = dich.closest('form');
  if (form && form !== vung && vung.contains(form)) vung = form;

  const laVanBanNhieuDong = dich instanceof HTMLTextAreaElement || dich.isContentEditable;
  const ctrl = e.ctrlKey || e.metaKey;

  /* Bộ gõ đang ghép chữ: Enter để chốt chữ. Chặn hành vi gốc trước (để form
     không lưu nhầm) rồi mới dừng, theo đúng thứ tự quy tắc ime-composition-enter. */
  if (e.isComposing || e.keyCode === 229) {
    if (!laVanBanNhieuDong && laO(dich)) e.preventDefault();
    return true;
  }

  if (laVanBanNhieuDong && !ctrl) return false;

  if (ctrl) {
    e.preventDefault();
    if (!e.repeat) luu(vung);
    return true;
  }
  if (e.altKey) return false;
  if (!laO(dich)) return false; // nút, liên kết: để trình duyệt bấm như thường
  if (dich.getAttribute('aria-expanded') === 'true') return false;

  e.preventDefault();
  if (e.repeat) return true;

  const ds = danhSachO(vung);
  const i = ds.indexOf(dich);

  if (e.shiftKey) {
    const truoc = i > 0 ? ds[i - 1] : undefined;
    if (truoc) datConTro(truoc);
    return true;
  }

  const sau = i >= 0 ? ds[i + 1] : oSau(ds, dich);
  if (sau) {
    datConTro(sau);
  } else {
    const nut = timNutLuu(vung);
    if (nut && !nut.disabled) datConTro(nut);
  }
  return true;
}

/** Ô nhập đầu tiên còn trống chỗ gõ trong vùng — để mở form là gõ được ngay. */
export function oNhapDau(vung: ParentNode): HTMLElement | undefined {
  return danhSachO(vung)[0];
}
