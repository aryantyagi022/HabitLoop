import { activityApi, analyticsApi, challengeApi, integrationApi } from '$lib/api';
import type { Challenge, LogStatus, PartnerEvent, Summary, TodayItem } from '$lib/api/types';
import { pollUntil } from './poll';
import { toasts } from './toasts.svelte';

/**
 * Dashboard state shared by every page: anything that changes activity data
 * (manual log, accepted recommendation, wearable event) calls `refreshAfterChange()`
 * and every mounted view re-renders from these runes.
 *
 * Analytics is a read model fed by events (outbox → EventBridge → SQS), so right after
 * a write it may still be stale. We patch the UI optimistically, then poll analytics
 * until it reflects the change.
 */
class DashboardState {
  summary = $state<Summary | null>(null);
  today = $state<TodayItem[]>([]);
  challenges = $state<Challenge[]>([]);
  loading = $state(false);
  syncing = $state(false);
  error = $state<string | null>(null);
  lastUpdated = $state<Date | null>(null);
  busyIds = $state<Record<string, boolean>>({});

  challengeNames = $derived(Object.fromEntries(this.challenges.map((c) => [c.id, c.name])));
  categories = $derived(Object.fromEntries(this.today.map((t) => [t.activity.id, t.activity.category])));
  pendingToday = $derived(this.summary?.activities.filter((a) => a.todayStatus === 'PENDING').length ?? 0);

  async load(silent = false) {
    if (!silent) this.loading = true;
    this.error = null;
    try {
      const [summary, today, challenges] = await Promise.all([
        analyticsApi.summary(14),
        activityApi.today(),
        challengeApi.list('joined')
      ]);
      this.summary = summary;
      this.today = today;
      this.challenges = challenges;
      this.lastUpdated = new Date();
    } catch (e) {
      this.error = (e as Error).message;
    } finally {
      this.loading = false;
    }
  }

  /** Re-fetch until analytics reflects `expect` (or a few seconds pass). */
  async refreshAfterChange(expect?: (s: Summary) => boolean) {
    this.syncing = true;
    try {
      const summary = await pollUntil(() => analyticsApi.summary(14), expect ?? (() => true), {
        interval: 700,
        attempts: expect ? 8 : 1
      });
      this.summary = summary;
      this.today = await activityApi.today();
      this.lastUpdated = new Date();
    } catch (e) {
      this.error = (e as Error).message;
    } finally {
      this.syncing = false;
    }
  }

  async log(activityId: string, status: LogStatus) {
    const row = this.summary?.activities.find((a) => a.activityId === activityId);
    const previous = row?.todayStatus;
    this.busyIds[activityId] = true;
    if (row) row.todayStatus = status; // optimistic
    try {
      await activityApi.log(activityId, { status });
      toasts.ok(`Logged ${row?.name ?? 'activity'} as ${status.toLowerCase()}`);
      await this.refreshAfterChange((s) => s.activities.find((a) => a.activityId === activityId)?.todayStatus === status);
    } catch (e) {
      if (row && previous) row.todayStatus = previous;
      toasts.error((e as Error).message);
    } finally {
      delete this.busyIds[activityId];
    }
  }

  /** Last few partner events the dashboard has seen; newest first. */
  deviceEvents = $state<PartnerEvent[]>([]);
  #seenEvents = new Set<string>();
  #primed = false;

  /**
   * Watch the integration pipeline (webhook → EventBridge → Lambda → activity log).
   * When a new APPLIED event shows up the dashboard refreshes itself, so a wearable
   * sync appears without the user doing anything. Returns a stop function.
   */
  watchDeviceEvents(intervalMs = 5000) {
    const tick = async () => {
      try {
        const events = await integrationApi.events(10);
        const fresh = events.filter((e) => !this.#seenEvents.has(e.id + e.status));
        events.forEach((e) => this.#seenEvents.add(e.id + e.status));
        this.deviceEvents = events;
        const applied = fresh.filter((e) => e.status === 'APPLIED');
        if (this.#primed && applied.length) {
          const e = applied[0];
          toasts.info(`${e.provider.replace('_SIM', '')} synced ${e.value} ${e.metric.toLowerCase().replace('_', ' ')}`);
          const find = (s: Summary | null) => s?.activities.find((a) => a.activityId === e.activityId);
          const before = find(this.summary);
          const changed = (s: Summary) => {
            const now = find(s);
            return !!now && (now.totalLogs !== before?.totalLogs || now.todayStatus !== before?.todayStatus);
          };
          await this.refreshAfterChange(before ? changed : undefined);
        }
        this.#primed = true;
      } catch {
        /* the dashboard still works without the integration service */
      }
    };
    tick();
    const handle = setInterval(tick, intervalMs);
    return () => clearInterval(handle);
  }

  reset() {
    this.#seenEvents.clear();
    this.#primed = false;
    this.deviceEvents = [];
    this.summary = null;
    this.today = [];
    this.challenges = [];
    this.lastUpdated = null;
  }
}

export const dashboard = new DashboardState();
