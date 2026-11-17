package vn.vfl.crm.dto.common;

import java.util.List;

/**
 * Một trang danh sách — cùng dạng với các {@code *Views.Paged} đã có (backend/CLAUDE.md, mục Danh sách).
 * {@code page} đếm từ 1; màn cần {@code total} để hiện "41–60 / 1.234".
 */
public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {

    public static final int MAC_DINH = 20;
    public static final int TOI_DA = 100;

    public static <T> Paged<T> of(List<T> items, int page, int pageSize, long total) {
        return new Paged<>(items, page, pageSize, total, soTrang(total, pageSize));
    }

    /** Trang hợp lệ: thiếu hoặc &lt; 1 → 1. */
    public static int trang(Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    /** Số dòng hợp lệ: thiếu → 20, kẹp trong 1..100 (màn chỉ cho 20/50/100). */
    public static int co(Integer pageSize) {
        return pageSize == null ? MAC_DINH : Math.min(Math.max(pageSize, 1), TOI_DA);
    }

    /** Vị trí dòng đầu của trang trong câu SQL ({@code offset}). */
    public static int boQua(int page, int pageSize) {
        return (page - 1) * pageSize;
    }

    public static int soTrang(long total, int pageSize) {
        return (int) Math.max(1, (total + pageSize - 1) / pageSize);
    }
}
