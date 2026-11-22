<script lang="ts">
  import type { ActivityInput } from '$lib/api';
  import { CATEGORIES, DAYS, type Activity, type Challenge, type Day, type Frequency } from '$lib/api/types';
  import { action, formState, num, str } from '$lib/actions/form';
  import { browserTz, TIMEZONES } from '$lib/util';
  import Field from './Field.svelte';
  import { untrack } from 'svelte';

  let {
    initial = null,
    challenges = [],
    submitLabel = 'Save',
    onsubmit,
    oncancel
  }: {
    initial?: Activity | null;
    challenges?: Challenge[];
    submitLabel?: string;
    onsubmit: (input: ActivityInput) => Promise<unknown>;
    oncancel?: () => void;
  } = $props();

  const form = $state(formState());
  // Local UI state for the schedule picker; everything else is read from FormData.
  // Seeded once from `initial` (the form is re-mounted when editing a different habit).
  const seed = untrack(() => initial);
  let frequency = $state<Frequency>(seed?.frequency ?? 'DAILY');
  let days = $state<Day[]>(seed?.daysOfWeek?.length ? [...seed.daysOfWeek] : ['MONDAY', 'WEDNESDAY', 'FRIDAY']);

  async function submit(fd: FormData) {
    if (frequency === 'WEEKLY' && days.length === 0) throw new Error('Pick at least one day');
    await onsubmit({
      name: str(fd, 'name') ?? '',
      description: str(fd, 'description'),
      category: str(fd, 'category'),
      frequency,
      daysOfWeek: frequency === 'WEEKLY' ? DAYS.filter((d) => days.includes(d)) : [],
      preferredTime: str(fd, 'preferredTime'),
      durationMinutes: num(fd, 'durationMinutes'),
      targetValue: num(fd, 'targetValue'),
      targetUnit: str(fd, 'targetUnit'),
      timezone: str(fd, 'timezone') ?? browserTz(),
      challengeId: str(fd, 'challengeId')
    });
  }
</script>

<form class="form" use:action={{ state: form, submit }} novalidate>
  <div class="fields-2">
    <Field label="Habit name" error={form.fieldErrors.name}>
      <input name="name" required maxlength="80" value={initial?.name ?? ''} placeholder="e.g. Morning run" />
    </Field>
    <Field label="Category" error={form.fieldErrors.category}>
      <select name="category" value={initial?.category ?? 'FITNESS'}>
        {#each CATEGORIES as c (c)}<option value={c}>{c.toLowerCase()}</option>{/each}
      </select>
    </Field>
  </div>
  <Field label="Description (optional)" error={form.fieldErrors.description}>
    <input name="description" maxlength="500" value={initial?.description ?? ''} />
  </Field>

  <fieldset class="field">
    <span>Schedule</span>
    <div class="tabs">
      <button type="button" class:active={frequency === 'DAILY'} onclick={() => (frequency = 'DAILY')}>Every day</button>
      <button type="button" class:active={frequency === 'WEEKLY'} onclick={() => (frequency = 'WEEKLY')}>Specific days</button>
    </div>
    {#if frequency === 'WEEKLY'}
      <div class="days">
        {#each DAYS as d (d)}
          <label><input type="checkbox" value={d} bind:group={days} /><span>{d.slice(0, 3)}</span></label>
        {/each}
      </div>
    {/if}
    {#if form.fieldErrors.daysOfWeek}<small class="err">{form.fieldErrors.daysOfWeek}</small>{/if}
  </fieldset>

  <div class="fields-2">
    <Field label="Preferred time" error={form.fieldErrors.preferredTime}>
      <input name="preferredTime" type="time" required value={initial?.preferredTime?.slice(0, 5) ?? '07:00'} />
    </Field>
    <Field label="Duration (minutes)" error={form.fieldErrors.durationMinutes}>
      <input name="durationMinutes" type="number" min="1" max="600" value={initial?.durationMinutes ?? ''} />
    </Field>
    <Field label="Target (optional)" error={form.fieldErrors.targetValue}>
      <input name="targetValue" type="number" min="0" step="any" value={initial?.targetValue ?? ''} placeholder="e.g. 5" />
    </Field>
    <Field label="Unit" error={form.fieldErrors.targetUnit}>
      <input name="targetUnit" maxlength="16" value={initial?.targetUnit ?? ''} placeholder="km, pages, glasses…" />
    </Field>
    <Field label="Timezone" error={form.fieldErrors.timezone}>
      <select name="timezone" value={initial?.timezone ?? browserTz()}>
        {#each TIMEZONES as z (z)}<option value={z}>{z}</option>{/each}
      </select>
    </Field>
    <Field label="Count towards challenge" error={form.fieldErrors.challengeId}>
      <select name="challengeId" value={initial?.challengeId ?? ''}>
        <option value="">— none —</option>
        {#each challenges as c (c.id)}<option value={c.id}>{c.name}</option>{/each}
      </select>
    </Field>
  </div>

  {#if form.error}<p class="alert error">{form.error}</p>{/if}
  <div class="row">
    <button class="btn primary" disabled={form.pending}>{form.pending ? 'Saving…' : submitLabel}</button>
    {#if oncancel}<button type="button" class="btn ghost" onclick={oncancel}>Cancel</button>{/if}
  </div>
</form>
