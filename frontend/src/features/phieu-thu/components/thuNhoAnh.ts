/* Thu nhỏ ảnh bill ở trình duyệt trước khi gửi: cạnh dài ≤ 1600 px, JPEG. Ảnh chụp điện thoại
   (4–8 MB) còn khoảng 200–500 KB — đủ đọc rõ số tiền, mã giao dịch, giờ chuyển, và nằm gọn dưới
   giới hạn 3 MB của backend (AnhBillPhieuThu). */

const CANH_TOI_DA = 1600;
/** Giới hạn của backend là 3 MB sau khi giải base64; chừa khoảng an toàn. */
const BYTE_TOI_DA = 2.5 * 1024 * 1024;

function docAnh(file: File): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      URL.revokeObjectURL(url);
      resolve(img);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('khong-doc-duoc'));
    };
    img.src = url;
  });
}

/** Byte thật của một data URL base64. */
export function kichThuocDataUrl(dataUrl: string): number {
  const phay = dataUrl.indexOf(',');
  const b64 = phay >= 0 ? dataUrl.slice(phay + 1) : dataUrl;
  const dem = b64.endsWith('==') ? 2 : b64.endsWith('=') ? 1 : 0;
  return Math.floor((b64.length * 3) / 4) - dem;
}

/** Ảnh → data URL JPEG đã thu nhỏ. Ném lỗi khi trình duyệt không đọc được ảnh (vd HEIC trên Chrome). */
export async function thuNhoAnh(file: File): Promise<string> {
  const img = await docAnh(file);
  const tiLe = Math.min(1, CANH_TOI_DA / Math.max(img.naturalWidth, img.naturalHeight));
  const w = Math.max(1, Math.round(img.naturalWidth * tiLe));
  const h = Math.max(1, Math.round(img.naturalHeight * tiLe));
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('khong-doc-duoc');
  /* Nền trắng: PNG trong suốt sang JPEG không bị nền đen. */
  ctx.fillStyle = '#fff';
  ctx.fillRect(0, 0, w, h);
  ctx.drawImage(img, 0, 0, w, h);
  for (const chatLuong of [0.85, 0.7, 0.55]) {
    const url = canvas.toDataURL('image/jpeg', chatLuong);
    if (kichThuocDataUrl(url) <= BYTE_TOI_DA) return url;
  }
  throw new Error('qua-lon');
}
