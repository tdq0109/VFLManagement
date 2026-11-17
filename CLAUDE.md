# VFLManagement — CRM VFL (monorepo)

| Thư mục | Nội dung | Quy tắc riêng |
|---|---|---|
| `frontend/` | Next.js 16 + Tailwind, màn hình CRM | `frontend/CLAUDE.md`, chuẩn giao diện `frontend/docs/CHUAN_UI.md` |
| `backend/` | Spring Boot + PostgreSQL (RLS), Flyway | `backend/CLAUDE.md` |
| `face-bridge/` | Cầu nối máy chấm công khuôn mặt | `docs/MAY_CHAM_CONG_KHUON_MAT.md` |
| `deploy/`, `docs/TRIEN_KHAI.md` | Triển khai VPS | |

## Quy ước chung

- Git flow, commit, PR, migration: `CONTRIBUTING.md`. Nhánh `feature/…` / `fix/…` tách từ `develop`, PR vào `develop`; `main` = production.
- Commit theo Conventional Commits, mô tả tiếng Việt: `feat(lead): …`, `fix(hop-dong): …`.
- Một tính năng đụng cả API và màn: sửa `backend/` và `frontend/src/features/<nhom>/api.ts` trong **cùng một PR**.

## Khi thêm hoặc sửa tính năng

1. Có giao diện → làm theo `frontend/CLAUDE.md` + `frontend/docs/CHUAN_UI.md` (nút, form, Enter chuyển ô, phân trang 20/50/100, xác nhận thao tác nguy hiểm, tablet ngang 1024px).
2. Có API → làm theo `backend/CLAUDE.md` (dạng `Paged`, phân trang trong SQL, lỗi ProblemDetails gắn vào ô, quyền, migration).
3. Không tự đặt chuẩn mới trong màn của mình. Thiếu component / quy ước thì bổ sung vào component nền và `CHUAN_UI.md` trước, rồi mới dùng.
