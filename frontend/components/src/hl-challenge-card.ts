import { LitElement, html, css, nothing } from 'lit';
import { customElement, property } from 'lit/decorators.js';
import { baseStyles, emit } from './shared.js';
import type { ChallengeData } from './types.js';

/**
 * Challenge summary with the action that fits the viewer's relationship to it
 * (join / accept-decline invite / leave / open).
 *
 * @fires hl-join            - `{ challengeId }`
 * @fires hl-leave           - `{ challengeId }`
 * @fires hl-open            - `{ challengeId }`
 * @fires hl-invite-accept   - `{ challengeId, inviteId }`
 * @fires hl-invite-decline  - `{ challengeId, inviteId }`
 */
@customElement('hl-challenge-card')
export class HlChallengeCard extends LitElement {
  static styles = [
    baseStyles,
    css`
      p { margin: 8px 0; font-size: 0.9rem; }
      .progress { height: 6px; border-radius: 3px; background: var(--_border); overflow: hidden; margin: 10px 0 4px; }
      .progress > span { display: block; height: 100%; background: var(--_accent); }
      .actions { margin-top: 12px; }
      .invite { background: var(--_accent-soft); border-radius: 10px; padding: 8px 10px; margin-top: 10px; }
    `
  ];

  @property({ attribute: false }) challenge?: ChallengeData;
  @property({ type: Boolean, reflect: true }) busy = false;

  /** Percentage of the challenge window already elapsed (0..1). */
  static elapsed(start: string, end: string, now = new Date()): number {
    const s = Date.parse(start), e = Date.parse(end) + 86_400_000;
    if (!(e > s)) return 0;
    return Math.min(1, Math.max(0, (now.getTime() - s) / (e - s)));
  }

  render() {
    const c = this.challenge;
    if (!c) return nothing;
    const id = { challengeId: c.id };
    const elapsed = HlChallengeCard.elapsed(c.startDate, c.endDate);
    const invite = c.pendingInviteId && !c.joined;
    return html`<div class="card" part="card">
      <div class="row between">
        <h3>${c.name}</h3>
        <span class="pill ${c.visibility === 'PRIVATE' ? 'warn' : ''}">${c.visibility === 'PRIVATE' ? '🔒 Private' : '🌍 Public'}</span>
      </div>
      ${c.description ? html`<p>${c.description}</p>` : nothing}
      <div class="row wrap muted">
        <span>👥 ${c.participantCount} ${c.participantCount === 1 ? 'member' : 'members'}</span>
        ${c.targetPerWeek ? html`<span>· 🎯 ${c.targetPerWeek}×/week</span>` : nothing}
        ${c.category ? html`<span>· ${c.category.toLowerCase()}</span>` : nothing}
      </div>
      <div class="progress" aria-label="Time elapsed"><span style="width:${Math.round(elapsed * 100)}%"></span></div>
      <div class="muted">${c.startDate} → ${c.endDate}</div>
      ${invite
        ? html`<div class="invite row between wrap"><span>📩 You're invited</span>
            <span class="row">
              <button class="primary" ?disabled=${this.busy}
                @click=${() => emit(this, 'hl-invite-accept', { ...id, inviteId: c.pendingInviteId })}>Accept</button>
              <button ?disabled=${this.busy}
                @click=${() => emit(this, 'hl-invite-decline', { ...id, inviteId: c.pendingInviteId })}>Decline</button>
            </span></div>`
        : html`<div class="row actions">
            ${c.joined
              ? html`<span class="pill ok">${c.myRole === 'OWNER' ? 'Owner' : 'Joined'}</span>
                  <button @click=${() => emit(this, 'hl-open', id)}>Open feed</button>
                  ${c.myRole === 'OWNER' ? nothing
                    : html`<button class="bad" ?disabled=${this.busy} @click=${() => emit(this, 'hl-leave', id)}>Leave</button>`}`
              : c.visibility === 'PUBLIC'
                ? html`<button class="primary" ?disabled=${this.busy} @click=${() => emit(this, 'hl-join', id)}>Join challenge</button>`
                : html`<span class="muted">Invite only</span>`}
          </div>`}
    </div>`;
  }
}

declare global { interface HTMLElementTagNameMap { 'hl-challenge-card': HlChallengeCard; } }
