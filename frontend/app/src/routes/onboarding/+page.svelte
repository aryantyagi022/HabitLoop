<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { userApi } from '$lib/api';
  import { action, formState, str } from '$lib/actions/form';
  import { auth } from '$lib/state/auth.svelte';
  import { browserTz, TIMEZONES } from '$lib/util';
  import AuthCard from '$lib/components/AuthCard.svelte';
  import Field from '$lib/components/Field.svelte';

  const form = $state(formState());
  // Pre-select "join" when someone follows an invite link like /onboarding?code=ABCD1234
  let mode = $state<'create' | 'join'>(page.url.searchParams.get('code') ? 'join' : 'create');
  const tz = browserTz();

  async function submit(fd: FormData) {
    const res = await userApi.register({
      email: str(fd, 'email') ?? '',
      password: String(fd.get('password') ?? ''),
      displayName: str(fd, 'displayName') ?? '',
      timezone: str(fd, 'timezone') ?? tz,
      ...(mode === 'create'
        ? { tenantName: str(fd, 'tenantName') ?? undefined }
        : { tenantJoinCode: str(fd, 'tenantJoinCode')?.toUpperCase() ?? undefined })
    });
    auth.signIn(res);
    await goto('/activities?new=1');
  }
</script>

<svelte:head><title>Get started · HabitLoop</title></svelte:head>

<AuthCard title="Start your loop" subtitle="Create your account, then add your first habit.">
  <form class="form" use:action={{ state: form, submit }} novalidate>
    <Field label="Your name" error={form.fieldErrors.displayName}>
      <input name="displayName" required maxlength="80" autocomplete="name" />
    </Field>
    <Field label="Email" error={form.fieldErrors.email}>
      <input name="email" type="email" required autocomplete="email" />
    </Field>
    <Field label="Password (min 8 characters)" error={form.fieldErrors.password}>
      <input name="password" type="password" minlength="8" maxlength="72" required autocomplete="new-password" />
    </Field>
    <Field label="Timezone" error={form.fieldErrors.timezone}>
      <select name="timezone" value={tz}>
        {#each TIMEZONES as z (z)}<option value={z}>{z}</option>{/each}
      </select>
    </Field>

    <div class="tabs" role="tablist">
      <button type="button" role="tab" class:active={mode === 'create'} onclick={() => (mode = 'create')}>Create a community</button>
      <button type="button" role="tab" class:active={mode === 'join'} onclick={() => (mode = 'join')}>Join with a code</button>
    </div>
    {#if mode === 'create'}
      <Field label="Community name" error={form.fieldErrors.tenantName}>
        <input name="tenantName" required maxlength="80" placeholder="e.g. Loop Runners" />
      </Field>
      <p class="small muted">You'll be the admin and get a join code to share.</p>
    {:else}
      <Field label="Join code" error={form.fieldErrors.tenantJoinCode}>
        <input name="tenantJoinCode" required value={page.url.searchParams.get('code') ?? ''} placeholder="8-letter code" style="text-transform: uppercase" />
      </Field>
    {/if}

    {#if form.error}<p class="alert error">{form.error}</p>{/if}
    <button class="btn primary" disabled={form.pending}>{form.pending ? 'Creating…' : 'Create account'}</button>
  </form>
  <p class="small muted">Already have an account? <a href="/login">Sign in</a></p>
</AuthCard>
