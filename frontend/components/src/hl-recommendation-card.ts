import { LitElement, html, css, nothing } from 'lit';
import { customElement, property, state } from 'lit/decorators.js';
import { baseStyles, emit, formatDays, hhmm, pct } from './shared.js';
import type { RecommendationData, ScheduleSnapshot } from './types.js';

const TYPE_LABEL: Record<string, string> = { TIME_SHIFT: '⏰ Timing', FREQUENCY_ADJUST: '📅 Frequency' };

/**
 * Explainable recommendation: shows current vs suggested schedule side by side,
 * the rationale, a confidence meter and the raw evidence behind it.
 *
 * @fires hl-accept  - `{ recommendationId, activityId }`
 * @fires hl-dismiss - `{ recommendationId, activityId }`
 */
@customElement('hl-recommendation-card')
export class HlRecommendationCard extends LitElement {
  static styles = [
    baseStyles,
    css`
      p { margin: 8px 0; font-size: 0.9rem; line-height: 1.45; }
      .diff { display: grid; grid-template-columns: 1fr auto 1fr; gap: 8px; align-items: stretch; margin: 12px 0; }
      .box { border: 1px solid var(--_border); border-radius: 10px; padding: 8px 10px; }
      .box.new { border-color: var(--_accent); background: var(--_accent-soft); }
      .box .k { font-size: 0.7rem; text-transform: uppercase; letter-spacing: 0.05em; color: var(--_muted); }
      .box .v { font-weight: 650; }
      .changed { color: var(--_accent); }
      .arrow { align-self: center; font-size: 1.2rem; color: var(--_muted); }
      .meter { height: 6px; border-radius: 3px; background: var(--_border); overflow: hidden; flex: 1; }
      .meter > span { display: block; height: 100%; background: var(--_accent); }
      details { margin-top: 8px; font-size: 0.82rem; }
      dl { display: grid; grid-template-columns: auto 1fr; gap: 2px 12px; margin: 6px 0 0; }
      dt { color: var(--_muted); }
      dd { margin: 0; font-variant-numeric: tabular-nums; }
      .actions { margin-top: 12px; }
    `
  ];

  @property({ attribute: false }) recommendation?: RecommendationData;
  @property({ type: Boolean, reflect: true }) busy = false;
  @state() private open = false;

  private snapshot(s: ScheduleSnapshot, other: ScheduleSnapshot, isNew: boolean) {
    const days = formatDays(s.daysOfWeek), otherDays = formatDays(other.daysOfWeek);
    const time = hhmm(s.preferredTime), otherTime = hhmm(other.preferredTime);
    const mark = (changed: boolean) => (isNew && changed ? 'v changed' : 'v');
    return html`<div class="box ${isNew ? 'new' : ''}">
      <div class="k">${isNew ? 'Suggested' : 'Current'}</div>
      <div class=${mark(time !== otherTime)}>${time}</div>
      <div class=${mark(days !== otherDays)} style="font-size:.85rem">${days}</div>
    </div>`;
  }

  private static humanize(key: string) {
    return key.replace(/([A-Z])/g, ' $1').replace(/^./, (c) => c.toUpperCase());
  }

  private fmt(v: unknown): string {
    if (Array.isArray(v)) return v.join(', ');
    if (typeof v === 'number') return Number.isInteger(v) ? String(v) : v.toFixed(2);
    if (v && typeof v === 'object') return JSON.stringify(v);
    return String(v);
  }

  render() {
    const r = this.recommendation;
    if (!r) return nothing;
    const ids = { recommendationId: r.id, activityId: r.activityId };
    const pending = r.status === 'PENDING';
    const evidence = Object.entries(r.evidence ?? {});
    return html`<div class="card" part="card">
      <div class="row between wrap">
        <span class="pill">${TYPE_LABEL[r.type] ?? r.type}</span>
        ${pending ? nothing : html`<span class="pill ${r.status === 'ACCEPTED' ? 'ok' : ''}">${r.status.toLowerCase()}</span>`}
      </div>
      <h3 style="margin-top:8px">${r.title}</h3>
      <div class="muted">${r.activityName}</div>
      <div class="diff">
        ${this.snapshot(r.current, r.suggested, false)}<span class="arrow" aria-hidden="true">→</span>${this.snapshot(r.suggested, r.current, true)}
      </div>
      <p>${r.rationale}</p>
      <div class="row"><span class="muted">Confidence</span>
        <div class="meter" role="meter" aria-valuenow=${Math.round(r.confidence * 100)} aria-valuemin="0" aria-valuemax="100">
          <span style="width:${pct(r.confidence)}"></span></div>
        <strong>${pct(r.confidence)}</strong>
      </div>
      ${evidence.length ? html`<details ?open=${this.open} @toggle=${(e: Event) => (this.open = (e.target as HTMLDetailsElement).open)}>
          <summary>Why? Show the evidence</summary>
          <dl>${evidence.map(([k, v]) => html`<dt>${HlRecommendationCard.humanize(k)}</dt><dd>${this.fmt(v)}</dd>`)}</dl>
        </details>` : nothing}
      ${pending ? html`<div class="row actions">
          <button class="primary" ?disabled=${this.busy} @click=${() => emit(this, 'hl-accept', ids)}>Apply to my schedule</button>
          <button ?disabled=${this.busy} @click=${() => emit(this, 'hl-dismiss', ids)}>Not now</button>
        </div>` : nothing}
    </div>`;
  }
}

declare global { interface HTMLElementTagNameMap { 'hl-recommendation-card': HlRecommendationCard; } }
