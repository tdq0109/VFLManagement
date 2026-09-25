'use client';

import { useEffect, useState, type FormEvent } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { api, ApiError } from '@/lib/api';
import { internalPath } from '@/lib/auth/paths';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useDonPhienKhiVaoManDangNhap } from '@/lib/query/donPhien';

/* Form đăng nhập tối giản — placeholder. Designer sẽ giao bản chính thức sau.
   Gọi `/api/auth/login`; nếu thành công, Next đã đặt cookie httpOnly nên chỉ cần
   điều hướng và `router.refresh()` để server đọc lại phiên. */
export function LoginForm() {
  const router = useRouter();
  const params = useSearchParams();
  const [loading, setLoading] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  /* Mã doanh nghiệp: chỉ cần khi cùng email có tài khoản ở nhiều doanh nghiệp
     (VD dữ liệu dev và bản dùng thử). Ẩn mặc định cho gọn; mở sẵn khi có ?dn=. */
  const [coMa, setCoMa] = useState(() => Boolean(params.get('dn')));
  const t = useT();
  const donPhien = useDonPhienKhiVaoManDangNhap();

  /* CLB không được sống sót qua trang đăng nhập.

     Nút Đăng xuất không phải đường ra duy nhất: hết phiên thì server chuyển
     hướng qua GET /api/auth/thoat, đường đó không chạy mã client nên
     sessionStorage giữ nguyên CLB của người trước. Quầy dùng chung máy nên
     người sau sẽ bán vé vào nhầm cơ sở. Dọn cả cache truy vấn, xem
     lib/query/donPhien.ts. */
  useEffect(() => {
    donPhien();
    /* Chỉ chạy lúc gắn: `donPhien` đổi mỗi lần render nên KHÔNG đưa vào phụ
       thuộc — đưa vào là xoá cache sau mỗi lần gõ phím. */
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setLoading(true);
    setFormError(null);
    setFieldErrors({});

    const data = new FormData(e.currentTarget);
    const maDn = String(data.get('tenantCode') ?? '').trim().toUpperCase();
    const body = {
      email: String(data.get('email') ?? '').trim(),
      password: String(data.get('password') ?? ''),
      ...(maDn ? { tenantCode: maDn } : {}),
    };

    try {
      await api.post('/auth/login', body);
      router.replace(internalPath(params.get('tu')));
      router.refresh();
    } catch (err) {
      if (err instanceof ApiError) {
        setFieldErrors(err.fieldErrors);
        if (err.isAuth) setFormError(t('dangNhap.saiThongTin'));
        /* Lỗi không có `detail`/`title` chỉ mang KHOÁ — `err.message` là chữ cho
           lập trình viên ("HTTP 503"), không phải câu để đưa lên màn. */
        else if (!err.isValidation) {
          setFormError(
            err.khoaThongDiep ? t(err.khoaThongDiep, { ma: err.status }) : err.message,
          );
        }
      } else {
        setFormError(t('dangNhap.khongKetNoi'));
      }
      setLoading(false);
    }
  }

  return (
    <form onSubmit={onSubmit} className="space-y-4" noValidate>
      {formError ? (
        <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
          {formError}
        </p>
      ) : null}

      <div className="space-y-1">
        <label htmlFor="email" className="text-sm font-medium text-ink">
          {t('chung.email')}
        </label>
        <input id="email" name="email" type="email" autoComplete="username" required className="field" />
        {fieldErrors.email ? <p className="text-xs text-bad">{fieldErrors.email}</p> : null}
      </div>

      <div className="space-y-1">
        <label htmlFor="password" className="text-sm font-medium text-ink">
          {t('chung.matKhau')}
        </label>
        <input
          id="password"
          name="password"
          type="password"
          autoComplete="current-password"
          required
          className="field"
        />
        {fieldErrors.password ? <p className="text-xs text-bad">{fieldErrors.password}</p> : null}
      </div>

      {coMa ? (
        <div className="space-y-1">
          <label htmlFor="tenantCode" className="text-sm font-medium text-ink">
            {t('dangNhap.maDoanhNghiep')}
          </label>
          <input
            id="tenantCode"
            name="tenantCode"
            autoComplete="organization"
            defaultValue={params.get('dn') ?? ''}
            className="field font-mono uppercase"
          />
          <p className="text-xs text-muted">{t('dangNhap.maDoanhNghiepGoiY')}</p>
        </div>
      ) : (
        <button
          type="button"
          onClick={() => setCoMa(true)}
          className="text-xs font-semibold text-brand hover:underline"
        >
          {t('dangNhap.dangNhapDoanhNghiepKhac')}
        </button>
      )}

      <Button type="submit" disabled={loading} className="w-full">
        {loading ? t('state.dangDangNhap') : t('action.dangNhap')}
      </Button>
    </form>
  );
}
