<script lang="ts">
  import { recommendationApi } from '$lib/api';
  import type { Recommendation } from '$lib/api/types';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { toasts } from '$lib/state/toasts.svelte';
  import { dayLabel, hhmm, pct, timeAgo } from '$lib/util';

  let pending = $state<Recommendation[]>([]);
  let history = $state<Recommendation[]>([]);
  let busy = $state<Record<string, boolean>>({});
  let generating = $state(false);

  async function load() {
    try {
      const all = await recommendationApi.list();
      pending = all.filter((r) => r.status === 'PENDING');
      history = all.filter((r) => r.status !== 'PENDING').sort((a, b) => (b.decidedAt ?? '').localeCompare(a.decidedAt ?? ''));
    } catch (e) {
      toasts.error((e as Error).message);
    }
  }
  $effect(() => {
    load();
  });

  async function generate() {
    generating = true;
    try {
      const r = await recommendationApi.generate();
      toasts.info(`Analysed ${r.activitiesAnalysed} habits · ${r.created} new, ${r.refreshed} refreshed`);
      await load();
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      generating = false;
    }
  }

  /** Accepting calls Recommendation → Activity Service to update the schedule, so the dashboard changes too. */
  async function decide(id: string, accept: boolean) {
    busy[id] = true;
    try {
      const r = accept ? await recommendationApi.accept(id) : await recommendationApi.dismiss(id);
      if (accept) {
        toasts.ok(`Schedule updated for ${r.activityName}`);
        dashboard.refreshAfterChange();
      } else toasts.info('Dismissed');
      await load();
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      delete busy[id];
    }
  }

  const sched = (s: Recommendation['current']) =>
    `${s.frequency === 'DAILY' ? 'Daily' : s.daysOfWeek.map(dayLabel).join(', ')} @ ${hhmm(s.preferredTime)}`;
</script>

<svelte:head><title>Recommendations · HabitLoop</title></svelte:head>

<div class="page-head">
  <div>
    <h1>Recommendations</h1>
    <p class="muted">Timing and frequency suggestions based on when you actually complete your habits.</p>
  </div>
  <button class="btn primary" onclick={generate} disabled={generating}>{generating ? 'Analysing…' : '✨ Refresh suggestions'}</button>
</div>

{#if pending.length === 0}
  <div class="card empty">
    <p>No open suggestions. Keep logging — we need a few check-ins to spot a pattern — then press “Refresh suggestions”.</p>
  </div>
{:else}
  <section class="grid cols-2">
    {#each pending as r (r.id)}
      <hl-recommendation-card
        recommendation={r}
        busy={!!busy[r.id]}
        onhl-accept={(e) => decide(e.detail.recommendationId, true)}
        onhl-dismiss={(e) => decide(e.detail.recommendationId, false)}
      ></hl-recommendation-card>
    {/each}
  </section>
{/if}

{#if history.length}
  <div class="card" style="margin-top: 1.5rem">
    <h3>History</h3>
    <table class="table">
      <thead><tr><th>Habit</th><th>Suggestion</th><th>From → To</th><th>Confidence</th><th>Decision</th></tr></thead>
      <tbody>
        {#each history as r (r.id)}
          <tr>
            <td>{r.activityName}</td>
            <td>{r.title}</td>
            <td class="small">{sched(r.current)} → <b>{sched(r.suggested)}</b></td>
            <td>{pct(r.confidence)}</td>
            <td>
              <span class="pill {r.status === 'ACCEPTED' ? 'ok' : 'muted'}">{r.status.toLowerCase()}</span>
              {#if r.decidedAt}<span class="small muted">{timeAgo(r.decidedAt)}</span>{/if}
            </td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
{/if}
