import { useEffect, useRef, type ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import type { PtStatus } from '../lib/types'
import { STATUS_LABEL } from '../lib/rules'
import { DAY, dowShort, fmtDayMonth, fmtTime, sameDay, startOfDay } from '../lib/time'
import type { Slot } from '../lib/rules'
import { useStore } from '../store'
import { IS_PREVIEW } from '../lib/zalo'
import { IS_API } from '../api/client'
import { Icon } from './Icon'

/** Trang: tiêu đề lớn, trong Zalo header gốc lo nút Quay lại, bản xem thử tự vẽ nút Quay lại. */
export function Page({ title, sub, back, right, children }: { title?: string; sub?: string; back?: boolean; right?: ReactNode; children?: ReactNode }) {
  const nav = useNavigate()
  return (
    <div className="page">
      {(title || back) && (
        <div className="page-head">
          {back && (IS_PREVIEW || IS_API) && (
            <button className="icon-btn" onClick={() => nav(-1)} aria-label="Quay lại">
              <Icon name="left" />
            </button>
          )}
          <div className="page-head-text">
            {title && <h1>{title}</h1>}
            {sub && <p className="muted">{sub}</p>}
          </div>
          {right}
        </div>
      )}
      {children}
    </div>
  )
}

export function Section({ title, action, children }: { title: string; action?: ReactNode; children: ReactNode }) {
  return (
    <section className="section">
      <div className="section-head">
        <h2>{title}</h2>
        {action}
      </div>
      {children}
    </section>
  )
}

export function Avatar({ name, tone, src, size = 40 }: { name: string; tone?: string; src?: string; size?: number }) {
  const initials = name.trim().split(/\s+/).slice(-2).map((w) => w[0]).join('').toUpperCase()
  if (src) return <img className="avatar" src={src} alt="" style={{ width: size, height: size }} />
  return (
    <span className="avatar" style={{ width: size, height: size, background: tone ?? '#7A5A28', fontSize: size * 0.36 }}>
      {initials}
    </span>
  )
}

export function Chip({ active, onClick, children, disabled }: { active?: boolean; onClick?: () => void; children: ReactNode; disabled?: boolean }) {
  return (
    <button className={`chip${active ? ' on' : ''}`} onClick={onClick} disabled={disabled} type="button">
      {children}
    </button>
  )
}

export function StatusChip({ status }: { status: PtStatus | 'open' | 'full' | 'cancelled_class' }) {
  const map: Record<string, { label: string; tone: string }> = {
    pending: { label: STATUS_LABEL.pending, tone: 'warn' },
    confirmed: { label: STATUS_LABEL.confirmed, tone: 'good' },
    checked_in: { label: STATUS_LABEL.checked_in, tone: 'gold' },
    completed: { label: STATUS_LABEL.completed, tone: 'mute' },
    no_show: { label: STATUS_LABEL.no_show, tone: 'bad' },
    cancelled: { label: STATUS_LABEL.cancelled, tone: 'mute' },
    open: { label: 'Còn chỗ', tone: 'good' },
    full: { label: 'Hết chỗ', tone: 'bad' },
    cancelled_class: { label: 'Đã huỷ', tone: 'mute' },
  }
  const m = map[status]
  return <span className={`status ${m.tone}`}>{m.label}</span>
}

export function Progress({ value, max, reserved = 0 }: { value: number; max: number; reserved?: number }) {
  const pct = (n: number) => `${Math.min(100, (n / Math.max(1, max)) * 100)}%`
  return (
    <div className="progress" role="progressbar" aria-valuenow={value} aria-valuemax={max}>
      <div className="progress-used" style={{ width: pct(value) }} />
      <div className="progress-res" style={{ left: pct(value), width: pct(reserved) }} />
    </div>
  )
}

export function Empty({ title, hint, action }: { title: string; hint?: string; action?: ReactNode }) {
  return (
    <div className="empty">
      <strong>{title}</strong>
      {hint && <p className="muted">{hint}</p>}
      {action}
    </div>
  )
}

export function Button({ children, onClick, kind = 'primary', disabled, block, type = 'button', small }: {
  children: ReactNode
  onClick?: () => void
  kind?: 'primary' | 'ghost' | 'danger' | 'soft'
  disabled?: boolean
  block?: boolean
  type?: 'button' | 'submit'
  small?: boolean
}) {
  return (
    <button type={type} className={`btn ${kind}${block ? ' block' : ''}${small ? ' small' : ''}`} onClick={onClick} disabled={disabled}>
      {children}
    </button>
  )
}

/** Bảng dưới (bottom sheet), nằm trong khung ứng dụng. */
export function Sheet({ open, title, onClose, children }: { open: boolean; title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (open) ref.current?.focus()
  }, [open])
  if (!open) return null
  return (
    <div className="sheet-wrap" role="dialog" aria-modal="true" aria-label={title}>
      <div className="sheet-dim" onClick={onClose} />
      <div className="sheet" ref={ref} tabIndex={-1}>
        <div className="sheet-grip" />
        <div className="sheet-head">
          <h3>{title}</h3>
          <button className="icon-btn" onClick={onClose} aria-label="Đóng">
            <Icon name="x" size={18} />
          </button>
        </div>
        <div className="sheet-body">{children}</div>
      </div>
    </div>
  )
}

/** Dải ngày cuộn ngang. `marks`: các ngày có việc (chấm nhỏ). */
export function DateStrip({ days, value, onChange, marks }: { days: number[]; value: number; onChange: (d: number) => void; marks?: Set<number> }) {
  const { now } = useStore()
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    ref.current?.querySelector<HTMLElement>('.day.on')?.scrollIntoView({ inline: 'center', block: 'nearest' })
  }, [value])
  return (
    <div className="daystrip" ref={ref} role="tablist">
      {days.map((d) => {
        const on = sameDay(d, value)
        return (
          <button key={d} className={`day${on ? ' on' : ''}`} onClick={() => onChange(d)} role="tab" aria-selected={on} type="button">
            <span>{sameDay(d, now) ? 'Nay' : dowShort(d)}</span>
            <strong>{fmtDayMonth(d).slice(0, 2)}</strong>
            <i className={marks?.has(startOfDay(d)) ? 'dot' : 'dot off'} />
          </button>
        )
      })}
    </div>
  )
}

export const nextDays = (from: number, n: number): number[] => Array.from({ length: n }, (_, i) => startOfDay(from) + i * DAY)

const SLOT_WHY: Record<NonNullable<Slot['reason']>, string> = {
  past: 'Đã qua hoặc quá sát giờ',
  busy: 'HLV đã có lịch',
  blocked: 'HLV không nhận lịch',
  mine: 'Bạn đã có lịch',
}

export function SlotGrid({ slots, value, onChange, emptyText }: { slots: Slot[]; value: number | null; onChange: (s: number) => void; emptyText?: string }) {
  if (slots.length === 0) return <Empty title={emptyText ?? 'HLV không có ca làm ngày này'} hint="Chọn ngày khác trên dải ngày." />
  if (!slots.some((s) => s.free)) return <Empty title="Hết khung trống ngày này" hint="Thử ngày khác hoặc đổi HLV." />
  return (
    <div className="slots">
      {slots.map((s) => (
        <button
          key={s.start}
          type="button"
          className={`slot${value === s.start ? ' on' : ''}`}
          disabled={!s.free}
          title={s.reason ? SLOT_WHY[s.reason] : undefined}
          onClick={() => onChange(s.start)}
        >
          {fmtTime(s.start)}
        </button>
      ))}
    </div>
  )
}

export function Toasts() {
  const { toasts } = useStore()
  return (
    <div className="toasts" aria-live="polite">
      {toasts.map((t) => (
        <div key={t.id} className={`toast ${t.tone}`}>
          <Icon name={t.tone === 'ok' ? 'check' : 'info'} size={16} />
          {t.text}
        </div>
      ))}
    </div>
  )
}

export function Row({ label, value }: { label: string; value: ReactNode }) {
  return (
    <div className="kv">
      <span className="muted">{label}</span>
      <span>{value}</span>
    </div>
  )
}

export function Note({ children, tone = 'info' }: { children: ReactNode; tone?: 'info' | 'warn' }) {
  return (
    <div className={`note ${tone}`}>
      <Icon name="info" size={16} />
      <div>{children}</div>
    </div>
  )
}
