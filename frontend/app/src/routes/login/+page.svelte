<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { userApi } from '$lib/api';
  import { action, formState, str } from '$lib/actions/form';
  import { auth } from '$lib/state/auth.svelte';
  import AuthCard from '$lib/components/AuthCard.svelte';
  import Field from '$lib/components/Field.svelte';

  const form = $state(formState());

  async function submit(fd: FormData) {
    const res = await userApi.login({ email: str(fd, 'email') ?? '', password: String(fd.get('password') ?? '') });
    auth.signIn(res);
    await goto(page.url.searchParams.get('next') ?? '/dashboard');
  }
</script>

<svelte:head><title>Sign in · HabitLoop</title></svelte:head>

<AuthCard title="Welcome back" subtitle="Sign in to keep your streaks alive.">
  {#if auth.notice}<p class="alert info">{auth.notice}</p>{/if}
  <form class="form" use:action={{ state: form, submit }} novalidate>
    <Field label="Email" error={form.fieldErrors.email}>
      <input name="email" type="email" autocomplete="email" required placeholder="you@example.com" />
    </Field>
    <Field label="Password" error={form.fieldErrors.password}>
      <input name="password" type="password" autocomplete="current-password" required />
    </Field>
    {#if form.error}<p class="alert error">{form.error}</p>{/if}
    <button class="btn primary" disabled={form.pending}>{form.pending ? 'Signing in…' : 'Sign in'}</button>
  </form>
  <p class="small muted">New here? <a href="/onboarding">Create an account</a></p>
  <p class="small muted">Demo: <code>demo@habitloop.dev</code> / <code>Passw0rd!</code></p>
</AuthCard>
