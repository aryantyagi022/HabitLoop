<script lang="ts">
  import '../app.css';
  import '@habitloop/components';
  import { page } from '$app/state';
  import { goto } from '$app/navigation';
  import { auth } from '$lib/state/auth.svelte';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { toasts } from '$lib/state/toasts.svelte';

  let { children } = $props();

  auth.restore();

  const PUBLIC = ['/login', '/onboarding'];
  const nav = [
    { href: '/dashboard', label: 'Dashboard' },
    { href: '/activities', label: 'Activities' },
    { href: '/challenges', label: 'Challenges' },
    { href: '/integrations', label: 'Integrations' },
    { href: '/analytics', label: 'Analytics' },
    { href: '/recommendations', label: 'Recommendations' }
  ];

  const isPublic = $derived(PUBLIC.some((p) => page.url.pathname.startsWith(p)));

  // Route guard: runs whenever the path or auth state changes.
  $effect(() => {
    if (!auth.isAuthenticated && !isPublic) goto(`/login?next=${encodeURIComponent(page.url.pathname)}`);
    else if (auth.isAuthenticated && isPublic) goto('/dashboard');
  });

  // Load shared dashboard data once per session; clear it on logout.
  $effect(() => {
    if (auth.isAuthenticated && !dashboard.lastUpdated && !dashboard.loading) dashboard.load();
    if (!auth.isAuthenticated) dashboard.reset();
  });
</script>

{#if auth.isAuthenticated && !isPublic}
  <header class="topbar">
    <a class="brand" href="/dashboard">
      <img src="/favicon.svg" alt="" width="28" height="28" /> HabitLoop
    </a>
    <nav>
      {#each nav as item (item.href)}
        <a href={item.href} class:active={page.url.pathname.startsWith(item.href)}>
          {item.label}
          {#if item.href === '/dashboard' && dashboard.pendingToday > 0}<b class="badge">{dashboard.pendingToday}</b>{/if}
        </a>
      {/each}
    </nav>
    <div class="me">
      <span class="tenant" title="Tenant join code: {auth.tenant?.joinCode}">{auth.tenant?.name}</span>
      <a class="avatar" href="/profile" title={auth.user?.email}>{auth.initials}</a>
      <button class="btn ghost" onclick={() => auth.logout()}>Sign out</button>
    </div>
  </header>
  <main class="content">{@render children()}</main>
{:else if isPublic}
  <main class="public">{@render children()}</main>
{/if}

<div class="toasts" aria-live="polite">
  {#each toasts.items as t (t.id)}
    <button class="toast {t.kind}" onclick={() => toasts.dismiss(t.id)}>{t.text}</button>
  {/each}
</div>

<style>
  .topbar { position: sticky; top: 0; z-index: 10; display: flex; align-items: center; gap: 1.5rem; padding: 0.7rem 1.5rem;
    background: rgba(255, 255, 255, 0.92); backdrop-filter: blur(8px); border-bottom: 1px solid var(--hl-border); }
  .brand { display: flex; align-items: center; gap: 0.5rem; font-weight: 800; font-size: 1.1rem; color: var(--hl-text); }
  .brand:hover { text-decoration: none; }
  nav { display: flex; gap: 0.2rem; flex: 1; overflow-x: auto; }
  nav a { padding: 0.45rem 0.75rem; border-radius: 9px; color: var(--hl-muted); font-weight: 600; font-size: 0.92rem; white-space: nowrap; }
  nav a:hover { text-decoration: none; background: #f1f5f9; }
  nav a.active { color: var(--hl-accent); background: var(--hl-accent-soft); }
  .badge { background: var(--hl-accent); color: #fff; border-radius: 999px; font-size: 0.7rem; padding: 0 0.4rem; margin-left: 0.2rem; }
  .me { display: flex; align-items: center; gap: 0.6rem; }
  .tenant { font-size: 0.85rem; color: var(--hl-muted); }
  .avatar { width: 34px; height: 34px; border-radius: 50%; background: var(--hl-accent); color: #fff; display: grid; place-items: center; font-weight: 700; font-size: 0.8rem; }
  .avatar:hover { text-decoration: none; }
  .content { max-width: 1200px; margin: 0 auto; padding: 1.75rem 1.5rem 4rem; }
  .public { min-height: 100vh; display: grid; place-items: center; padding: 2rem 1rem;
    background: radial-gradient(circle at 20% 10%, #e0e7ff, transparent 40%), radial-gradient(circle at 90% 90%, #dcfce7, transparent 40%), var(--hl-bg); }
  .toasts { position: fixed; right: 1rem; bottom: 1rem; display: flex; flex-direction: column; gap: 0.5rem; z-index: 50; }
  .toast { border: 0; text-align: left; font: inherit; cursor: pointer; padding: 0.7rem 1rem; border-radius: 10px; color: #fff;
    background: #334155; box-shadow: 0 8px 24px rgba(15, 23, 42, 0.2); max-width: 360px; }
  .toast.ok { background: var(--hl-ok); }
  .toast.error { background: var(--hl-bad); }
  @media (max-width: 900px) { .topbar { flex-wrap: wrap; gap: 0.5rem; } .tenant { display: none; } }
</style>
