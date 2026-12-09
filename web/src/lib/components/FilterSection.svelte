<script lang="ts">
  // One titled group of chips inside the FiltersDialog (Owner, Category, Tags).
  import type { Snippet } from "svelte";

  interface Props {
    title: string;
    testid?: string;
    children: Snippet;
  }

  let { title, testid, children }: Props = $props();
  const headingId = $props.id();
</script>

<section
  class="filter-section"
  aria-labelledby={headingId}
  data-testid={testid}
>
  <h3 id={headingId}>{title}</h3>
  <div class="filter-section__chips">{@render children()}</div>
</section>

<style>
  .filter-section {
    display: grid;
    gap: 0.55rem;
  }

  h3 {
    margin: 0;
    color: var(--ink-muted);
    font-family: var(--font-body);
    font-size: 0.85rem;
    font-weight: 700;
    letter-spacing: 0.02em;
  }

  .filter-section__chips {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
  }
</style>
