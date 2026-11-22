import { css } from 'lit';

/**
 * Design tokens. Every value is a CSS custom property with a fallback, so a host
 * page can re-theme all components (e.g. `--hl-accent: hotpink`) without
 * piercing the Shadow DOM.
 */
export const baseStyles = css`
  :host {
    --_accent: var(--hl-accent, #4f46e5);
    --_accent-soft: var(--hl-accent-soft, #eef2ff);
    --_ok: var(--hl-ok, #16a34a);
    --_warn: var(--hl-warn, #d97706);
    --_bad: var(--hl-bad, #dc2626);
    --_text: var(--hl-text, #0f172a);
    --_muted: var(--hl-muted, #64748b);
    --_surface: var(--hl-surface, #ffffff);
    --_border: var(--hl-border, #e2e8f0);
    --_radius: var(--hl-radius, 14px);
    display: block;
    font-family: var(--hl-font, system-ui, -apple-system, 'Segoe UI', sans-serif);
    color: var(--_text);
  }
  .card {
    background: var(--_surface);
    border: 1px solid var(--_border);
    border-radius: var(--_radius);
    padding: 16px;
    box-shadow: 0 1px 2px rgb(15 23 42 / 0.04);
    height: 100%;
    box-sizing: border-box;
  }
  h3 { margin: 0; font-size: 1rem; font-weight: 650; }
  .muted { color: var(--_muted); font-size: 0.85rem; }
  .row { display: flex; align-items: center; gap: 8px; }
  .between { justify-content: space-between; }
  .wrap { flex-wrap: wrap; }
  .pill {
    display: inline-block; padding: 2px 8px; border-radius: 999px;
    font-size: 0.72rem; font-weight: 600; background: var(--_accent-soft); color: var(--_accent);
    text-transform: uppercase; letter-spacing: 0.03em;
  }
  .pill.ok { background: #dcfce7; color: var(--_ok); }
  .pill.warn { background: #fef3c7; color: var(--_warn); }
  .pill.bad { background: #fee2e2; color: var(--_bad); }
  button {
    font: inherit; font-size: 0.85rem; font-weight: 600; cursor: pointer;
    border-radius: 10px; padding: 6px 12px; border: 1px solid var(--_border);
    background: var(--_surface); color: var(--_text);
  }
  button.primary { background: var(--_accent); border-color: var(--_accent); color: #fff; }
  button.ok { border-color: var(--_ok); color: var(--_ok); }
  button.warn { border-color: var(--_warn); color: var(--_warn); }
  button.bad { border-color: var(--_bad); color: var(--_bad); }
  button[aria-pressed='true'].ok { background: var(--_ok); color: #fff; }
  button[aria-pressed='true'].warn { background: var(--_warn); color: #fff; }
  button[aria-pressed='true'].bad { background: var(--_bad); color: #fff; }
  button:disabled { opacity: 0.55; cursor: not-allowed; }
  button:focus-visible { outline: 2px solid var(--_accent); outline-offset: 2px; }
`;

/** Dispatches a bubbling, composed CustomEvent so it crosses shadow boundaries. */
export function emit<T>(el: HTMLElement, name: string, detail: T): boolean {
  return el.dispatchEvent(new CustomEvent<T>(name, { detail, bubbles: true, composed: true, cancelable: true }));
}

export const pct = (v: number | null | undefined) => `${Math.round((v ?? 0) * 100)}%`;

export const DAY_SHORT: Record<string, string> = {
  MONDAY: 'Mon', TUESDAY: 'Tue', WEDNESDAY: 'Wed', THURSDAY: 'Thu',
  FRIDAY: 'Fri', SATURDAY: 'Sat', SUNDAY: 'Sun'
};

export function formatDays(days: string[] | string | null | undefined): string {
  const list = Array.isArray(days) ? days : (days ?? '').split(',').filter(Boolean);
  if (list.length === 0 || list.length === 7) return 'Every day';
  return list.map((d) => DAY_SHORT[d] ?? d).join(' · ');
}

export const hhmm = (t: string | null | undefined) => (t ? t.slice(0, 5) : '—');
