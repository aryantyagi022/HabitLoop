<script lang="ts">
  import type { Snippet } from 'svelte';
  let { label, error, children }: { label: string; error?: string; children: Snippet } = $props();
</script>

<label class="field">
  <span>{label}</span>
  {@render children()}
  {#if error}<small class="err">{error}</small>{/if}
</label>
