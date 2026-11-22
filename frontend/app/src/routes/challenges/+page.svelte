<script lang="ts">
  import { goto } from '$app/navigation';
  import { challengeApi } from '$lib/api';
  import { CATEGORIES, type Challenge, type Invite } from '$lib/api/types';
  import { action, formState, num, str } from '$lib/actions/form';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { toasts } from '$lib/state/toasts.svelte';
  import { addDays, isoDate } from '$lib/util';
  import Field from '$lib/components/Field.svelte';

  type Tab = 'all' | 'joined' | 'invites';
  let tab = $state<Tab>('all');
  let challenges = $state<Challenge[]>([]);
  let invites = $state<Invite[]>([]);
  let busy = $state<Record<string, boolean>>({});
  let showForm = $state(false);

  const visible = $derived(
    tab === 'joined' ? challenges.filter((c) => c.joined) : tab === 'invites' ? challenges.filter((c) => c.pendingInviteId) : challenges
  );

  async function load() {
    try {
      [challenges, invites] = await Promise.all([challengeApi.list('all'), challengeApi.invites()]);
    } catch (e) {
      toasts.error((e as Error).message);
    }
  }
  $effect(() => {
    load();
  });

  // Every card action goes through here: mark busy, call API, refresh list + dashboard.
  async function run(id: string, fn: () => Promise<unknown>, msg: string) {
    busy[id] = true;
    try {
      await fn();
      toasts.ok(msg);
      await load();
      dashboard.load(true);
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      delete busy[id];
    }
  }

  const form = $state(formState());
  async function create(fd: FormData) {
    const c = await challengeApi.create({
      name: str(fd, 'name') ?? '',
      description: str(fd, 'description') ?? undefined,
      category: str(fd, 'category') ?? undefined,
      visibility: (str(fd, 'visibility') ?? 'PUBLIC') as 'PUBLIC' | 'PRIVATE',
      startDate: str(fd, 'startDate') ?? isoDate(),
      endDate: str(fd, 'endDate') ?? '',
      targetPerWeek: num(fd, 'targetPerWeek')
    });
    toasts.ok(`Challenge “${c.name}” created`);
    showForm = false;
    dashboard.load(true);
    goto(`/challenges/${c.id}`);
  }
</script>

<svelte:head><title>Challenges · HabitLoop</title></svelte:head>

<div class="page-head">
  <div>
    <h1>Challenges</h1>
    <p class="muted">Team up with your community. Private challenges are invite-only.</p>
  </div>
  {#if !showForm}<button class="btn primary" onclick={() => (showForm = true)}>+ New challenge</button>{/if}
</div>

{#if showForm}
  <div class="card" style="margin-bottom: 1.5rem">
    <h2>New challenge</h2>
    <form class="form" use:action={{ state: form, submit: create }} novalidate>
      <div class="fields-2">
        <Field label="Name" error={form.fieldErrors.name}><input name="name" required maxlength="80" placeholder="30-Day Move More" /></Field>
        <Field label="Category" error={form.fieldErrors.category}>
          <select name="category">{#each CATEGORIES as c (c)}<option value={c}>{c.toLowerCase()}</option>{/each}</select>
        </Field>
      </div>
      <Field label="Description" error={form.fieldErrors.description}><input name="description" maxlength="500" /></Field>
      <div class="fields-2">
        <Field label="Visibility" error={form.fieldErrors.visibility}>
          <select name="visibility"><option value="PUBLIC">Public — anyone in the community</option><option value="PRIVATE">Private — invite only</option></select>
        </Field>
        <Field label="Target days per week" error={form.fieldErrors.targetPerWeek}><input name="targetPerWeek" type="number" min="1" max="7" value="3" /></Field>
        <Field label="Start" error={form.fieldErrors.startDate}><input name="startDate" type="date" value={isoDate()} /></Field>
        <Field label="End" error={form.fieldErrors.endDate}><input name="endDate" type="date" required value={isoDate(addDays(new Date(), 30))} /></Field>
      </div>
      {#if form.error}<p class="alert error">{form.error}</p>{/if}
      <div class="row">
        <button class="btn primary" disabled={form.pending}>Create</button>
        <button type="button" class="btn ghost" onclick={() => (showForm = false)}>Cancel</button>
      </div>
    </form>
  </div>
{/if}

<div class="tabs" role="tablist">
  <button role="tab" class:active={tab === 'all'} onclick={() => (tab = 'all')}>All</button>
  <button role="tab" class:active={tab === 'joined'} onclick={() => (tab = 'joined')}>Joined</button>
  <button role="tab" class:active={tab === 'invites'} onclick={() => (tab = 'invites')}>
    Invites {#if invites.length}<span class="pill warn">{invites.length}</span>{/if}
  </button>
</div>

{#if visible.length === 0}
  <div class="card empty"><p>{tab === 'invites' ? 'No pending invites.' : 'Nothing here yet.'}</p></div>
{:else}
  <section class="grid cols-3">
    {#each visible as c (c.id)}
      <hl-challenge-card
        challenge={c}
        busy={!!busy[c.id]}
        onhl-open={(e) => goto(`/challenges/${e.detail.challengeId}`)}
        onhl-join={(e) => run(e.detail.challengeId, () => challengeApi.join(e.detail.challengeId), `Joined ${c.name}`)}
        onhl-leave={(e) => run(e.detail.challengeId, () => challengeApi.leave(e.detail.challengeId), `Left ${c.name}`)}
        onhl-invite-accept={(e) => run(e.detail.challengeId, () => challengeApi.accept(e.detail.inviteId), `You're in! Welcome to ${c.name}`)}
        onhl-invite-decline={(e) => run(e.detail.challengeId, () => challengeApi.decline(e.detail.inviteId), 'Invite declined')}
      ></hl-challenge-card>
    {/each}
  </section>
{/if}
