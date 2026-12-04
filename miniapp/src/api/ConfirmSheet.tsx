// Member confirms a completed PT session; star ratings and the comment are optional.
import { useState } from 'react'
import { Button, Sheet } from '../ui/kit'
import type { ConfirmAttendance } from './client'

const STARS = [1, 2, 3, 4, 5]

function Stars({ label, value, onChange }: { label: string; value: number; onChange: (v: number) => void }) {
  return (
    <div>
      <strong>{label}</strong>
      <div className="stars" role="group" aria-label={label}>
        {STARS.map((n) => (
          <button key={n} type="button" className={`star${n <= value ? ' on' : ''}`} aria-label={`${n} sao`} aria-pressed={n === value}
            onClick={() => onChange(n === value ? 0 : n)}>★</button>
        ))}
      </div>
    </div>
  )
}

export function ConfirmSheet({ open, coachName, onClose, onSubmit }: {
  open: boolean
  coachName: string
  onClose: () => void
  onSubmit: (input: ConfirmAttendance) => Promise<boolean>
}) {
  const [sessionRating, setSessionRating] = useState(0)
  const [coachRating, setCoachRating] = useState(0)
  const [comment, setComment] = useState('')
  const [busy, setBusy] = useState(false)

  const submit = async () => {
    setBusy(true)
    const ok = await onSubmit({
      sessionRating: sessionRating || undefined,
      coachRating: coachRating || undefined,
      comment: comment.trim() || undefined,
    })
    // On success the list reloads and this card moves on; on failure keep what was typed.
    setBusy(false)
    if (ok) onClose()
  }

  return (
    <Sheet open={open} title="Xác nhận đã tập" onClose={onClose}>
      <Stars label="Buổi tập" value={sessionRating} onChange={setSessionRating} />
      <Stars label={`HLV ${coachName}`} value={coachRating} onChange={setCoachRating} />
      <label className="field"><span>Góp ý (không bắt buộc)</span>
        <textarea className="input" rows={3} maxLength={1000} value={comment} onChange={(e) => setComment(e.target.value)} />
      </label>
      <p className="muted small" style={{ marginTop: 8 }}>HLV chỉ thấy điểm trung bình, không thấy góp ý của bạn.</p>
      <div className="actions">
        <Button kind="ghost" onClick={onClose}>Để sau</Button>
        <Button disabled={busy} onClick={() => void submit()}>{busy ? 'Đang gửi…' : 'Tôi đã tập buổi này'}</Button>
      </div>
    </Sheet>
  )
}
