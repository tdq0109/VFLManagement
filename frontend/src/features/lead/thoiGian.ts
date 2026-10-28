import type { LyDo } from '@/lib/i18n';

/* Thời gian hiển thị trên màn Lead — hàm thuần, trả khoá i18n (LyDo) để màn
   tự dịch. Sale nhìn "Hôm nay 18:00" / "Quá 2 giờ" nhanh hơn "17/09/2026 18:00". */

const pad2 = (n: number): string => String(n).padStart(2, '0');

function dauNgay(d: Date): number {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
}

function gioPhut(d: Date): string {
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/** Mốc lịch (hẹn, tập thử, gọi lại): "Hôm nay 18:00", "Mai 09:30", "Thứ 2 19:00" / "20/09 19:00". */
export function mocLich(iso: string, now: Date): LyDo {
  const d = new Date(iso);
  const lech = Math.round((dauNgay(d) - dauNgay(now)) / 86_400_000);
  const gio = gioPhut(d);
  if (lech === 0) return { khoa: 'lead.tg.homNay', thamSo: { gio } };
  if (lech === 1) return { khoa: 'lead.tg.mai', thamSo: { gio } };
  if (lech === -1) return { khoa: 'lead.tg.homQua', thamSo: { gio } };
  const ngay = `${pad2(d.getDate())}/${pad2(d.getMonth() + 1)}`;
  return { khoa: 'lead.tg.ngay', thamSo: { ngay, gio } };
}

/** Khoảng đã qua: "Vừa xong", "5 phút trước", "3 giờ trước", "2 ngày trước". */
export function daQua(iso: string, now: Date): LyDo {
  const phut = Math.floor((now.getTime() - Date.parse(iso)) / 60_000);
  if (phut < 1) return { khoa: 'lead.tg.vuaXong' };
  if (phut < 60) return { khoa: 'lead.tg.phutTruoc', thamSo: { so: phut } };
  const gio = Math.floor(phut / 60);
  if (gio < 24) return { khoa: 'lead.tg.gioTruoc', thamSo: { so: gio } };
  return { khoa: 'lead.tg.ngayTruoc', thamSo: { so: Math.floor(gio / 24) } };
}

/** Quá hạn bao lâu: "Quá 40 phút", "Quá 3 giờ", "Quá 2 ngày". */
export function quaHan(iso: string, now: Date): LyDo {
  const phut = Math.max(1, Math.floor((now.getTime() - Date.parse(iso)) / 60_000));
  if (phut < 60) return { khoa: 'lead.tg.quaPhut', thamSo: { so: phut } };
  const gio = Math.floor(phut / 60);
  if (gio < 24) return { khoa: 'lead.tg.quaGio', thamSo: { so: gio } };
  return { khoa: 'lead.tg.quaNgay', thamSo: { so: Math.floor(gio / 24) } };
}

/** ISO → giá trị cho <input type="datetime-local"> theo giờ địa phương. */
export function sangODatetime(iso: string | Date): string {
  const d = typeof iso === 'string' ? new Date(iso) : iso;
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${gioPhut(d)}`;
}

/** Giá trị datetime-local (giờ địa phương) → ISO. Rỗng → undefined. */
export function tuODatetime(value: string): string | undefined {
  if (!value) return undefined;
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? undefined : d.toISOString();
}

/** Giá trị datetime-local của lúc này — mặc định cho ô thời điểm liên hệ (lịch hẹn, tập thử). */
export function bayGioODatetime(now = new Date()): string {
  return sangODatetime(now);
}

/**
 * Như {@link tuODatetime}, nhưng ô vẫn để mặc định "lúc này" mà đã lùi về quá khứ (form mở lâu)
 * thì gửi đúng thời điểm bấm — để backend không báo "giờ đã qua" cho giá trị người dùng chưa đụng tới.
 */
export function tuODatetimeHoacBayGio(value: string, macDinh: string): string | undefined {
  const iso = tuODatetime(value);
  if (!iso || value !== macDinh) return iso;
  return Date.parse(iso) < Date.now() ? new Date().toISOString() : iso;
}

/** Mốc tròn gần nhất sau `phut` phút, làm giá trị gợi ý cho ô chọn giờ. */
export function mocGoiY(phut: number, now = new Date()): string {
  const d = new Date(now.getTime() + phut * 60_000);
  d.setMinutes(Math.ceil(d.getMinutes() / 15) * 15, 0, 0);
  return sangODatetime(d);
}
