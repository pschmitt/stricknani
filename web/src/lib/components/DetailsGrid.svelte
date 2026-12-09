<script module lang="ts">
  import type { NavIconName } from "#lib/components/NavIcon.svelte";

  /** One fact of a reader's details card: plain text, trusted server HTML or a date. */
  export interface DetailItem {
    label: string;
    icon: NavIconName;
    text?: string | null;
    /** Sanitized HTML from the server (the stitch sample). */
    html?: string | null;
    /** Shown as `text` inside a `<time>` element. */
    datetime?: string;
  }
</script>

<script lang="ts">
  // The facts of a project or a yarn as one grid, shared by both readers: the same columns,
  // the label (muted, with its glyph) above the value, values aligned to the left.
  import LabelIcon from "#lib/components/LabelIcon.svelte";

  let {
    items,
    textSizeClass = "",
  }: { items: DetailItem[]; textSizeClass?: string } = $props();

  const shown = $derived(
    items.filter((item) => Boolean(item.html) || Boolean(item.text)),
  );
</script>

{#if shown.length}
  <dl class={["details-grid", textSizeClass].filter(Boolean).join(" ")}>
    {#each shown as item (item.label)}
      <div>
        <dt><LabelIcon name={item.icon} />{item.label}</dt>
        <dd>
          {#if item.html}
            <div class="details-grid__rich">{@html item.html}</div>
          {:else if item.datetime}
            <time datetime={item.datetime}>{item.text}</time>
          {:else}
            {item.text}
          {/if}
        </dd>
      </div>
    {/each}
  </dl>
{/if}

<style>
  .details-grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(15rem, 1fr));
    align-content: start;
    gap: 0.65rem 1.5rem;
    min-width: 0;
    margin: 0;
  }

  .details-grid > div {
    display: grid;
    min-width: 0;
    align-content: start;
    gap: 0.15rem;
    border-bottom: 1px solid var(--line);
    padding: 0.35rem 0 0.7rem;
  }

  dt {
    color: var(--ink-muted);
    font-size: 0.87em;
  }

  dd {
    margin: 0;
    overflow-wrap: anywhere;
    font-weight: 570;
    text-align: left;
  }

  .details-grid__rich :global(:first-child) {
    margin-top: 0;
  }

  .details-grid__rich :global(:last-child) {
    margin-bottom: 0;
  }
</style>
