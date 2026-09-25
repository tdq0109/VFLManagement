/* Mở một PDF tải bằng fetch (đi qua refresh 401 của api client) trong tab mới. */

/** Mở cửa sổ NGAY trong lúc bấm rồi mới nạp tệp — mở sau `await` thì trình
    chặn popup coi là tự bật và chặn. */
export async function moPdf(tai: () => Promise<Blob>) {
  const w = window.open('', '_blank');
  try {
    const url = URL.createObjectURL(await tai());
    if (w) w.location.href = url;
    else window.location.assign(url);
    // Cửa sổ đã nạp xong thì không cần giữ blob; một phút là dư.
    setTimeout(() => URL.revokeObjectURL(url), 60_000);
  } catch (e) {
    w?.close();
    throw e;
  }
}

