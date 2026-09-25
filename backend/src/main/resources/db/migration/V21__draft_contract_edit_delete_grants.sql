-- Sửa báo giá (PUT /api/v1/contracts/{id}) thay TOÀN BỘ dòng của đơn nháp: xoá dòng, người
-- tham gia và nguồn giảm cũ rồi ghi lại qua đúng đường của lệnh tạo.
--
-- crm_app chỉ có SELECT/INSERT/UPDATE trên mọi bảng (SECTION B, V6, V8, V17), nên lệnh DELETE
-- đó bị từ chối trên mọi database chạy bằng vai trò runtime. Cấp DELETE cho đúng ba bảng này,
-- không hơn. Policy tenant_isolation của cả ba là FOR ALL, nên DELETE vẫn bị giới hạn trong
-- tenant hiện tại.
--
-- Chỉ ứng dụng quyết định KHI NÀO được xoá (hợp đồng ở draft, chưa có phiếu thu). Khoá ngoại
-- từ payment_allocations / memberships / credit_note_items vào order_items là lưới chặn thứ
-- hai: dòng đã có tiền hay đã cấp gói không xoá được ở tầng DB.
GRANT DELETE ON public.order_item_participants TO crm_app;
GRANT DELETE ON public.order_items TO crm_app;
GRANT DELETE ON public.contract_discounts TO crm_app;
