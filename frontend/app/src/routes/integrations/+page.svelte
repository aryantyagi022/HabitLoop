<script lang="ts">
  import { activityApi, integrationApi } from '$lib/api';
  import type { Activity, Connection, Mapping, PartnerEvent, Provider } from '$lib/api/types';
  import { dashboard } from '$lib/state/dashboard.svelte';
  import { pollUntil } from '$lib/state/poll';
  import { toasts } from '$lib/state/toasts.svelte';
  import { browserTz, dateTime, timeAgo } from '$lib/util';

  let providers = $state<Provider[]>([]);
  let connections = $state<Connection[]>([]);
  let activities = $state<Activity[]>([]);
  let events = $state<PartnerEvent[]>([]);
  let busy = $state<Record<string, boolean>>({});

  const byProvider = $derived(Object.fromEntries(connections.map((c) => [c.provider, c])));

  async function load() {
    try {
      [providers, connections, activities, events] = await Promise.all([
        integrationApi.providers(),
        integrationApi.connections(),
        activityApi.list(),
        integrationApi.events(20)
      ]);
    } catch (e) {
      toasts.error((e as Error).message);
    }
  }
  $effect(() => {
    load();
  });

  // ---- connect / edit-mappings dialog -------------------------------------
  let dialog: HTMLDialogElement | undefined = $state();
  let editing = $state<{ provider: Provider; connectionId: string | null } | null>(null);
  let rows = $state<{ metric: string; activityId: string; targetValue: number | null }[]>([]);
  let dialogError = $state<string | null>(null);

  const DEFAULT_TARGET: Record<string, number> = { STEPS: 8000, ACTIVE_MINUTES: 30, SLEEP_HOURS: 7, DISTANCE_KM: 5, WORKOUT_MINUTES: 30 };

  function openDialog(providerId: string, connectionId: string | null) {
    const provider = providers.find((p) => p.id === providerId);
    if (!provider) return;
    const existing = connectionId ? connections.find((c) => c.id === connectionId)?.mappings ?? [] : [];
    rows = provider.metrics.map((m) => {
      const e = existing.find((x) => x.metric === m);
      return { metric: m, activityId: e?.activityId ?? '', targetValue: e?.targetValue ?? DEFAULT_TARGET[m] ?? 1 };
    });
    editing = { provider, connectionId };
    dialogError = null;
    dialog?.showModal();
  }

  async function saveDialog(e: SubmitEvent) {
    e.preventDefault();
    if (!editing) return;
    const mappings: Mapping[] = rows
      .filter((r) => r.activityId)
      .map((r) => ({ metric: r.metric, activityId: r.activityId, targetValue: Number(r.targetValue) }));
    if (mappings.length === 0) return (dialogError = 'Map at least one metric to a habit.');
    if (mappings.some((m) => !(Number(m.targetValue) > 0))) return (dialogError = 'Targets must be positive.');
    const key = editing.provider.id;
    busy[key] = true;
    try {
      if (editing.connectionId) {
        await integrationApi.setMappings(editing.connectionId, mappings);
        toasts.ok('Mappings updated');
      } else {
        await integrationApi.connect({ provider: key, timezone: browserTz(), mappings });
        toasts.ok(`${editing.provider.name} connected`);
      }
      dialog?.close();
      await load();
    } catch (err) {
      dialogError = (err as Error).message;
    } finally {
      delete busy[key];
    }
  }

  async function disconnect(connectionId: string, provider: string) {
    if (!confirm('Disconnect this device? Past synced logs stay.')) return;
    busy[provider] = true;
    try {
      await integrationApi.disconnect(connectionId);
      toasts.ok('Disconnected');
      await load();
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      delete busy[provider];
    }
  }

  /**
   * Simulated device sync. The event travels: Integration Service → EventBridge →
   * Lambda (validate/normalise) → Integration Service → Activity Service → Analytics.
   * We poll until the pipeline marks it APPLIED / REJECTED, then refresh the dashboard.
   */
  async function testEvent(connectionId: string, provider: string, metric: string, value: number) {
    busy[provider] = true;
    try {
      const ev = await integrationApi.testEvent(connectionId, { metric, value });
      toasts.info(`Event sent (${metric} ${value}) — processing…`);
      const done = (list: PartnerEvent[]) => {
        const x = list.find((e) => e.id === ev.id);
        return !!x && (x.status === 'APPLIED' || x.status === 'REJECTED');
      };
      events = await pollUntil(() => integrationApi.events(20), done, { interval: 700, attempts: 15 });
      const final = events.find((e) => e.id === ev.id);
      if (final?.status === 'APPLIED') {
        toasts.ok('Applied to your habit ✔');
        await dashboard.refreshAfterChange();
      } else if (final?.status === 'REJECTED') toasts.error(`Rejected: ${final.reason ?? 'invalid event'}`);
      else toasts.info('Still processing — check back shortly.');
      connections = await integrationApi.connections();
    } catch (e) {
      toasts.error((e as Error).message);
    } finally {
      delete busy[provider];
    }
  }

  const statusPill: Record<string, string> = { APPLIED: 'ok', REJECTED: 'bad', NORMALIZED: 'info', RECEIVED: 'muted' };
  const activityName = $derived(Object.fromEntries(activities.map((a) => [a.id, a.name])));
</script>

<svelte:head><title>Integrations · HabitLoop</title></svelte:head>

<div class="page-head">
  <div>
    <h1>Integrations</h1>
    <p class="muted">Connect a wearable or partner app. Synced metrics are turned into habit check-ins automatically.</p>
  </div>
</div>

<section class="grid cols-3">
  {#each providers as p (p.id)}
    <hl-partner-tile
      provider={p}
      connection={byProvider[p.id] ?? null}
      busy={!!busy[p.id]}
      onhl-connect={(e) => openDialog(e.detail.provider, null)}
      onhl-configure={(e) => openDialog(e.detail.provider, e.detail.connectionId)}
      onhl-disconnect={(e) => disconnect(e.detail.connectionId, e.detail.provider)}
      onhl-test-event={(e) => testEvent(e.detail.connectionId, p.id, e.detail.metric, e.detail.value)}
    ></hl-partner-tile>
  {/each}
</section>

{#if connections.length}
  <div class="card" style="margin-top: 1.5rem">
    <h3>Partner webhooks</h3>
    <p class="small muted">Real partners POST signed events here (HMAC-SHA256 of the body in <code>X-Partner-Signature</code>, plus an <code>Idempotency-Key</code>).</p>
    <table class="table">
      <thead><tr><th>Provider</th><th>Webhook path</th><th>Secret</th><th>Last event</th></tr></thead>
      <tbody>
        {#each connections as c (c.id)}
          <tr>
            <td>{c.providerName}</td>
            <td><code>{c.webhookPath}</code></td>
            <td><code>{c.webhookSecret.slice(0, 6)}…</code></td>
            <td>{c.lastEventAt ? timeAgo(c.lastEventAt) : '—'}</td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
{/if}

<div class="card" style="margin-top: 1.5rem">
  <div class="row between">
    <h3>Recent events</h3>
    <button class="btn ghost small" onclick={load}>Refresh</button>
  </div>
  <table class="table">
    <thead><tr><th>Received</th><th>Provider</th><th>Metric</th><th>Value</th><th>Habit</th><th>Status</th></tr></thead>
    <tbody>
      {#each events as e (e.id)}
        <tr>
          <td>{dateTime(e.receivedAt)}</td>
          <td>{e.provider}</td>
          <td>{e.metric}</td>
          <td>{e.value}</td>
          <td>{e.activityId ? (activityName[e.activityId] ?? '—') : '—'}</td>
          <td>
            <span class="pill {statusPill[e.status] ?? 'muted'}">{e.status.toLowerCase()}</span>
            {#if e.duplicate}<span class="pill muted">duplicate</span>{/if}
            {#if e.reason}<div class="small muted">{e.reason}</div>{/if}
          </td>
        </tr>
      {:else}
        <tr><td colspan="6" class="muted">No events yet. Connect a device and press “Simulate sync”.</td></tr>
      {/each}
    </tbody>
  </table>
</div>

<dialog class="modal" bind:this={dialog} onclose={() => (editing = null)}>
  {#if editing}
    <form class="form" onsubmit={saveDialog}>
      <h2>{editing.connectionId ? 'Edit mappings' : `Connect ${editing.provider.name}`}</h2>
      <p class="small muted">Choose which habit each metric counts toward and the value that means “done”. Below target = partial.</p>
      <table class="table">
        <thead><tr><th>Metric</th><th>Habit</th><th>Target</th></tr></thead>
        <tbody>
          {#each rows as r (r.metric)}
            <tr>
              <td>{r.metric}</td>
              <td>
                <select bind:value={r.activityId} aria-label="Habit for {r.metric}">
                  <option value="">— not mapped —</option>
                  {#each activities as a (a.id)}<option value={a.id}>{a.name}</option>{/each}
                </select>
              </td>
              <td><input type="number" min="0.1" step="any" bind:value={r.targetValue} aria-label="Target for {r.metric}" style="width: 7rem" /></td>
            </tr>
          {/each}
        </tbody>
      </table>
      {#if activities.length === 0}<p class="alert">Create a habit first — events need somewhere to land.</p>{/if}
      {#if dialogError}<p class="alert error">{dialogError}</p>{/if}
      <div class="row">
        <button class="btn primary" disabled={!!busy[editing.provider.id]}>{editing.connectionId ? 'Save' : 'Connect'}</button>
        <button type="button" class="btn ghost" onclick={() => dialog?.close()}>Cancel</button>
      </div>
    </form>
  {/if}
</dialog>
