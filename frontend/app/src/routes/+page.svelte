<script lang="ts">
  import { goto } from '$app/navigation';
  import { auth } from '$lib/state/auth.svelte';
  $effect(() => { goto(auth.isAuthenticated ? '/dashboard' : '/login', { replaceState: true }); });
</script>
