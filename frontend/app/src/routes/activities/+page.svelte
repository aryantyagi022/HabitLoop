<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { activityApi, type ActivityInput } from '$lib/api';
  import type { Activity } from '$lib/api/types';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { toasts } from '$lib/state/toasts.svelte';
  import { hhmm, pct } from '$lib/util';
  import ActivityForm from '$lib/components/ActivityForm.svelte';

  let activities = $state<Activity[]>([]);
  let loading = $state(true);
  let showForm = $state(page.url.searchParams.has('new'));

  const stats = $derived(Object.fromEntries((dashboard.summary?.activities ?? []).map((a) => [a.activityId, a])));

  async function load() {
    loading = true;
    try {
      activities = await activityApi.list();
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      loading = false;
    }
  }
  $effect(() => {
    load();
  });

  async function create(input: ActivityInput) {
    const a = await activityApi.create(input);
    toasts.ok(`“${a.name}” created`);
    showForm = false;
    activities = [...activities, a];
    // Activity service publishes ActivityCreated → analytics builds its row asynchronously.
    dashboard.refreshAfterChange((s) => s.activities.some((x) => x.activityId === a.id));
    goto('/activities', { replaceState: true });
  }

  const schedule = (a: Activity) =>
    a.frequency === 'DAILY' ? 'Every day' : a.daysOfWeek.map((d) => d.slice(0, 3).toLowerCase()).join(', ');
</script>

<svelte:head><title>Activities · HabitLoop</title></svelte:head>

<div class="page-head">
  <div>
    <h1>Habits</h1>
    <p class="muted">Set up what you want to do, and when.</p>
  </div>
  {#if !showForm}<button class="btn primary" onclick={() => (showForm = true)}>+ New habit</button>{/if}
</div>

{#if showForm}
  <div class="card" style="margin-bottom: 1.5rem">
    <h2>New habit</h2>
    <ActivityForm challenges={dashboard.challenges} submitLabel="Create habit" onsubmit={create} oncancel={() => (showForm = false)} />
  </div>
{/if}

{#if loading}
  <p class="muted">Loading…</p>
{:else if activities.length === 0}
  <div class="card empty"><p>No habits yet.</p></div>
{:else}
  <div class="card" style="padding: 0; overflow-x: auto">
    <table class="table">
      <thead>
        <tr><th>Habit</th><th>Schedule</th><th>Time</th><th>Target</th><th>Streak</th><th>Completion</th><th>Today</th></tr>
      </thead>
      <tbody>
        {#each activities as a (a.id)}
          {@const s = stats[a.id]}
          <tr>
            <td><a href="/activities/{a.id}"><b>{a.name}</b></a><br /><span class="small muted">{a.category?.toLowerCase() ?? ''}</span></td>
            <td>{schedule(a)}</td>
            <td>{hhmm(a.preferredTime)}</td>
            <td>{a.targetValue ? `${a.targetValue} ${a.targetUnit ?? ''}` : '—'}</td>
            <td>{s ? `🔥 ${s.currentStreak}` : '—'}</td>
            <td>{s ? pct(s.completionRate) : '—'}</td>
            <td>
              {#if s}
                <span class="pill {s.todayStatus === 'DONE' ? 'ok' : s.todayStatus === 'PARTIAL' ? 'warn' : s.todayStatus === 'MISSED' ? 'bad' : 'muted'}">
                  {s.todayStatus.replace('_', ' ').toLowerCase()}
                </span>
              {:else}<span class="pill muted">syncing</span>{/if}
            </td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
{/if}
