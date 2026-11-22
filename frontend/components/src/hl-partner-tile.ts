import { LitElement, html, css, nothing } from 'lit';
import { customElement, property, state } from 'lit/decorators.js';
import { baseStyles, emit } from './shared.js';
import type { ConnectionData, ProviderData } from './types.js';

const ICONS: Record<string, string> = { FITBIT_SIM: '⌚', GARMIN_SIM: '🧭', STRAVA_SIM: '🚴' };
const METRIC_LABEL: Record<string, string> = {
  STEPS: 'Steps', ACTIVE_MINUTES: 'Active minutes', WORKOUT_MINUTES: 'Workout minutes',
  DISTANCE_KM: 'Distance (km)', SLEEP_HOURS: 'Sleep (h)'
};
const METRIC_DEFAULT: Record<string, number> = {
  STEPS: 8000, ACTIVE_MINUTES: 35, WORKOUT_MINUTES: 40, DISTANCE_KM: 5, SLEEP_HOURS: 7.5
};

/**
 * Partner / wearable connection tile.
 *
 * @fires hl-connect     - `{ provider }` when not connected and the user clicks Connect.
 * @fires hl-disconnect  - `{ connectionId, provider }`
 * @fires hl-configure   - `{ connectionId, provider }` to edit metric→activity mappings.
 * @fires hl-test-event  - `{ connectionId, metric, value }` to simulate a device sync.
 */
@customElement('hl-partner-tile')
export class HlPartnerTile extends LitElement {
  static styles = [
    baseStyles,
    css`
      .icon { font-size: 1.8rem; line-height: 1; }
      ul { margin: 8px 0 0; padding-left: 18px; font-size: 0.88rem; }
      .sim { margin-top: 12px; padding-top: 12px; border-top: 1px dashed var(--_border); }
      select, input { font: inherit; font-size: 0.85rem; padding: 5px 8px; border: 1px solid var(--_border); border-radius: 8px; }
      input { width: 90px; }
      .actions { margin-top: 12px; }
    `
  ];

  @property({ attribute: false }) provider?: ProviderData;
  @property({ attribute: false }) connection?: ConnectionData | null;
  @property({ type: Boolean, reflect: true }) busy = false;

  @state() private metric = '';
  @state() private value = '';

  private get mappedMetrics(): string[] {
    return this.connection?.mappings.map((m) => m.metric) ?? [];
  }

  private sendTest() {
    const c = this.connection;
    const metric = this.metric || this.mappedMetrics[0] || this.provider?.metrics[0] || 'STEPS';
    const value = Number(this.value || METRIC_DEFAULT[metric] || 1);
    if (c && !this.busy) emit(this, 'hl-test-event', { connectionId: c.id, metric, value });
  }

  render() {
    const p = this.provider;
    if (!p) return nothing;
    const c = this.connection;
    const ids = c ? { connectionId: c.id, provider: p.id } : null;
    const metric = this.metric || this.mappedMetrics[0] || p.metrics[0];
    return html`<div class="card" part="card">
      <div class="row between">
        <div class="row"><span class="icon" aria-hidden="true">${ICONS[p.id] ?? '🔌'}</span>
          <div><h3>${p.name}</h3><div class="muted">${p.metrics.map((m) => METRIC_LABEL[m] ?? m).join(' · ')}</div></div>
        </div>
        ${c ? html`<span class="pill ${c.status === 'ACTIVE' ? 'ok' : 'warn'}">${c.status.toLowerCase()}</span>` : nothing}
      </div>
      ${c
        ? html`
            ${c.mappings.length
              ? html`<ul>${c.mappings.map((m) => html`<li>${METRIC_LABEL[m.metric] ?? m.metric} → <strong>${m.activityName ?? 'activity'}</strong>
                  ${m.targetValue != null ? html`<span class="muted">(target ${m.targetValue})</span>` : nothing}</li>`)}</ul>`
              : html`<p class="muted">No metrics mapped yet — events will be stored but not applied.</p>`}
            <div class="muted" style="margin-top:6px">Last sync: ${c.lastEventAt ? new Date(c.lastEventAt).toLocaleString() : 'never'}</div>
            <div class="sim row wrap">
              <select aria-label="Metric" .value=${metric} @change=${(e: Event) => (this.metric = (e.target as HTMLSelectElement).value)}>
                ${p.metrics.map((m) => html`<option value=${m} ?selected=${m === metric}>${METRIC_LABEL[m] ?? m}</option>`)}
              </select>
              <input type="number" min="0" step="any" aria-label="Value" placeholder=${String(METRIC_DEFAULT[metric] ?? '')}
                .value=${this.value} @input=${(e: Event) => (this.value = (e.target as HTMLInputElement).value)} />
              <button class="primary" ?disabled=${this.busy} @click=${this.sendTest}>Simulate sync</button>
            </div>
            <div class="row actions">
              <button ?disabled=${this.busy} @click=${() => emit(this, 'hl-configure', ids)}>Edit mappings</button>
              <button class="bad" ?disabled=${this.busy} @click=${() => emit(this, 'hl-disconnect', ids)}>Disconnect</button>
            </div>`
        : html`<div class="row actions">
            <button class="primary" ?disabled=${this.busy} @click=${() => emit(this, 'hl-connect', { provider: p.id })}>Connect</button>
          </div>`}
    </div>`;
  }
}

declare global { interface HTMLElementTagNameMap { 'hl-partner-tile': HlPartnerTile; } }
