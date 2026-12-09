<script lang="ts">
  import UserSentence from "#lib/components/UserSentence.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import type { ResourceOwner } from "#lib/owner.ts";
  import { personUser } from "#lib/user-label.ts";

  /**
   * An administrator's view of someone else's project or yarn: whose it is (with their
   * picture) and that changes are saved there and audited. Android shows the same banner.
   */
  let {
    kind,
    owner,
    locale = "en",
  }: {
    kind: "project" | "yarn";
    owner: ResourceOwner;
    locale?: "en" | "de";
  } = $props();

  const title = $derived(
    kind === "project"
      ? t("{name}'s project", locale)
      : t("{name}'s yarn", locale),
  );
  const users = $derived({ name: personUser(owner) });
  const detail = $derived(
    kind === "project"
      ? t(
          "Your changes are saved to their project and recorded in the audit log.",
          locale,
        )
      : t(
          "Your changes are saved to their yarn and recorded in the audit log.",
          locale,
        ),
  );
</script>

<!-- One compact line: whose it is. The explanation stays reachable as a tooltip and for
     screen readers, but no longer pushes the first photo down. -->
<p
  class="foreign-banner"
  role="note"
  title={detail}
  data-testid="foreign-owner-banner"
>
  <strong class="foreign-banner__who">
    <UserSentence template={title} {users} {locale} size="inline" />
  </strong>
  <span class="foreign-banner__detail">{detail}</span>
</p>

<style>
  .foreign-banner {
    display: inline-flex;
    max-width: 100%;
    align-items: center;
    justify-self: start;
    gap: 0.5rem;
    margin: 0;
    border: 1px solid color-mix(in srgb, var(--accent-strong) 35%, var(--line));
    border-radius: 999px;
    padding: 0.25rem 0.75rem;
    color: var(--ink);
    background: var(--accent-wash);
    line-height: 1.3;
  }

  .foreign-banner__who {
    min-width: 0;
    font-size: 0.88rem;
    font-weight: 750;
  }

  .foreign-banner__detail {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip-path: inset(50%);
    white-space: nowrap;
  }
</style>
