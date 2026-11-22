<script lang="ts">
  import { analyticsApi } from '$lib/api';
  import type { Cohort, Summary, TrendPoint } from '$lib/api/types';
  import { toasts } from '$lib/state/toasts.svelte';
  import { pct, shortDate } from '$lib/util';

  let days = $state(30);
  let trend = $state<TrendPoint[]>([]);
  let summary = $state<Summary | null>(null);
  let cohorts = $state<Cohort[]>([]);

  $effect(() => {
    const d = days;
    Promise.all([analyticsApi.trends(d), analyticsApi.summary(d), analyticsApi.cohorts()])
      .then(([t, s, c]) => ([trend, summary, cohorts] = [t, s, c]))
      .catch((e) => toasts.error(e.message));
  });

  const labels = $derived(trend.map((p) => shortDate(p.date)));
  const totals = $derived(
    trend.reduce((a, p) => ({ done: a.done + p.done, partial: a.partial + p.partial, missed: a.missed + p.missed }), { done: 0, partial: 0, missed: 0 })
  );
  const ranked = $derived([...(summary?.activities ?? [])].sort((a, b) => b.completionRate - a.completionRate));
</script>

<svelte:head><title>Analytics · HabitLoop</title></svelte:head>

<div class="page-head">
  <div>
    <h1>Analytics</h1>
    <p class="muted">Consistency over time. Data comes from DynamoDB projections built by the Analytics Service from activity events.</p>
  </div>
  <div class="tabs" role="tablist">
    {#each [7, 30, 90] as d (d)}
      <button role="tab" class:active={days === d} onclick={() => (days = d)}>{d}d</button>
    {/each}
  </div>
</div>

<section class="grid cols-4">
  <div class="card stat"><span class="muted small">Done</span><b>{totals.done}</b></div>
  <div class="card stat"><span class="muted small">Partial</span><b>{totals.partial}</b></div>
  <div class="card stat"><span class="muted small">Missed</span><b>{totals.missed}</b></div>
  <div class="card stat"><span class="muted small">Avg completion</span><b>{pct(summary?.totals.avgCompletionRate ?? 0)}</b></div>
</section>

<section class="grid cols-2" style="margin-top: 1.5rem">
  <hl-chart-widget
    type="line"
    heading="Completion rate"
    subtitle="Share of scheduled habits done each day"
    {labels}
    percent
    datasets={[{ label: 'Completion', data: trend.map((p) => p.completionRate), color: '#6366f1' }]}
  ></hl-chart-widget>
  <hl-chart-widget
    type="bar"
    heading="Check-ins"
    subtitle="Done / partial / missed per day"
    {labels}
    stacked
    datasets={[
      { label: 'Done', data: trend.map((p) => p.done), color: '#22c55e' },
      { label: 'Partial', data: trend.map((p) => p.partial), color: '#f59e0b' },
      { label: 'Missed', data: trend.map((p) => p.missed), color: '#ef4444' }
    ]}
  ></hl-chart-widget>
</section>

<section class="grid cols-2" style="margin-top: 1.5rem; align-items: start">
  <div class="card">
    <h3>Habits by consistency</h3>
    <table class="table">
      <thead><tr><th>Habit</th><th>Streak</th><th>Best</th><th>Completion</th></tr></thead>
      <tbody>
        {#each ranked as a (a.activityId)}
          <tr>
            <td><a href="/activities/{a.activityId}">{a.name}</a></td>
            <td>🔥 {a.currentStreak}</td>
            <td>{a.longestStreak}</td>
            <td>{pct(a.completionRate)}</td>
          </tr>
        {:else}
          <tr><td colspan="4" class="muted">No habits yet.</td></tr>
        {/each}
      </tbody>
    </table>
  </div>
  <hl-chart-widget
    type="bar"
    heading="Community cohorts"
    subtitle="Completion by the week habits were created (anonymous, tenant-wide)"
    labels={cohorts.map((c) => c.cohort)}
    percent
    datasets={[{ label: 'Completion', data: cohorts.map((c) => c.completionRate), color: '#0ea5e9' }]}
  ></hl-chart-widget>
</section>
