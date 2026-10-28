'use client';

import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { Check, ChevronDown, Search, X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';

/* Ô CHỌN NHIỀU — nút mở một tấm có hộp tích, thay cho `<select>` chỉ chọn được
   một giá trị.

   Vì sao không dùng `<select multiple>`: nó buộc người dùng giữ Ctrl để chọn
   thêm, không hiện được dấu tích, và trên máy để bàn nhìn như một ô cuộn dính
   lỗi. Hộp tích là cách người vận hành đã quen từ Excel.

   Vì sao tự viết chứ không bọc Radix: cần đúng ba hành vi — bấm ngoài thì đóng,
   Esc thì đóng, tiêu điểm quay lại nút — và chừng đó không đáng thêm một lớp
   phụ thuộc. Khi nào cần dán vào body (ô nằm trong vùng cuộn tràn) thì hẵng
   đổi.

   Danh sách RỖNG mang nghĩa "không lọc" / "mọi giá trị", đúng như quy ước ở
   features/san-pham/types.ts — nên nút hiện `nhanTatCa` chứ không hiện "0 mục".
   Đây là chỗ dễ hiểu nhầm nhất, vì rỗng trông như "chưa chọn gì nên không có
   gì".

   MỤC ĐÃ CHỌN NỔI LÊN ĐẦU MỖI LẦN MỞ. Với danh mục sáu chục sản phẩm, mở ra để
   xem mình đã chọn gì mà phải cuộn đi tìm thì coi như không xem được.

   Thứ tự được CHỤP LẠI lúc mở, không tính lại sau mỗi lần tích: nếu sắp lại
   ngay khi đang bấm thì mục vừa tích nhảy lên đầu và mục kế tiếp trượt vào dưới
   con trỏ — tích tiếp một cái là trúng nhầm mục. Lần mở sau mới xếp lại theo
   lựa chọn mới. */

export interface MucChon<T extends string> {
  giaTri: T;
  nhan: string;
  /** Dòng phụ mờ bên dưới nhãn, ví dụ số lượng hoặc mã. */
  phu?: string;
}

interface Props<T extends string> {
  /** Nhãn cho trình đọc màn hình và tiêu đề tấm chọn. */
  nhan: string;
  muc: MucChon<T>[];
  giaTri: T[];
  onChange: (giaTri: T[]) => void;
  /** Chữ trên nút khi chưa chọn gì. Mặc định: "Tất cả". */
  nhanTatCa?: string;
  /** Hiện nút "Chọn tất cả" / "Bỏ chọn hết" trong tấm. */
  chonTatCa?: boolean;
  /** Ô lọc trong tấm. Bỏ trống thì tự bật khi danh sách dài quá 8 mục — cuộn
      tay qua sáu chục sản phẩm là cách chắc chắn để người dùng bỏ cuộc. */
  timKiem?: boolean;
  className?: string;
  disabled?: boolean;
}

export function MultiSelect<T extends string>({
  nhan,
  muc,
  giaTri,
  onChange,
  nhanTatCa,
  chonTatCa = true,
  timKiem,
  className,
  disabled,
}: Props<T>) {
  const t = useT();
  const uid = useId();
  const [mo, setMo] = useState(false);
  const [loc, setLoc] = useState('');
  /* Ảnh chụp các giá trị đã chọn tại lúc mở tấm — dùng để xếp thứ tự, không
     dùng để biết cái gì đang được chọn (cái đó luôn đọc từ `giaTri`). */
  const [khiMo, setKhiMo] = useState<readonly T[]>([]);
  const boc = useRef<HTMLDivElement>(null);
  const nut = useRef<HTMLButtonElement>(null);

  /* Ảnh chụp được lấy trong chính hành động mở, không trong effect.

     Bản cũ đặt setKhiMo/setLoc trong một useEffect nghe `mo`: React chạy thêm
     một vòng render sau khi tấm đã mở, và quy tắc react-hooks/set-state-in-effect
     báo lỗi đúng. Chụp tại sự kiện thì giá trị có sẵn ngay ở render đầu tiên. */
  function doiMo() {
    setMo((dangMo) => {
      if (!dangMo) {
        setKhiMo(giaTri);
        setLoc('');
      }
      return !dangMo;
    });
  }

  useEffect(() => {
    if (!mo) return;
    function ngoai(e: PointerEvent) {
      if (!boc.current?.contains(e.target as Node)) setMo(false);
    }
    function phim(e: KeyboardEvent) {
      if (e.key === 'Escape') {
        setMo(false);
        nut.current?.focus();
      }
    }
    document.addEventListener('pointerdown', ngoai);
    document.addEventListener('keydown', phim);
    return () => {
      document.removeEventListener('pointerdown', ngoai);
      document.removeEventListener('keydown', phim);
    };
  }, [mo]);

  /* Bỏ dấu khi lọc: gõ "the 3 clb" vẫn ra "Thẻ 3 CLB".

     Chữ đ viết bằng mã ký tự chứ không đặt thẳng trong regex, để
     tools/quet-chuoi-viet.mjs không đếm nhầm nó là chuỗi tiếng Việt hiện ra
     màn hình. */
  const khongDau = (x: string) =>
    x
      .normalize('NFD')
      .replace(/[\u0300-\u036f]/g, '')
      .replace(new RegExp(String.fromCharCode(273), 'g'), 'd')
      .toLowerCase();

  const coTimKiem = timKiem ?? muc.length > 8;
  const hienThi = useMemo(() => {
    const q = khongDau(loc.trim());
    const ds = q
      ? muc.filter((m) => khongDau(m.nhan).includes(q) || khongDau(m.phu ?? '').includes(q))
      : muc;

    if (khiMo.length === 0) return ds;
    /* Giữ nguyên thứ tự gốc trong từng nhóm — chỉ tách làm hai khối, không sắp
       xếp lại theo bảng chữ cái, để danh sách vẫn quen mắt. */
    const daChonLucMo = new Set(khiMo);
    return [...ds.filter((m) => daChonLucMo.has(m.giaTri)), ...ds.filter((m) => !daChonLucMo.has(m.giaTri))];
  }, [muc, loc, khiMo]);

  function bat(v: T) {
    onChange(giaTri.includes(v) ? giaTri.filter((x) => x !== v) : [...giaTri, v]);
  }

  const daChon = muc.filter((m) => giaTri.includes(m.giaTri));
  const chu =
    daChon.length === 0
      ? (nhanTatCa ?? t('chon.tatCa'))
      : daChon.length === 1
        ? (daChon[0]?.nhan ?? '')
        : t('chon.daChonSo', { so: daChon.length });

  return (
    <div ref={boc} className={cn('relative', className)}>
      <button
        ref={nut}
        type="button"
        id={`${uid}-nut`}
        aria-haspopup="true"
        aria-expanded={mo}
        aria-label={nhan}
        disabled={disabled}
        onClick={doiMo}
        className={cn(
          'field flex h-9 items-center justify-between gap-2 py-1.5 text-left text-sm',
          daChon.length > 0 && 'border-brand text-brand-ink',
          disabled && 'cursor-not-allowed opacity-60',
        )}
      >
        <span className="truncate">{chu}</span>
        <span className="flex shrink-0 items-center gap-1">
          {daChon.length > 0 ? (
            <span
              role="button"
              tabIndex={0}
              aria-label={t('chon.boChonHet')}
              onClick={(e) => {
                e.stopPropagation();
                onChange([]);
              }}
              onKeyDown={(e) => {
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault();
                  e.stopPropagation();
                  onChange([]);
                }
              }}
              className="rounded-full p-0.5 text-muted hover:bg-brand-soft hover:text-ink"
            >
              <X className="h-3.5 w-3.5" aria-hidden />
            </span>
          ) : null}
          <ChevronDown className={cn('h-4 w-4 text-muted transition-transform', mo && 'rotate-180')} aria-hidden />
        </span>
      </button>

      {mo ? (
        <div
          role="group"
          aria-labelledby={`${uid}-nut`}
          className="absolute z-30 mt-1 max-h-72 w-full min-w-[15rem] overflow-auto rounded-control border border-line bg-surface p-1 shadow-menu"
        >
          {coTimKiem ? (
            <label className="relative block px-1 pb-1 pt-0.5">
              <span className="sr-only">{t('chon.timTrongDanhSach')}</span>
              <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-muted" aria-hidden />
              <input
                type="search"
                value={loc}
                onChange={(e) => setLoc(e.target.value)}
                placeholder={t('chon.timTrongDanhSach')}
                className="field h-8 py-1 pl-7 text-xs"
              />
            </label>
          ) : null}

          {chonTatCa ? (
            <div className="flex items-center justify-between gap-2 border-b border-line px-2 py-1.5 text-xs">
              <span className="font-semibold text-muted">{nhan}</span>
              <button
                type="button"
                onClick={() =>
                  onChange(
                    giaTri.length === hienThi.length ? [] : hienThi.map((m) => m.giaTri),
                  )
                }
                className="font-semibold text-brand hover:text-brand-ink"
              >
                {giaTri.length === hienThi.length && hienThi.length > 0
                  ? t('chon.boChonHet')
                  : t('chon.chonHet')}
              </button>
            </div>
          ) : null}

          <ul className="py-0.5">
            {hienThi.map((m, i) => {
              const chon = giaTri.includes(m.giaTri);
              /* Vạch ngăn ngay dưới khối "đã chọn lúc mở", để mắt thấy được
                 ranh giới mà không cần chữ giải thích. */
              const ketThucKhoiDauTien =
                khiMo.length > 0 && i > 0 && khiMo.includes(hienThi[i - 1]!.giaTri) && !khiMo.includes(m.giaTri);
              return (
                <li key={m.giaTri} className={cn(ketThucKhoiDauTien && 'mt-1 border-t border-line pt-1')}>
                  <label
                    className={cn(
                      'flex cursor-pointer items-center gap-2 rounded-[8px] px-2 py-1.5 text-sm hover:bg-brand-tint',
                      chon && 'bg-brand-soft',
                    )}
                  >
                    <span
                      className={cn(
                        'flex h-4 w-4 shrink-0 items-center justify-center rounded-[4px] border',
                        chon ? 'border-brand bg-brand text-white' : 'border-line bg-white',
                      )}
                      aria-hidden
                    >
                      {chon ? <Check className="h-3 w-3" /> : null}
                    </span>
                    <input
                      type="checkbox"
                      className="sr-only"
                      checked={chon}
                      onChange={() => bat(m.giaTri)}
                    />
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-ink">{m.nhan}</span>
                      {m.phu ? <span className="block truncate text-[11px] text-muted">{m.phu}</span> : null}
                    </span>
                  </label>
                </li>
              );
            })}
            {hienThi.length === 0 ? (
              <li className="px-2 py-3 text-center text-xs text-muted">{t('chon.khongCoMuc')}</li>
            ) : null}
          </ul>
        </div>
      ) : null}
    </div>
  );
}
