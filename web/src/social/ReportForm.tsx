import { useId, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useApiClient } from '../entries/context'
import { errorMessage } from '../errors'
import { useOnline } from '../useOnline'
import { report, type ReportReason, type ReportTarget } from './moderation'

const CONDUCT: ReportReason[] = ['spam', 'abuse', 'spoiler', 'other']
const COMMENT_MAX = 1000

/**
 * SOC-8: report an account, an entry, a recommendation, or wrong information on a work
 * (OEU-10, the only reason then). Opens in place under its button.
 */
export function ReportButton({
  target,
  label,
  wrongInfo = false,
}: {
  target: ReportTarget
  label: string
  /** OEU-10: the information of a work, with `wrong_info` as the only reason. */
  wrongInfo?: boolean
}) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const [sent, setSent] = useState(false)
  if (sent) {
    return (
      <p className="hint" role="status">
        {t('social.report.sent')}
      </p>
    )
  }
  return (
    <div className="report">
      {!open && (
        <button type="button" className="link" onClick={() => setOpen(true)}>
          {label}
        </button>
      )}
      {open && (
        <ReportForm
          target={target}
          title={label}
          reasons={wrongInfo ? ['wrong_info'] : CONDUCT}
          onCancel={() => setOpen(false)}
          onSent={() => setSent(true)}
        />
      )}
    </div>
  )
}

function ReportForm({
  target,
  title,
  reasons,
  onCancel,
  onSent,
}: {
  target: ReportTarget
  title: string
  reasons: ReportReason[]
  onCancel: () => void
  onSent: () => void
}) {
  const { t } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const titleId = useId()
  const commentId = useId()
  const [reason, setReason] = useState<ReportReason | null>(
    reasons.length === 1 ? (reasons[0] ?? null) : null,
  )
  const [comment, setComment] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const single = reasons.length === 1

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!reason) return
    setBusy(true)
    setError(null)
    try {
      await report(client, target, reason, comment.trim())
      onSent()
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  return (
    <form
      className="report-form"
      aria-labelledby={titleId}
      onSubmit={(event) => void submit(event)}
    >
      <h3 id={titleId}>{title}</h3>
      {!single && (
        <fieldset>
          <legend>{t('social.report.reason')}</legend>
          {reasons.map((value) => (
            <label key={value} className="choice">
              <input
                type="radio"
                name="reason"
                value={value}
                checked={reason === value}
                onChange={() => setReason(value)}
              />
              {t(`social.report.reasons.${value}`)}
            </label>
          ))}
        </fieldset>
      )}
      <div className="field">
        <label htmlFor={commentId}>
          {single ? t('social.report.whatIsWrong') : t('social.report.comment')}
        </label>
        <textarea
          id={commentId}
          value={comment}
          maxLength={COMMENT_MAX}
          rows={3}
          required={single}
          onChange={(event) => setComment(event.target.value)}
        />
      </div>
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
      <div className="inline">
        <button type="submit" disabled={busy || !online || !reason || (single && !comment.trim())}>
          {t('social.report.send')}
        </button>
        <button type="button" className="link" onClick={onCancel}>
          {t('common.cancel')}
        </button>
      </div>
    </form>
  )
}
