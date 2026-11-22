<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { activityApi, analyticsApi, recommendationApi, type ActivityInput } from '$lib/api';
  import { DAYS, type Activity, type ActivityDetail, type ActivityLog, type LogStatus } from '$lib/api/types';
  import { action, formState, num, str } from '$lib/actions/form';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { toasts } from '$lib/state/toasts.svelte';
  import { addDays, hhmm, isoDate, pct, shortDate } from '$lib/util';
  import ActivityForm from '$lib/components/ActivityForm.svelte';
  import Field from '$lib/components/Field.svelte';

  const id = $derived(page.params.id as string);

  let activity = $state<Activity | null>(null);
  let detail = $state<ActivityDetail | null>(null);
  let logs = $state<ActivityLog[]>([]);
  let editing = $state(false);
  let error = $state<string | null>(null);

  async function load() {
    error = null;
    try {
      const [a, d, l] = await Promise.all([
        activityApi.get(id),
        analyticsApi.activity(id, 30).catch(() => null), // may not exist yet (async read model)
        activityApi.logs(id, isoDate(addDays(new Date(), -30)))
      ]);
      activity = a;
      detail = d;
      logs = l.sort((x, y) => y.date.localeCompare(x.date));
    } catch (e) {
      error = (e as Error).message;
    }
  }
  $effect(() => {
    id;
    load();
  });

  const hours = Array.from({ length: 24 }, (_, h) => String(h).padStart(2, '0'));
  const hourSet = $derived([{ label: 'Completions', data: detail?.hourHistogram ?? [], color: '#6366f1' }]);
  const weekdaySet = $derived([
    { label: 'Done', data: DAYS.map((d) => detail?.weekdayStats?.[d]?.done ?? 0), color: '#16a34a' },
    { label: 'Scheduled', data: DAYS.map((d) => detail?.weekdayStats?.[d]?.scheduled ?? 0), color: '#cbd5e1' }
  ]);

  // Log form (back-fill or log with a value / note)
  const logForm = $state(formState());
  async function submitLog(fd: FormData) {
    const status = (str(fd, 'status') ?? 'DONE') as LogStatus;
    await activityApi.log(id, {
      date: str(fd, 'date') ?? undefined,
      time: str(fd, 'time') ?? undefined,
      status,
      value: num(fd, 'value'),
      note: str(fd, 'note')
    });
    toasts.ok('Log saved');
    await dashboard.refreshAfterChange();
    await load();
  }

  async function save(input: ActivityInput) {
    activity = await activityApi.update(id, input);
    editing = false;
    toasts.ok('Habit updated');
    dashboard.refreshAfterChange();
  }

  async function remove() {
    if (!confirm(`Delete “${activity?.name}”? Its history will be archived.`)) return;
    await activityApi.remove(id);
    toasts.ok('Habit deleted');
    dashboard.refreshAfterChange();
    goto('/activities');
  }

  let generating = $state(false);
  async function suggest() {
    generating = true;
    try {
      const r = await recommendationApi.generate(id);
      if (r.pending.some((p) => p.activityId === id)) goto('/recommendations');
      else toasts.info('No better timing found yet — keep logging and try again.');
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      generating = false;
    }
  }
</script>

<svelte:head><title>{activity?.name ?? 'Habit'} · HabitLoop</title></svelte:head>

{#if error}<p class="alert error">{error}</p>{/if}

{#if activity}
  <div class="page-head">
    <div>
      <a href="/activities" class="small muted">← Habits</a>
      <h1>{activity.name}</h1>
      <p class="muted">
        {activity.frequency === 'DAILY' ? 'Every day' : activity.daysOfWeek.map((d) => d.slice(0, 3)).join(', ')}
        at {hhmm(activity.preferredTime)} · {activity.timezone}
      </p>
    </div>
    <div class="row">
      <button class="btn" onclick={suggest} disabled={generating}>{generating ? 'Analysing…' : '✨ Suggest better timing'}</button>
      <button class="btn ghost" onclick={() => (editing = !editing)}>{editing ? 'Close' : 'Edit'}</button>
      <button class="btn danger" onclick={remove}>Delete</button>
    </div>
  </div>

  {#if editing}
    <div class="card" style="margin-bottom: 1.5rem">
      <ActivityForm initial={activity} challenges={dashboard.challenges} onsubmit={save} oncancel={() => (editing = false)} />
    </div>
  {/if}

  {#if detail}
    <section class="grid cols-4">
      <div class="card stat"><span>Current streak</span><b>🔥 {detail.activity.currentStreak}</b></div>
      <div class="card stat"><span>Longest streak</span><b>{detail.activity.longestStreak}</b></div>
      <div class="card stat"><span>Completion (30d)</span><b>{pct(detail.activity.completionRate)}</b></div>
      <div class="card stat"><span>Best hour</span><b>{detail.bestHour == null ? '—' : `${String(detail.bestHour).padStart(2, '0')}:00`}</b></div>
    </section>
    <section class="grid cols-2" style="margin-top: 1.5rem">
      <hl-chart-widget type="bar" heading="When you actually do it" subtitle="Completions by hour of day" labels={hours} datasets={hourSet}></hl-chart-widget>
      <hl-chart-widget type="bar" heading="By weekday" subtitle="Done vs scheduled, last 30 days" labels={DAYS.map((d) => d.slice(0, 3))} datasets={weekdaySet}></hl-chart-widget>
    </section>
  {:else}
    <p class="muted">Analytics for this habit is still being built…</p>
  {/if}

  <section class="grid cols-2" style="margin-top: 1.5rem; align-items: start">
    <div class="card">
      <h3>Log a session</h3>
      <form class="form" use:action={{ state: logForm, submit: submitLog, reset: true }} novalidate>
        <div class="fields-2">
          <Field label="Date" error={logForm.fieldErrors.date}><input name="date" type="date" value={isoDate(new Date())} max={isoDate(new Date())} /></Field>
          <Field label="Time" error={logForm.fieldErrors.time}><input name="time" type="time" /></Field>
          <Field label="Status" error={logForm.fieldErrors.status}>
            <select name="status"><option value="DONE">Done</option><option value="PARTIAL">Partial</option><option value="MISSED">Missed</option></select>
          </Field>
          <Field label="Value {activity.targetUnit ? `(${activity.targetUnit})` : ''}" error={logForm.fieldErrors.value}>
            <input name="value" type="number" min="0" step="any" />
          </Field>
        </div>
        <Field label="Note" error={logForm.fieldErrors.note}><input name="note" maxlength="280" /></Field>
        {#if logForm.error}<p class="alert error">{logForm.error}</p>{/if}
        <button class="btn primary" disabled={logForm.pending}>{logForm.pending ? 'Saving…' : 'Save log'}</button>
      </form>
    </div>
    <div class="card" style="padding: 0; overflow-x: auto">
      <table class="table">
        <thead><tr><th>Date</th><th>Status</th><th>Value</th><th>Source</th><th>Note</th></tr></thead>
        <tbody>
          {#each logs as l (l.id)}
            <tr>
              <td>{shortDate(l.date)}{l.hourOfDay != null ? ` · ${String(l.hourOfDay).padStart(2, '0')}h` : ''}</td>
              <td><span class="pill {l.status === 'DONE' ? 'ok' : l.status === 'PARTIAL' ? 'warn' : 'bad'}">{l.status.toLowerCase()}</span></td>
              <td>{l.value ?? '—'}</td>
              <td>{l.source === 'PARTNER' ? '⌚ device' : 'manual'}</td>
              <td class="small">{l.note ?? ''}</td>
            </tr>
          {:else}
            <tr><td colspan="5" class="muted">No logs in the last 30 days.</td></tr>
          {/each}
        </tbody>
      </table>
    </div>
  </section>
{/if}
