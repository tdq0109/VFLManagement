package vn.vfl.crm.dto.hoivien;

import lombok.*;
import java.util.List;

/**
 * Flat paged response matching FE Paged<T> type exactly:
 * { items, page, pageSize, total, totalPages }
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class HoiVienPageResponse {
    private List<HoiVienResponse> items;
    private int page;
    private int pageSize;
    private long total;
    private int totalPages;
}
