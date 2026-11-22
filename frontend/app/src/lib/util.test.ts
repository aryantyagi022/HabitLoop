import { describe, expect, it } from 'vitest';
import { dayLabel, hhmm, pct, timeAgo } from './util';
import { pollUntil } from './state/poll';

describe('util', () => {
  it('formats', () => {
    expect(pct(0.456)).toBe('46%');
    expect(hhmm('07:00:00')).toBe('07:00');
    expect(dayLabel('MONDAY')).toBe('Mon');
    const now = Date.parse('2026-01-01T12:00:00Z');
    expect(timeAgo('2026-01-01T11:58:00Z', now)).toBe('2m ago');
    expect(timeAgo(null)).toBe('never');
  });

  it('pollUntil stops once the condition holds', async () => {
    let n = 0;
    const v = await pollUntil(async () => ++n, (x) => x >= 3, { interval: 1, attempts: 10 });
    expect(v).toBe(3);
  });

  it('pollUntil gives up after attempts', async () => {
    let n = 0;
    const v = await pollUntil(async () => ++n, () => false, { interval: 1, attempts: 4 });
    expect(v).toBe(4);
  });
});
