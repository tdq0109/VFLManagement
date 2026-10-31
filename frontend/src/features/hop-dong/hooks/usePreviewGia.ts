import { useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { hopDongApi } from '../api';
import type { PreviewGia, PreviewGiaInput } from '../giaHopDong';

/**
 * Giá hợp đồng theo backend — nguồn tiền chính thức của màn lập hợp đồng.
 *
 * <h3>Vì sao KHÔNG `keepPreviousData`</h3>
 *
 * Mọi hook danh sách trong repo này dùng `keepPreviousData` để bảng không nháy khi đổi trang.
 * Ở đây thì ngược lại: giữ kết quả cũ nghĩa là sau khi người dùng bỏ một dòng hoặc sửa số
 * lượng, bảng tổng tiền vẫn hiện con số của bộ input TRƯỚC — và nút xác nhận vẫn sáng bên
 * cạnh một con số không còn đúng. Đổi input thì số tiền phải biến mất và quay về trạng thái
 * đang tính.
 *
 * <h3>Kết quả của lượt gõ cũ bị bỏ</h3>
 *
 * `queryKey` chứa toàn bộ input, nên mỗi bộ input là một query riêng và react-query tự huỷ
 * lượt đang bay khi key đổi. `signal` được chuyển xuống `fetch` để lượt bị huỷ không tiêu tốn
 * thêm gì ở backend.
 *
 * <h3>staleTime 0</h3>
 *
 * Giá phụ thuộc bảng giá và chương trình khuyến mãi, cả hai có thể đổi giữa lúc form đang mở.
 * Một preview đọc từ cache cũ sẽ bị backend từ chối ở bước xác nhận bằng 409 do fingerprint
 * lệch — thà tính lại còn hơn đưa người dùng tới một lỗi khó hiểu.
 *
 * @param input  bỏ `null` khi form chưa đủ dữ liệu để hỏi giá (chưa chọn CLB, chưa có dòng nào)
 */
export function usePreviewGia(input: PreviewGiaInput | null) {
  return useQuery<PreviewGia>({
    queryKey: keys.hopDong.previewGia(input ?? {}),
    queryFn: ({ signal }) => hopDongApi.previewGia(input as PreviewGiaInput, signal),
    enabled: input !== null && input.lines.length > 0,
    staleTime: 0,
    /* Vượt trần, sai quyền, chương trình hết hạn đều là câu trả lời ĐÚNG của backend, không
       phải sự cố mạng. Thử lại chỉ làm người dùng chờ lâu hơn để nhận cùng một lỗi. */
    retry: false,
  });
}

/**
 * Dựng input preview, trả `null` khi chưa đủ dữ liệu để hỏi giá.
 *
 * Gom ở một nơi để mọi chỗ gọi cùng một luật "khi nào thì hỏi", thay vì mỗi màn tự đoán.
 */
export function inputPreview(args: {
  branchId?: string | null;
  contractType?: PreviewGiaInput['contractType'];
  lines: readonly PreviewGiaInput['lines'][number][];
  discountSource: PreviewGiaInput['discountSource'];
  promotionId?: string | null;
  /** 31/10: nhiều chương trình — có phần tử thì promotionId lấy phần tử đầu. */
  promotionIds?: readonly string[] | null;
  manualAmount?: string | null;
  manualReason?: string | null;
  /** Hợp đồng đang sửa (đợt C): backend cộng voucher đã tiêu cho đơn vào trần 30%. */
  hopDongId?: string | null;
}): PreviewGiaInput | null {
  if (!args.branchId || args.lines.length === 0) return null;

  /* Giảm tay chưa nhập đủ số tiền và lý do thì KHÔNG hỏi giá: backend sẽ trả 400/422 và người
     dùng nhận một lỗi đỏ ngay khi vừa bật ô giảm tay, trước cả khi kịp gõ. Đợt C: giảm tay đi
     được cùng KM, nên kiểm theo dữ liệu chứ không chỉ theo `discountSource`. */
  if (args.discountSource === 'manual' && !args.manualAmount) return null;
  if (args.manualAmount && !args.manualReason?.trim()) return null;
  const promotionIds = args.promotionIds && args.promotionIds.length > 0
    ? args.promotionIds
    : args.promotionId ? [args.promotionId] : [];
  if (args.discountSource === 'program' && promotionIds.length === 0) return null;

  return {
    branchId: args.branchId,
    contractType: args.contractType ?? 'new',
    lines: args.lines,
    discountSource: args.discountSource,
    promotionId: promotionIds[0],
    promotionIds: promotionIds.length > 0 ? promotionIds : undefined,
    manualAmount: args.manualAmount ?? undefined,
    manualReason: args.manualReason ?? undefined,
    hopDongId: args.hopDongId ?? undefined,
  };
}
