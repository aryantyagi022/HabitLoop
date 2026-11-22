import type { Day } from './api/types';

export const browserTz = () => Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';

export const TIMEZONES = (() => {
  try {
    return (Intl as any).supportedValuesOf('timeZone') as string[];
  } catch {
    return ['UTC', 'Europe/London', 'America/New_York', 'Asia/Kolkata'];
  }
})();

export const pct = (v: number | null | undefined) => `${Math.round((v ?? 0) * 100)}%`;
export const shortDate = (iso: string) =>
  new Date(iso.length === 10 ? iso + 'T00:00:00' : iso).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
export const dateTime = (iso: string | null | undefined) =>
  iso ? new Date(iso).toLocaleString(undefined, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '—';
export const hhmm = (t: string | null | undefined) => (t ? t.slice(0, 5) : '—');
export const isoDate = (d = new Date()) => {
  const z = new Date(d.getTime() - d.getTimezoneOffset() * 60000);
  return z.toISOString().slice(0, 10);
};
export const addDays = (d: Date, n: number) => new Date(d.getTime() + n * 86400000);
export const dayLabel = (d: Day) => d.slice(0, 3).charAt(0) + d.slice(1, 3).toLowerCase();

export function timeAgo(iso: string | null | undefined, now = Date.now()) {
  if (!iso) return 'never';
  const s = Math.round((now - new Date(iso).getTime()) / 1000);
  if (s < 45) return 'just now';
  if (s < 3600) return `${Math.round(s / 60)}m ago`;
  if (s < 86400) return `${Math.round(s / 3600)}h ago`;
  return `${Math.round(s / 86400)}d ago`;
}
