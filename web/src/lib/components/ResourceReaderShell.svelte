<script lang="ts">
  // The page frame of a project and a yarn reader, so both read as one product: the shared wide
  // container, one gap for every stack of cards, and the print reset. Everything inside
  // (header, banners, photos, sections, history) is the reader's own.
  import type { Snippet } from "svelte";

  let {
    element = $bindable(null),
    labelledby,
    children,
  }: {
    element?: HTMLElement | null;
    labelledby?: string;
    children: Snippet;
  } = $props();
</script>

<article
  bind:this={element}
  class="reader reader-shell page-container page-container--wide"
  aria-labelledby={labelledby}
>
  {@render children()}
</article>

<style>
  /* One gap for every stack of cards: the page, the overview and the sections. */
  .reader-shell {
    --stack-gap: 1.25rem;
    display: grid;
    min-width: 0;
    gap: var(--stack-gap);
  }

  @media (max-width: 600px) {
    .reader-shell {
      --stack-gap: 1rem;
    }
  }

  @media print {
    .reader-shell {
      display: block;
      max-width: none;
      color: #111;
      background: #fff;
      font-size: 11pt;
    }

    :global(.desktop-rail),
    :global(.app-header),
    :global(.mobile-navigation),
    :global(.skip-link) {
      display: none !important;
    }

    :global(.app-shell) {
      display: block;
      min-height: 0;
    }

    :global(.content-main) {
      width: 100%;
      max-width: none;
      padding: 0;
    }
  }
</style>
