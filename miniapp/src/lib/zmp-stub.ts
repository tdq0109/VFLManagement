// Bản giả của zmp-sdk/apis cho bản xem thử trên trình duyệt (vite.preview.config.ts thay thế qua alias).
const no = (): never => {
  throw new Error('Chỉ chạy được trong Zalo')
}
export const authorize = no
export const getUserInfo = no
export const getPhoneNumber = no
