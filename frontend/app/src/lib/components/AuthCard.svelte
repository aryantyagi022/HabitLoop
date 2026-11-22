<script lang="ts">
  let { title, subtitle, children } = $props();
</script>

<div class="auth">
  <div class="logo"><img src="/favicon.svg" alt="" width="40" height="40" /><b>HabitLoop</b></div>
  <div class="card">
    <h1>{title}</h1>
    <p class="lead">{subtitle}</p>
    {@render children()}
  </div>
</div>

<style>
  .auth { width: min(460px, 100%); }
  .logo { display: flex; align-items: center; gap: 0.6rem; justify-content: center; font-size: 1.4rem; margin-bottom: 1.25rem; }
  .card { padding: 1.75rem; box-shadow: 0 10px 40px rgba(15, 23, 42, 0.08); }
</style>
