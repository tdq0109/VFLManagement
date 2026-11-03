'use client';

import { useState } from 'react';
import { Settings2 } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { duocSuaNguonLead } from '@/lib/auth/capabilities';
import { DanhMucNguonDrawer } from './DanhMucNguonDrawer';

/* Lối tắt sửa danh mục nguồn ngay cạnh ô chọn nguồn (form Sửa hồ sơ, form
   Thêm lead): đổi tên, thêm, ẩn nguồn / nguồn chi tiết mà không phải rời form.
   Lưu xong, ô chọn tự cập nhật (sự kiện nguonThayDoi làm mới danh mục lead).
   Chỉ người có quyền sửa danh mục nguồn (LEAD_SOURCE_MANAGE, V55) mới thấy — backend vẫn chặn thật. */
export function NutSuaNguon() {
  const t = useT();
  const user = useSession();
  const [mo, setMo] = useState(false);
  if (!duocSuaNguonLead(user)) return null;
  return (
    <>
      <button
        type="button"
        onClick={() => setMo(true)}
        className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline"
      >
        <Settings2 className="h-3.5 w-3.5" aria-hidden />
        {t('lead.nguonQl.suaNhanh')}
      </button>
      {mo ? (
        /* Nút này nằm trong <form> của Sửa hồ sơ / Thêm lead. Ngăn kéo render qua
           portal nhưng sự kiện React vẫn nổi theo cây component: submit ô "Thêm
           nguồn" sẽ nổi lên và gửi luôn form ngoài. Chặn tại đây. */
        <span className="contents" onSubmit={(e) => e.stopPropagation()}>
          <DanhMucNguonDrawer open onClose={() => setMo(false)} />
        </span>
      ) : null}
    </>
  );
}
