<script lang="ts">
  import { page } from '$app/state';
  import { analyticsApi, challengeApi } from '$lib/api';
  import type { Challenge, FeedItem, Participant, ProgressRow } from '$lib/api/types';
  import { action, formState, str } from '$lib/actions/form';
  import { auth } from '$lib/state/auth.svelte';
  import { toasts } from '$lib/state/toasts.svelte';
  import { pct, timeAgo } from '$lib/util';
  import Field from '$lib/components/Field.svelte';

  const id = $derived(page.params.id as string);
  let challenge = $state<Challenge | null>(null);
  let participants = $state<Participant[]>([]);
  let feed = $state<FeedItem[]>([]);
  let progress = $state<ProgressRow[]>([]);
  let error = $state<string | null>(null);

  const names = $derived(Object.fromEntries(participants.map((p) => [p.userId, p.displayName])));

  async function load() {
    try {
      challenge = await challengeApi.get(id);
      [participants, feed, progress] = await Promise.all([
        challengeApi.participants(id),
        challengeApi.feed(id, 30),
        analyticsApi.challengeProgress(id).catch(() => [])
      ]);
    } catch (e) {
      error = (e as Error).message;
    }
  }
  $effect(() => {
    id;
    load();
    const h = setInterval(load, 15_000); // light polling keeps the feed fresh
    return () => clearInterval(h);
  });

  const inviteForm = $state(formState());
  async function invite(fd: FormData) {
    const inv = await challengeApi.invite(id, str(fd, 'email') ?? '');
    toasts.ok(`Invite sent to ${inv.email}`);
    load();
  }

  const icon: Record<string, string> = { CREATED: '🎉', JOINED: '👋', LEFT: '🚪', INVITED: '✉️', CHECK_IN: '✅' };
</script>

<svelte:head><title>{challenge?.name ?? 'Challenge'} · HabitLoop</title></svelte:head>

{#if error}<p class="alert error">{error}</p>{/if}

{#if challenge}
  <div class="page-head">
    <div>
      <a href="/challenges" class="small muted">← Challenges</a>
      <h1>{challenge.name}</h1>
      <p class="muted">
        <span class="pill {challenge.visibility === 'PRIVATE' ? 'warn' : 'muted'}">{challenge.visibility.toLowerCase()}</span>
        {challenge.startDate} → {challenge.endDate}
        {#if challenge.targetPerWeek} · {challenge.targetPerWeek}×/week{/if}
      </p>
      {#if challenge.description}<p>{challenge.description}</p>{/if}
    </div>
  </div>

  <section class="grid cols-2" style="align-items: start">
    <div class="card">
      <h3>Leaderboard</h3>
      <p class="small muted">From the analytics service — linked habits' check-ins.</p>
      <table class="table">
        <thead><tr><th>#</th><th>Member</th><th>Habit</th><th>Done</th><th>Streak</th><th>Rate</th></tr></thead>
        <tbody>
          {#each progress as r (r.userId + r.activityId)}
            <tr class:me={r.userId === auth.user?.id}>
              <td>{r.rank}</td>
              <td>{names[r.userId] ?? 'Member'}</td>
              <td>{r.activityName}</td>
              <td>{r.doneDays}</td>
              <td>🔥 {r.currentStreak}</td>
              <td>{pct(r.completionRate)}</td>
            </tr>
          {:else}
            <tr><td colspan="6" class="muted">No check-ins yet. Link a habit to this challenge to appear here.</td></tr>
          {/each}
        </tbody>
      </table>

      <h3 style="margin-top: 1.5rem">Members ({participants.length})</h3>
      <div class="row">
        {#each participants as p (p.userId)}
          <span class="pill {p.role === 'OWNER' ? 'ok' : 'muted'}">{p.displayName}{p.role === 'OWNER' ? ' · owner' : ''}</span>
        {/each}
      </div>

      {#if challenge.joined}
        <h3 style="margin-top: 1.5rem">Invite someone</h3>
        <form class="form" use:action={{ state: inviteForm, submit: invite, reset: true }} novalidate>
          <div class="row">
            <Field label="Email (must be in your community)" error={inviteForm.fieldErrors.email}>
              <input name="email" type="email" required placeholder="friend@habitloop.dev" />
            </Field>
            <button class="btn primary" disabled={inviteForm.pending} style="align-self: end">Send invite</button>
          </div>
          {#if inviteForm.error}<p class="alert error">{inviteForm.error}</p>{/if}
        </form>
      {/if}
    </div>

    <div class="card">
      <h3>Activity feed</h3>
      <ul class="feed">
        {#each feed as f (f.id)}
          <li><span>{icon[f.type] ?? '•'}</span><div>{f.message}<br /><small class="muted">{timeAgo(f.createdAt)}</small></div></li>
        {:else}
          <li class="muted">Quiet so far.</li>
        {/each}
      </ul>
    </div>
  </section>
{/if}

<style>
  .feed { list-style: none; padding: 0; margin: 0; display: grid; gap: 0.85rem; }
  .feed li { display: flex; gap: 0.6rem; align-items: flex-start; }
  tr.me td { background: var(--hl-accent-soft); }
</style>
