<script lang="ts">
  import AccountSettings from "#lib/features/account/AccountSettings.svelte";
</script>

<!-- Settings-type pages keep a narrow measure but start on the same left edge as the lists.
     AccountSettings centres itself; until its owner changes that, undo it here. -->
<div class="account-route">
  <AccountSettings />
</div>

<style>
  .account-route :global(.account-page) {
    max-width: var(--content-narrow);
    margin-inline: 0;
  }
</style>
