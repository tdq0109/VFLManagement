// Lớp đăng nhập Zalo. Trong Zalo: dùng zmp-sdk. Ngoài Zalo (bản xem thử): không gọi gì, giao diện đăng nhập hiện hai tài khoản demo.
import { authorize, getUserInfo, getPhoneNumber } from 'zmp-sdk/apis'

export const IS_PREVIEW: boolean = typeof __PREVIEW__ !== 'undefined' && __PREVIEW__ === true

export interface ZaloProfile {
  name: string
  avatar?: string
  /** Token số điện thoại. Mini App KHÔNG đổi được ra số: máy chủ A One phải đổi bằng secret key của Zalo
   *  (xem docs/API_UNG_DUNG.md). Vì vậy số điện thoại chưa dùng được ở bản dữ liệu mẫu. */
  phoneToken?: string
}

export async function loginWithZalo(): Promise<ZaloProfile> {
  await authorize({ scopes: ['scope.userInfo', 'scope.userPhonenumber'] })
  const { userInfo } = await getUserInfo({})
  let phoneToken: string | undefined
  try {
    const r = (await getPhoneNumber()) as { token?: string }
    phoneToken = r.token
  } catch {
    // Người dùng từ chối chia sẻ số điện thoại: vẫn vào được bằng tên, nhưng chưa ghép được hồ sơ hội viên.
  }
  return { name: userInfo.name, avatar: userInfo.avatar || undefined, phoneToken }
}
