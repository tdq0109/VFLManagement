# VFLManagement — CRM VFL (monorepo)

# CLAUDE.md

Behavioral guidelines to reduce common LLM coding mistakes. Merge with project-specific instructions as needed.

**Tradeoff:** These guidelines bias toward caution over speed. For trivial tasks, use judgment.

## 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

## 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

## 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

## 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.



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

## Ngôn ngữ trong code mới (từ 30/11/2026)

Phần **mới viết** (file, lớp, API mới) dùng **tiếng Anh**:
- Tên lớp, hàm, biến, hằng, package / thư mục mới (Java, TypeScript): `AttendanceService`, `recordPunch`, `features/attendance`.
- Comment, Javadoc / JSDoc, tên và `@DisplayName` của test.
- Đường dẫn API và tên trường JSON của endpoint mới: `/api/v1/attendance/monitor`, `clockInAt`, `lateMinutes`.
- Tên bảng / cột trong migration vẫn tiếng Anh như trước.

Giữ **tiếng Việt**:
- Chữ người dùng đọc: nhãn màn hình (`vi.json`), thông báo lỗi trong `ProblemException` (`title`, `errors`).
- Commit message, mô tả PR, tài liệu `.md`.

Code cũ đang sửa thì giữ tên cũ, không đổi tên hàng loạt. Thêm hàm mới vào lớp cũ thì đặt tên tiếng Anh.

## Khi thêm hoặc sửa tính năng

1. Có giao diện → làm theo `frontend/CLAUDE.md` + `frontend/docs/CHUAN_UI.md` (nút, form, Enter chuyển ô, phân trang 20/50/100, xác nhận thao tác nguy hiểm, tablet ngang 1024px).
2. Có API → làm theo `backend/CLAUDE.md` (dạng `Paged`, phân trang trong SQL, lỗi ProblemDetails gắn vào ô, quyền, migration).
3. Không tự đặt chuẩn mới trong màn của mình. Thiếu component / quy ước thì bổ sung vào component nền và `CHUAN_UI.md` trước, rồi mới dùng.

