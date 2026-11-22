<script lang="ts">
  import { goto } from '$app/navigation';
  import { auth } from '$lib/state/auth.svelte';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { pct, shortDate, timeAgo } from '$lib/util';
  import type { ActivitySummaryData } from '@habitloop/components';

  // Live updates: while the dashboard is open, watch for wearable/partner events and
  // refresh as soon as one is applied. Cleanup runs when we navigate away.
  $effect(() => dashboard.watchDeviceEvents());

  const totals = $derived(dashboard.summary?.totals);

  // Merge analytics rows with activity metadata the read model doesn't carry.
  const cards = $derived<ActivitySummaryData[]>(
    (dashboard.summary?.activities ?? [])
      .filter((a) => a.active)
      .map((a) => ({
        ...a,
        category: dashboard.categories[a.activityId] ?? null,
        challengeName: a.challengeId ? (dashboard.challengeNames[a.challengeId] ?? null) : null
      }))
      .sort((a, b) => rank(a.todayStatus) - rank(b.todayStatus))
  );
  function rank(s: string) {
    return ['PENDING', 'PARTIAL', 'MISSED', 'DONE', 'NOT_SCHEDULED'].indexOf(s);
  }

  const trend = $derived(dashboard.summary?.trend ?? []);
  const labels = $derived(trend.map((t) => shortDate(t.date)));
  const trendSets = $derived([
    { label: 'Done', data: trend.map((t) => t.done), color: '#16a34a' },
    { label: 'Partial', data: trend.map((t) => t.partial), color: '#f59e0b' },
    { label: 'Missed', data: trend.map((t) => t.missed), color: '#ef4444' }
  ]);
  const rateSet = $derived([{ label: 'Completion', data: trend.map((t) => t.completionRate), color: '#6366f1' }]);

  const recentDevice = $derived(dashboard.deviceEvents.slice(0, 4));

  // Re-render the "x ago" label every 30s
  let now = $state(Date.now());
  $effect(() => {
    const h = setInterval(() => (now = Date.now()), 30_000);
    return () => clearInterval(h);
  });
</script>

<svelte:head><title>Dashboard · HabitLoop</title></svelte:head>

<div class="page-head">
  <div>
    <h1>Hi {auth.user?.displayName?.split(' ')[0]} 👋</h1>
    <p class="muted">Here's how your loops are going.</p>
  </div>
  <div class="row">
    <span class="small muted" title="Analytics is an eventually consistent read model">
      <span class="sync-dot" class:busy={dashboard.syncing}></span>{#if dashboard.syncing}Syncing…{:else if dashboard.lastUpdated}Updated {timeAgo(dashboard.lastUpdated.toISOString(), now)}{/if}
    </span>
    <button class="btn ghost" onclick={() => dashboard.load(true)} disabled={dashboard.syncing}>Refresh</button>
    <a class="btn primary" href="/activities?new=1">+ New habit</a>
  </div>
</div>

{#if dashboard.error}<p class="alert error">{dashboard.error}</p>{/if}

{#if dashboard.loading && !dashboard.summary}
  <p class="muted">Loading your dashboard…</p>
{:else if totals}
  <section class="grid cols-4">
    <div class="card stat"><span>Done today</span><b>{totals.doneToday}/{totals.scheduledToday}</b></div>
    <div class="card stat"><span>Active habits</span><b>{totals.activeActivities}</b></div>
    <div class="card stat"><span>Best streak</span><b>🔥 {totals.bestCurrentStreak}</b></div>
    <div class="card stat"><span>14-day completion</span><b>{pct(totals.avgCompletionRate)}</b></div>
  </section>

  <h2>Today</h2>
  {#if cards.length === 0}
    <div class="card empty">
      <p>No habits yet. Start with something small.</p>
      <a class="btn primary" href="/activities?new=1">Create your first habit</a>
    </div>
  {:else}
    <section class="grid cols-3">
      {#each cards as a (a.activityId)}
        <hl-activity-summary
          activity={a}
          busy={!!dashboard.busyIds[a.activityId]}
          onhl-log={(e) => dashboard.log(e.detail.activityId, e.detail.status)}
          onhl-open={(e) => goto(`/activities/${e.detail.activityId}`)}
        ></hl-activity-summary>
      {/each}
    </section>
  {/if}

  <section class="grid cols-2" style="margin-top: 1.5rem">
    <hl-chart-widget type="bar" stacked heading="Last 14 days" subtitle="Logged outcomes per day" {labels} datasets={trendSets}></hl-chart-widget>
    <hl-chart-widget type="line" percent heading="Completion rate" subtitle="Done ÷ scheduled" {labels} datasets={rateSet}></hl-chart-widget>
  </section>

  <section class="grid cols-2" style="margin-top: 1.5rem">
    <div class="card">
      <div class="row between"><h3>My challenges</h3><a href="/challenges">Browse</a></div>
      {#if dashboard.challenges.length === 0}
        <p class="muted small">You haven't joined a challenge yet.</p>
      {:else}
        <ul class="list">
          {#each dashboard.challenges as c (c.id)}
            <li>
              <a href="/challenges/{c.id}">{c.name}</a>
              <span class="pill muted">{c.participantCount} members</span>
              <span class="small muted">ends {c.endDate}</span>
            </li>
          {/each}
        </ul>
      {/if}
    </div>
    <div class="card">
      <div class="row between"><h3>Device sync</h3><a href="/integrations">Manage</a></div>
      {#if recentDevice.length === 0}
        <p class="muted small">No wearable events yet. Connect a device to auto-log habits.</p>
      {:else}
        <ul class="list">
          {#each recentDevice as e (e.id)}
            <li>
              <span class="pill {e.status === 'APPLIED' ? 'ok' : e.status === 'REJECTED' ? 'bad' : 'warn'}">{e.status}</span>
              <span>{e.provider.replace('_SIM', '')} · {e.value} {e.metric.toLowerCase().replace('_', ' ')}</span>
              <span class="small muted">{timeAgo(e.receivedAt, now)}</span>
            </li>
          {/each}
        </ul>
      {/if}
    </div>
  </section>
{/if}

<style>
  .list { list-style: none; padding: 0; margin: 0.5rem 0 0; display: grid; gap: 0.6rem; }
  .list li { display: flex; gap: 0.6rem; align-items: center; flex-wrap: wrap; }
  h2 { margin: 1.75rem 0 0.75rem; }
  h3 { margin: 0; }
</style>
