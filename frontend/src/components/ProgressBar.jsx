import React from 'react'

export default function ProgressBar({ percent = 0 }) {
  if (percent === null || percent === undefined) {
    return (
      <div className="progress indeterminate">
        <div className="progress-track">
          <div className="progress-bar indeterminate-bar" />
        </div>
        <div className="progress-percent">Processing...</div>
      </div>
    )
  }
  const p = Math.max(0, Math.min(100, percent))
  return (
    <div className="progress">
      <div className="progress-track">
        <div className="progress-bar" style={{ width: `${p}%` }} />
      </div>
      <div className="progress-percent">{p}%</div>
    </div>
  )
}
