<script lang="ts">
  import { userApi } from '$lib/api';
  import type { Tenant, User } from '$lib/api/types';
  import { action, formState, str } from '$lib/actions/form';
  import { auth } from '$lib/state/auth.svelte';
  import { toasts } from '$lib/state/toasts.svelte';
  import { TIMEZONES, shortDate } from '$lib/util';
  import Field from '$lib/components/Field.svelte';

  let members = $state<User[]>([]);
  let tenant = $state<Tenant | null>(auth.tenant);

  $effect(() => {
    Promise.all([userApi.members(), userApi.tenant()])
      .then(([m, t]) => ([members, tenant] = [m, t]))
      .catch((e) => toasts.error(e.message));
  });

  const inviteLink = $derived(tenant ? `${location.origin}/onboarding?code=${tenant.joinCode}` : '');

  const form = $state(formState());
  async function save(fd: FormData) {
    const u = await userApi.updateMe({ displayName: str(fd, 'displayName') ?? '', timezone: str(fd, 'timezone') ?? 'UTC' });
    auth.updateUser(u);
    toasts.ok('Profile saved');
  }

  async function copy() {
    await navigator.clipboard?.writeText(inviteLink);
    toasts.ok('Invite link copied');
  }
</script>

<svelte:head><title>Profile · HabitLoop</title></svelte:head>

<div class="page-head"><h1>Profile & community</h1></div>

<section class="grid cols-2" style="align-items: start">
  <div class="card">
    <h3>Your profile</h3>
    {#if auth.user}
      <form class="form" use:action={{ state: form, submit: save }} novalidate>
        <Field label="Email"><input value={auth.user.email} disabled /></Field>
        <Field label="Display name" error={form.fieldErrors.displayName}>
          <input name="displayName" required maxlength="60" value={auth.user.displayName} />
        </Field>
        <Field label="Timezone" error={form.fieldErrors.timezone}>
          <select name="timezone" value={auth.user.timezone}>
            {#each TIMEZONES as tz (tz)}<option value={tz}>{tz}</option>{/each}
          </select>
        </Field>
        {#if form.error}<p class="alert error">{form.error}</p>{/if}
        <button class="btn primary" disabled={form.pending}>Save</button>
      </form>
    {/if}
  </div>

  <div class="card">
    <h3>{tenant?.name ?? 'Community'}</h3>
    <p class="small muted">
      Your community is your tenant: data, challenges and leaderboards are isolated to its members.
    </p>
    {#if tenant}
      <p>Join code <code class="code">{tenant.joinCode}</code></p>
      <div class="row">
        <input readonly value={inviteLink} aria-label="Invite link" style="flex: 1" />
        <button class="btn" onclick={copy}>Copy link</button>
      </div>
    {/if}
    <h3 style="margin-top: 1.5rem">Members ({members.length})</h3>
    <table class="table">
      <thead><tr><th>Name</th><th>Role</th><th>Joined</th></tr></thead>
      <tbody>
        {#each members as m (m.id)}
          <tr><td>{m.displayName}{m.id === auth.user?.id ? ' (you)' : ''}</td><td><span class="pill muted">{m.role.toLowerCase()}</span></td><td>{shortDate(m.createdAt)}</td></tr>
        {/each}
      </tbody>
    </table>
  </div>
</section>

<style>
  .code { font-size: 1.1rem; letter-spacing: 0.15em; padding: 0.15rem 0.5rem; background: var(--hl-accent-soft); border-radius: 6px; }
</style>
