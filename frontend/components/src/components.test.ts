import { describe, it, expect, beforeEach } from 'vitest';
import './hl-activity-summary.js';
import './hl-challenge-card.js';
import './hl-recommendation-card.js';
import { HlChallengeCard } from './hl-challenge-card.js';
import { formatDays } from './shared.js';
import type { ActivitySummaryData, ChallengeData, RecommendationData } from './types.js';

async function mount<T extends HTMLElement>(tag: string, props: Record<string, unknown>): Promise<T> {
  const el = document.createElement(tag) as any;
  Object.assign(el, props);
  document.body.appendChild(el);
  await el.updateComplete;
  return el as T;
}
const buttons = (el: HTMLElement) => [...el.shadowRoot!.querySelectorAll('button')];

const activity: ActivitySummaryData = {
  activityId: 'a1', name: 'Morning run', frequency: 'WEEKLY', daysOfWeek: ['MONDAY', 'FRIDAY'],
  preferredTime: '07:00:00', currentStreak: 3, completionRate: 0.66, todayStatus: 'PENDING'
};

beforeEach(() => { document.body.innerHTML = ''; });

describe('hl-activity-summary', () => {
  it('renders schedule and emits hl-log with the chosen status', async () => {
    const el = await mount<HTMLElement>('hl-activity-summary', { activity });
    expect(el.shadowRoot!.textContent).toContain('Mon · Fri · 07:00');
    let detail: any;
    el.addEventListener('hl-log', (e) => (detail = (e as CustomEvent).detail));
    buttons(el).find((b) => b.textContent!.includes('Done'))!.click();
    expect(detail).toEqual({ activityId: 'a1', status: 'DONE' });
  });

  it('hides check-in on rest days', async () => {
    const el = await mount<HTMLElement>('hl-activity-summary', { activity: { ...activity, todayStatus: 'NOT_SCHEDULED' } });
    expect(buttons(el).some((b) => b.textContent!.includes('Done'))).toBe(false);
  });
});

describe('hl-challenge-card', () => {
  const base: ChallengeData = {
    id: 'c1', name: '30-Day Move More', visibility: 'PUBLIC', startDate: '2026-01-01', endDate: '2026-01-30',
    participantCount: 2, joined: false
  };

  it('offers Join for public challenges', async () => {
    const el = await mount<HTMLElement>('hl-challenge-card', { challenge: base });
    let fired = '';
    el.addEventListener('hl-join', (e) => (fired = (e as CustomEvent).detail.challengeId));
    buttons(el).find((b) => b.textContent!.includes('Join'))!.click();
    expect(fired).toBe('c1');
  });

  it('shows accept/decline for pending invites', async () => {
    const el = await mount<HTMLElement>('hl-challenge-card', { challenge: { ...base, visibility: 'PRIVATE', pendingInviteId: 'i1' } });
    let detail: any;
    el.addEventListener('hl-invite-accept', (e) => (detail = (e as CustomEvent).detail));
    buttons(el).find((b) => b.textContent === 'Accept')!.click();
    expect(detail).toEqual({ challengeId: 'c1', inviteId: 'i1' });
  });

  it('computes elapsed fraction', () => {
    expect(HlChallengeCard.elapsed('2026-01-01', '2026-01-10', new Date('2026-01-06T00:00:00Z'))).toBeCloseTo(0.5, 1);
  });
});

describe('hl-recommendation-card', () => {
  const reco: RecommendationData = {
    id: 'r1', activityId: 'a1', activityName: 'Drink water', type: 'TIME_SHIFT', status: 'PENDING',
    title: 'Move to 20:00', rationale: 'You do it at night', confidence: 0.9,
    current: { frequency: 'DAILY', daysOfWeek: [], preferredTime: '09:00' },
    suggested: { frequency: 'DAILY', daysOfWeek: [], preferredTime: '20:00' },
    evidence: { bestHour: 20 }
  };

  it('shows current vs suggested and emits accept', async () => {
    const el = await mount<HTMLElement>('hl-recommendation-card', { recommendation: reco });
    const text = el.shadowRoot!.textContent!;
    expect(text).toContain('09:00');
    expect(text).toContain('20:00');
    expect(text).toContain('90%');
    let detail: any;
    el.addEventListener('hl-accept', (e) => (detail = (e as CustomEvent).detail));
    buttons(el)[0].click();
    expect(detail).toEqual({ recommendationId: 'r1', activityId: 'a1' });
  });

  it('hides actions once decided', async () => {
    const el = await mount<HTMLElement>('hl-recommendation-card', { recommendation: { ...reco, status: 'ACCEPTED' } });
    expect(buttons(el)).toHaveLength(0);
  });
});

describe('formatDays', () => {
  it('collapses full week', () => expect(formatDays([])).toBe('Every day'));
  it('accepts CSV', () => expect(formatDays('MONDAY,TUESDAY')).toBe('Mon · Tue'));
});
