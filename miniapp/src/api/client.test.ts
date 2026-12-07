import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, cauBaoLoi, ngayIso, taoApi } from './client'

afterEach(() => vi.unstubAllGlobals())

const traVe = (status: number, body: unknown) => {
  const f = vi.fn().mockResolvedValue(new Response(JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', f)
  return f
}

describe('client API', () => {
  it('gửi token, đặt lịch bằng POST kèm JSON', async () => {
    const f = traVe(200, { id: '7' })
    await taoApi('tk').datLich({ goiId: '2', hlvId: '4', batDau: '2026-12-02T00:00:00.000Z', thoiLuongPhut: 60 })
    const [url, init] = f.mock.calls[0]
    expect(url).toBe('/api/v1/ung-dung/pt')
    expect(init.method).toBe('POST')
    expect(init.headers.Authorization).toBe('Bearer tk')
    expect(JSON.parse(init.body)).toMatchObject({ goiId: '2', hlvId: '4' })
  })

  it('lỗi máy chủ giữ nguyên câu báo và mã', async () => {
    traVe(409, { title: 'HLV đã có lịch.' })
    await expect(taoApi('tk').buoiCuaToi()).rejects.toEqual(new ApiError('HLV đã có lịch.', 409))
  })

  it('confirms a session with the ratings given', async () => {
    const f = traVe(200, null)
    await taoApi('tk').confirmAttendance('7', { coachRating: 5 })
    const [url, init] = f.mock.calls[0]
    expect(url).toBe('/api/v1/ung-dung/pt/7/confirm-attendance')
    expect(init.method).toBe('POST')
    expect(JSON.parse(init.body)).toEqual({ coachRating: 5 })
  })

  it('ưu tiên lỗi gắn vào ô', () => {
    expect(cauBaoLoi({ title: 'Chưa hợp lệ', errors: { batDau: ['Hãy chọn ngày khác.'] } }, 409)).toBe('Hãy chọn ngày khác.')
    expect(cauBaoLoi(null, 502)).toBe('Máy chủ báo lỗi 502')
  })

  it('ngày theo giờ máy, không lệch sang hôm trước', () => {
    expect(ngayIso(new Date(2026, 11, 2, 0, 30).getTime())).toBe('2026-12-02')
  })
})
