import { LitElement, html, css, svg, nothing } from 'lit';
import { customElement, property } from 'lit/decorators.js';
import { baseStyles, emit, formatDays, hhmm, pct } from './shared.js';
import type { ActivitySummaryData, LogStatus } from './types.js';

export interface LogRequestDetail { activityId: string; status: LogStatus; }

/**
 * Compact habit card: schedule, streak, completion ring and one-tap check-in.
 *
 * @fires hl-log - `{ activityId, status }` when the user taps Done / Partial / Missed.
 * @fires hl-open - `{ activityId }` when the title is clicked.
 */
@customElement('hl-activity-summary')
export class HlActivitySummary extends LitElement {
  static styles = [
    baseStyles,
    css`
      .ring { flex: none; }
      .ring text { font-size: 11px; font-weight: 700; fill: var(--_text); }
      .title { background: none; border: 0; padding: 0; font-size: 1rem; font-weight: 650; text-align: left; }
      .title:hover { color: var(--_accent); }
      .actions { margin-top: 12px; }
      .streak { font-weight: 700; }
    `
  ];

  @property({ attribute: false }) activity?: ActivitySummaryData;
  /** Disables the check-in buttons while a request is in flight. */
  @property({ type: Boolean, reflect: true }) busy = false;
  /** Hide check-in buttons (read-only views). */
  @property({ type: Boolean, attribute: 'readonly' }) readOnly = false;

  private ring(rate: number) {
    const r = 22, c = 2 * Math.PI * r, filled = c * Math.min(Math.max(rate, 0), 1);
    const color = rate >= 0.75 ? 'var(--_ok)' : rate >= 0.5 ? 'var(--_warn)' : 'var(--_bad)';
    return svg`<svg class="ring" width="56" height="56" viewBox="0 0 56 56" role="img" aria-label="Completion ${pct(rate)}">
      <circle cx="28" cy="28" r=${r} fill="none" stroke="var(--_border)" stroke-width="6"></circle>
      <circle cx="28" cy="28" r=${r} fill="none" stroke=${color} stroke-width="6" stroke-linecap="round"
        stroke-dasharray="${filled} ${c}" transform="rotate(-90 28 28)"></circle>
      <text x="28" y="32" text-anchor="middle">${pct(rate)}</text></svg>`;
  }

  private statusPill(status: string) {
    const map: Record<string, [string, string]> = {
      DONE: ['ok', 'Done today'], PARTIAL: ['warn', 'Partial'], MISSED: ['bad', 'Missed'],
      PENDING: ['', 'Due today'], NOT_SCHEDULED: ['', 'Rest day']
    };
    const [cls, label] = map[status] ?? ['', status];
    return html`<span class="pill ${cls}">${label}</span>`;
  }

  private log(status: LogStatus) {
    if (this.activity && !this.busy) emit<LogRequestDetail>(this, 'hl-log', { activityId: this.activity.activityId, status });
  }

  render() {
    const a = this.activity;
    if (!a) return nothing;
    const today = a.todayStatus;
    const btn = (status: LogStatus, cls: string, label: string) => html`<button class=${cls} aria-pressed=${today === status}
      ?disabled=${this.busy} @click=${() => this.log(status)}>${label}</button>`;
    return html`<div class="card" part="card">
      <div class="row between">
        <div>
          <button class="title" @click=${() => emit(this, 'hl-open', { activityId: a.activityId })}>${a.name}</button>
          <div class="muted">${formatDays(a.daysOfWeek)} · ${hhmm(a.preferredTime)}</div>
          <div class="row wrap" style="margin-top:6px">
            ${this.statusPill(today)}
            <span class="muted">🔥 <span class="streak">${a.currentStreak}</span> day streak</span>
            ${a.challengeName ? html`<span class="pill">🏆 ${a.challengeName}</span>` : nothing}
          </div>
        </div>
        ${this.ring(a.completionRate)}
      </div>
      ${this.readOnly || today === 'NOT_SCHEDULED' ? nothing : html`<div class="row actions">
        ${btn('DONE', 'ok', '✓ Done')}${btn('PARTIAL', 'warn', '◐ Partial')}${btn('MISSED', 'bad', '✕ Missed')}
      </div>`}
    </div>`;
  }
}

declare global { interface HTMLElementTagNameMap { 'hl-activity-summary': HlActivitySummary; } }
