/** Màn Hợp đồng mở sẵn chi tiết một hợp đồng (03/11: liên kết từ bước Chốt đăng ký ở Lead). */
export function hrefHopDong(hopDongId: string): string {
  return `/ban-hang/hop-dong?mo=${encodeURIComponent(hopDongId)}`;
}
