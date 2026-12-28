<script lang="ts">
  import { onMount, tick } from "svelte";
  import { resolve } from "$app/paths";
  import {
    appCardMode,
    isStandaloneDisplay,
    readAppCardDismissed,
    writeAppCardDismissed,
  } from "#lib/app-links.ts";
  import ActionLabel from "#lib/components/ActionLabel.svelte";
  import GetAppCard from "#lib/components/GetAppCard.svelte";
  import Button from "#lib/components/Button.svelte";
  import Mascot from "#lib/components/Mascot.svelte";
  import PageHeader from "#lib/components/PageHeader.svelte";
  import NavIcon from "#lib/components/NavIcon.svelte";
  import OwnerBadge from "#lib/components/OwnerBadge.svelte";
  import ScopeFilter from "#lib/components/ScopeFilter.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import { scopeFor } from "#lib/library-scope.svelte.ts";
  import { foreignOwner } from "#lib/owner.ts";
  import type { ProjectSummary } from "#lib/features/projects/project-api.ts";
  import type { YarnSummary } from "#lib/features/yarns/yarn-api.ts";
  import { session } from "#lib/session.svelte.ts";
  import ImportDraftCards from "#lib/features/imports/ImportDraftCards.svelte";
  import {
    loadFavoriteProjects,
    loadFavoriteYarns,
    loadOngoingProjects,
    loadRecentProjects,
  } from "./home-api";
  import { greetingFor, visitGreetingIndex } from "./greeting";
  import { homeSection } from "./home-section.svelte";
  import ActivityFeed from "./ActivityFeed.svelte";
  import ContinueCarousel from "./ContinueCarousel.svelte";

  const locale = $derived(session.data?.locale ?? "en");
  const userId = $derived(session.data?.user?.id ?? null);
  const owner = () => userId;

  // The scope is read synchronously inside each loader, so a change of the Mine/Everyone choice
  // reloads every section.
  const scope = () => scopeFor(session.data?.user);
  const favoriteProjects = homeSection(owner, (signal) =>
    loadFavoriteProjects(signal, scope()),
  );
  const favoriteYarns = homeSection(owner, (signal) =>
    loadFavoriteYarns(signal, scope()),
  );
  const recentProjects = homeSection(owner, (signal) =>
    loadRecentProjects(signal, scope()),
  );
  const ongoingProjects = homeSection(owner, (signal) =>
    loadOngoingProjects(signal, scope()),
  );

  const favoritesLoaded = $derived(
    favoriteProjects.status !== "loading" && favoriteYarns.status !== "loading",
  );
  const hasFavorites = $derived(
    favoriteProjects.items.length > 0 || favoriteYarns.items.length > 0,
  );

  // "Get the app" card: browser-only facts, so it stays hidden until mounted.
  let appCard = $state<"hidden" | "prominent" | "compact">("hidden");
  onMount(() => {
    appCard = appCardMode({
      userAgent: navigator.userAgent,
      standalone: isStandaloneDisplay(),
      dismissed: readAppCardDismissed(),
    });
  });

  // The dismissal is remembered as the exit starts; the card leaves the page once
  // it has flown off and the space below has collapsed.
  function dismissAppCard() {
    writeAppCardDismissed();
  }

  let dashboardEl = $state<HTMLElement>();
  async function appCardGone() {
    appCard = "hidden";
    await tick();
    // The card held focus; hand it to the page so keyboard users keep their place.
    dashboardEl?.focus({ preventScroll: true });
  }

  // A playful greeting for the time of day; the pick is made once per visit, so
  // re-renders and theme switches keep it.
  const greeting = $derived(
    t(greetingFor(new Date().getHours(), visitGreetingIndex()), locale),
  );

  const relative = $derived(
    new Intl.RelativeTimeFormat(locale, { numeric: "auto" }),
  );

  /** "today", "yesterday", "3 days ago", "2 weeks ago"... */
  function updatedAgo(value: string): string {
    const then = new Date(value);
    if (Number.isNaN(then.valueOf())) return "";
    const days = Math.round(
      (startOfDay(then) - startOfDay(new Date())) / 86_400_000,
    );
    if (days > -14) return relative.format(days, "day");
    if (days > -60) return relative.format(Math.round(days / 7), "week");
    return new Intl.DateTimeFormat(locale, { dateStyle: "medium" }).format(
      then,
    );
  }

  function startOfDay(date: Date): number {
    return new Date(
      date.getFullYear(),
      date.getMonth(),
      date.getDate(),
    ).valueOf();
  }
</script>

<svelte:head>
  <title>Stricknani · {t("Home", locale)}</title>
  <meta
    name="description"
    content={t("Your favorite projects and yarns, together.", locale)}
  />
</svelte:head>

<section
  bind:this={dashboardEl}
  tabindex="-1"
  class="home-dashboard page-container page-container--wide"
  aria-labelledby="home-title"
>
  <!-- The shared page header, with the mascot beside it in a reserved box (the same size on
       every screen, so nothing shifts when it settles). The logo stays in the app bar. -->
  <div class="home-greeting">
    <span class="home-greeting__mascot">
      <Mascot size={64} bob={true} roll={session.status === "loading"} />
    </span>
    <div class="home-greeting__header">
      <PageHeader title={greeting} titleId="home-title">
        {#snippet context()}
          <p>{t("What are we knitting today?", locale)}</p>
        {/snippet}
        {#snippet actions()}
          {#if userId !== null}
            <ScopeFilter {locale} variant="menu" />
          {/if}
        {/snippet}
      </PageHeader>
    </div>
  </div>

  {#if session.status === "loading"}
    <p class="home-status" role="status" aria-live="polite">
      {t("Loading your home…", locale)}
    </p>
  {:else if userId === null}
    <div class="home-signed-out">
      <p>{t("Sign in to see your favorite projects and yarns.", locale)}</p>
      <a
        class="ui-button ui-button--primary ui-button--md"
        href={resolve("/login")}
      >
        <ActionLabel icon="sign-in">{t("Sign in", locale)}</ActionLabel>
      </a>
    </div>
  {:else}
    <ImportDraftCards target="all" />

    <!-- 1. Pick up where you left off: the projects in progress, swipeable. -->
    <ContinueCarousel
      status={ongoingProjects.status}
      items={ongoingProjects.items}
      {locale}
      {updatedAgo}
      retry={ongoingProjects.retry}
    />

    <!-- 2. Favourites as photo tiles, or one hint while there are none. -->
    {#if favoritesLoaded && !hasFavorites && favoriteProjects.status === "ready" && favoriteYarns.status === "ready"}
      <p class="home-hint">
        <NavIcon name="favorite" />
        <span>{t("Tap ♥ on a project or yarn to keep it here.", locale)}</span>
      </p>
    {/if}
    {#each [{ id: "favorite-projects", title: t("Favorite projects", locale), section: favoriteProjects, kind: "project" as const, icon: "favorite" as const, href: `${resolve("/projects")}?favorite=true`, error: t("Favorite projects could not be loaded.", locale) }, { id: "favorite-yarns", title: t("Favorite yarns", locale), section: favoriteYarns, kind: "yarn" as const, icon: "yarns" as const, href: `${resolve("/yarns")}?favorite=true`, error: t("Favorite yarns could not be loaded.", locale) }] as group (group.id)}
      {#if group.section.status === "error"}
        <div class="home-error" role="alert">
          <p>{group.error}</p>
          <Button icon="reset" onclick={group.section.retry}>
            {t("Try again", locale)}
          </Button>
        </div>
      {:else if group.section.status === "loading"}
        {@render sectionSkeleton()}
      {:else if group.section.items.length > 0}
        <section class="home-section" aria-labelledby={`${group.id}-title`}>
          <div class="home-section__heading">
            <h2 id={`${group.id}-title`} class="home-heading">
              <span
                class="heading-badge"
                data-tone={group.kind === "project" ? "home" : "yarns"}
              >
                <NavIcon name={group.icon} />
              </span>{group.title}
            </h2>
            <a class="see-all" href={group.href}>
              {t("See all", locale)}<NavIcon name="next" />
            </a>
          </div>
          {@render tiles(
            group.section.items,
            group.kind,
            group.kind === "yarn" ? 1 : 0,
            group.title,
          )}
        </section>
      {/if}
    {/each}

    <!-- 3. Recently updated projects, as photo tiles like the favourites. -->
    {#if recentProjects.status === "loading"}
      {@render sectionSkeleton()}
    {:else if recentProjects.items.length > 0}
      <section class="home-section" aria-labelledby="recent-projects-title">
        <div class="home-section__heading">
          <h2 id="recent-projects-title" class="home-heading">
            <span class="heading-badge" data-tone="projects">
              <NavIcon name="projects" />
            </span>{t("Recent projects", locale)}
          </h2>
          <a class="see-all" href={resolve("/projects")}>
            {t("See all", locale)}<NavIcon name="next" />
          </a>
        </div>
        {@render tiles(
          recentProjects.items,
          "project",
          2,
          t("Recent projects", locale),
        )}
      </section>
    {/if}

    <!-- 4. What changed lately, newest first. -->
    <ActivityFeed ownerId={userId} {locale}>
      {#snippet seeAll()}
        <a class="see-all" href={resolve("/activity")}>
          {t("See all", locale)}<NavIcon name="next" />
        </a>
      {/snippet}
    </ActivityFeed>

    {#if appCard !== "hidden"}
      <GetAppCard
        {locale}
        variant={appCard}
        ondismiss={dismissAppCard}
        ongone={appCardGone}
      />
    {/if}
  {/if}
</section>

<!-- Holds the place of a section (heading and one row of tiles) while it loads, so the sections
     below do not jump when the data arrives. -->
{#snippet sectionSkeleton()}
  <section class="home-section" aria-hidden="true">
    <div class="home-section__heading">
      <span class="skeleton-heading"></span>
    </div>
    <ul class="tile-grid">
      {#each [0, 1, 2] as tile (tile)}
        <li class="tile tile--skeleton">
          <span class="tile__image"></span>
          <span class="skeleton-name"></span>
        </li>
      {/each}
    </ul>
  </section>
{/snippet}

<!-- Photo tiles of the favourites and the recent projects; the tint cycles per section. -->
{#snippet tiles(
  items: (ProjectSummary | YarnSummary)[],
  kind: "project" | "yarn",
  tintOffset: number,
  label: string,
)}
  <ul class="tile-grid" aria-label={label}>
    {#each items as item, index (item.id)}
      {const foreign = $derived(foreignOwner(item.owner, userId))}
      <li>
        <a
          class="tile"
          data-tint={(index + tintOffset) % 3}
          href={kind === "project"
            ? resolve("/projects/[id]", { id: String(item.id) })
            : resolve("/yarns/[id]", { id: String(item.id) })}
        >
          <span class="tile__image">
            {#if item.preview_url}
              <img src={item.preview_url} alt="" loading="lazy" />
            {:else}
              <NavIcon name={kind === "project" ? "projects" : "yarns"} />
            {/if}
          </span>
          {#if foreign}
            <span class="owner-corner">
              <OwnerBadge owner={foreign} {locale} compact />
            </span>
          {/if}
          <span class="tile__name">{item.name}</span>
        </a>
      </li>
    {/each}
  </ul>
{/snippet}

<style>
  .owner-corner {
    position: absolute;
    inset-block-start: 0.4rem;
    inset-inline-start: 0.4rem;
    display: flex;
    max-width: calc(100% - 0.8rem);
  }

  .home-dashboard:focus {
    outline: none;
  }

  .home-dashboard {
    display: grid;
    /* minmax(0, 1fr), not the implicit auto column: the swipeable rows would otherwise size the
       page to their full width and give it a horizontal scrollbar. */
    grid-template-columns: minmax(0, 1fr);
    min-width: 0;
    gap: 1.75rem;
    padding-top: 0.5rem;
  }

  .home-greeting {
    display: flex;
    align-items: center;
    gap: 0.75rem;
  }

  .home-greeting__mascot {
    display: inline-flex;
    flex: none;
    width: 64px;
    height: 64px;
    align-items: center;
    justify-content: center;
  }

  .home-greeting__header {
    min-width: 0;
    flex: 1;
  }

  .skeleton-heading,
  .skeleton-name,
  .tile--skeleton .tile__image {
    display: block;
    background: var(--surface-raised);
  }

  .skeleton-heading {
    width: 12rem;
    max-width: 60%;
    height: 1.9rem;
    border-radius: 999px;
  }

  .skeleton-name {
    width: 70%;
    height: 1.15rem;
    border-radius: 999px;
  }

  .home-heading {
    display: flex;
    align-items: center;
    gap: 0.6rem;
    margin: 0;
    font-size: 1.35rem;
    line-height: 1.3;
  }
  .heading-badge {
    --tone: var(--tone-home);
    --tone-wash: var(--tone-home-wash);
    display: grid;
    width: 1.9rem;
    height: 1.9rem;
    flex: none;
    place-items: center;
    border-radius: 50%;
    color: var(--tone);
    background: var(--tone-wash);
  }
  .heading-badge[data-tone="yarns"] {
    --tone: var(--tone-yarns);
    --tone-wash: var(--tone-yarns-wash);
  }
  .heading-badge[data-tone="projects"] {
    --tone: var(--tone-projects);
    --tone-wash: var(--tone-projects-wash);
  }
  .heading-badge :global(svg) {
    width: 1.1rem;
    height: 1.1rem;
  }

  .home-section {
    display: grid;
    min-width: 0;
    gap: 0.7rem;
  }

  .home-section__heading {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 0.75rem;
  }

  .see-all {
    display: inline-flex;
    flex: none;
    align-items: center;
    gap: 0.15rem;
    min-height: 44px;
    color: var(--accent-strong);
    padding-inline: 0.5rem;
    font-size: 0.95rem;
    font-weight: 800;
    text-decoration: none;
  }
  .see-all:hover,
  .see-all:focus-visible {
    text-decoration: underline;
    text-underline-offset: 0.18em;
  }
  .see-all :global(svg) {
    width: 1rem;
    height: 1rem;
  }

  .tile-grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(8.5rem, 1fr));
    gap: 0.9rem;
    margin: 0;
    padding: 0;
    list-style: none;
  }
  .tile {
    position: relative;
    display: grid;
    gap: 0.45rem;
    color: var(--ink);
    text-decoration: none;
  }
  .tile__image {
    display: grid;
    aspect-ratio: 1;
    place-items: center;
    overflow: hidden;
    border-radius: var(--radius-md);
    color: var(--on-primary-container);
    background: var(--primary-container);
    transition: transform 200ms cubic-bezier(0.3, 1.6, 0.5, 1);
  }
  .tile[data-tint="1"] .tile__image {
    color: var(--on-lagoon-container);
    background: var(--lagoon-container);
  }
  .tile[data-tint="2"] .tile__image {
    color: var(--on-marigold-container);
    background: var(--marigold-container);
  }
  .tile:hover .tile__image {
    transform: translateY(-3px) rotate(-1.5deg);
  }
  .tile:active .tile__image {
    transform: scale(0.96);
  }
  .tile__image img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .tile__image :global(svg) {
    width: 2rem;
    height: 2rem;
  }
  .tile__name {
    overflow: hidden;
    font-size: 0.95rem;
    font-weight: 800;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .home-hint {
    display: flex;
    align-items: center;
    gap: 0.55rem;
    margin: 0;
    border-radius: var(--radius-xs);
    padding: 0.75rem 1rem;
    color: var(--ink-muted);
    background: var(--surface);
    font-size: 0.92rem;
  }
  .home-hint :global(svg) {
    flex: none;
    width: 1.1rem;
    height: 1.1rem;
    color: var(--accent-strong);
  }

  .home-status {
    display: flex;
    align-items: center;
    gap: 0.75rem;
    margin: 0;
    color: var(--ink-muted);
    font-weight: 700;
  }
  .home-error,
  .home-signed-out {
    display: flex;
    min-width: 0;
    align-items: center;
    flex-wrap: wrap;
    gap: 0.7rem;
  }
  .home-error p,
  .home-signed-out p {
    margin: 0;
  }

  @media (prefers-reduced-motion: reduce) {
    .tile__image {
      transition: none;
    }
    .tile:hover .tile__image {
      transform: none;
    }
  }
</style>
