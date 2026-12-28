<script lang="ts">
  import EmptyArt from "#lib/components/EmptyArt.svelte";
  import { goto } from "$app/navigation";
  import { resolve } from "$app/paths";
  import { page } from "$app/state";
  import ActionLabel from "#lib/components/ActionLabel.svelte";
  import Button from "#lib/components/Button.svelte";
  import CreateFab from "#lib/components/CreateFab.svelte";
  import LibrarySearch from "#lib/components/LibrarySearch.svelte";
  import PageHeader from "#lib/components/PageHeader.svelte";
  import NavIcon from "#lib/components/NavIcon.svelte";
  import LibraryCard from "#lib/components/LibraryCard.svelte";
  import LibraryGrid from "#lib/components/LibraryGrid.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import FilterChip from "#lib/components/FilterChip.svelte";
  import FilterChipRow from "#lib/components/FilterChipRow.svelte";
  import OwnerFilterChips from "#lib/components/OwnerFilterChips.svelte";
  import FiltersDialog from "#lib/components/FiltersDialog.svelte";
  import FilterSection from "#lib/components/FilterSection.svelte";
  import { formatDate } from "#lib/format.ts";
  import {
    createLibraryLoader,
    createScopedOptions,
  } from "#lib/library-loader.svelte.ts";
  import type { LibraryScope } from "#lib/library-scope.svelte.ts";
  import { listOwners } from "#lib/owner-filter.ts";
  import { trashDaysLeft } from "#lib/trash-filter.ts";
  import {
    applyProjectSuggestion,
    loadFilterSuggestions,
    type FilterSuggestion,
  } from "#lib/search-suggestions.ts";
  import type { ResourceOwner } from "#lib/owner.ts";
  import { foreignOwner } from "#lib/owner.ts";
  import { session } from "#lib/session.svelte.ts";
  import ImportDraftCards from "#lib/features/imports/ImportDraftCards.svelte";
  import {
    filtersFromSearch,
    listCategories,
    listProjects,
    listProjectTags,
    setProjectFavorite,
    searchFromFilters,
    type ProjectFilters,
    type ProjectSummary,
  } from "./project-api";

  let filters = $state<ProjectFilters>(filtersFromSearch(""));
  let searchText = $state("");

  const locale = $derived(session.data?.locale ?? "en");
  const userId = $derived(session.data?.user?.id ?? null);
  // Administrators always list everybody's projects; the owner filter narrows them.
  const scope = $derived(session.data?.user?.is_admin ? "all" : "mine");

  // The page: refetched on every query change, previous cards stay while it loads.
  const library = createLibraryLoader<ProjectSummary>({
    userId: () => userId,
    scope: () => scope,
    search: () => page.url.search.slice(1),
    list: (search, signal, currentScope) =>
      listProjects(search, signal, { scope: currentScope as LibraryScope }),
    signedOutMessage: () => t("Sign in to view your projects.", locale),
    failedMessage: () => t("The project list could not be loaded.", locale),
  });
  const items = $derived(library.items);

  // The filter options: loaded once per user and scope, not per query.
  const optionsKey = $derived(userId === null ? null : `${userId}:${scope}`);
  const categoryOptions = createScopedOptions(
    () => optionsKey,
    async (signal) =>
      (await listCategories(signal)).map((category) => category.name),
    [] as string[],
  );
  const ownerOptions = createScopedOptions(
    () => optionsKey,
    (signal) => listOwners("projects", signal, scope as LibraryScope),
    [] as ResourceOwner[],
  );
  const tagOptions = createScopedOptions(
    () => optionsKey,
    async (signal) =>
      (await listProjectTags(signal, scope as LibraryScope)).map(
        ({ tag }) => tag,
      ),
    [] as string[],
  );
  const owners = $derived(ownerOptions.value);

  const hasFilters = $derived(
    Boolean(
      filters.query ||
      filters.category ||
      filters.tag ||
      filters.favorite ||
      filters.status ||
      filters.owner ||
      filters.trashed,
    ),
  );
  const statusFilters = $derived([
    { value: "in_progress" as const, label: t("Project in progress", locale) },
    { value: "done" as const, label: t("Done", locale) },
  ]);
  const categories = $derived(
    [
      ...new Set([
        ...categoryOptions.value,
        ...items.flatMap((item) => (item.category ? [item.category] : [])),
      ]),
    ].sort((left, right) => left.localeCompare(right, locale)),
  );
  const allFilterSelected = $derived(
    !filters.category &&
      !filters.tag &&
      !filters.favorite &&
      !filters.status &&
      !filters.owner &&
      !filters.trashed,
  );
  // Owner, category and tag live in the Filters dialog; its button counts them.
  const dialogFilterCount = $derived(
    (filters.owner ? 1 : 0) +
      (filters.category ? 1 : 0) +
      (filters.tag ? 1 : 0),
  );
  const availableCategories = $derived(
    filters.category && !categories.includes(filters.category)
      ? [filters.category, ...categories]
      : categories,
  );
  const availableTags = $derived.by(() => {
    const unique = new Map<string, string>();
    for (const tag of [
      filters.tag,
      ...tagOptions.value,
      ...items.flatMap((item) => item.tags),
    ]) {
      const normalized = tag.trim().toLocaleLowerCase(locale);
      if (normalized && !unique.has(normalized)) unique.set(normalized, tag);
    }
    return [...unique.values()].sort((left, right) =>
      left.localeCompare(right, locale),
    );
  });

  $effect(() => {
    const nextFilters = filtersFromSearch(page.url.search);
    filters = nextFilters;
  });

  function applyFilters(next: ProjectFilters, replaceState = false) {
    const search = searchFromFilters({
      ...next,
      query: searchText.trim(),
      page: 1,
    });
    void goto(`${resolve("/projects")}${search ? `?${search}` : ""}`, {
      replace: replaceState,
      reset: false,
    });
  }

  // Typing offers matching filters (tags, categories, status, owners for administrators,
  // Trash): picking one applies it, as the filter pills do, and drops the typed text.
  const suggestionConfig = $derived({
    load: (query: string, signal: AbortSignal) =>
      loadFilterSuggestions("projects", query, locale, signal, {
        trashed: filters.trashed === "only",
        owner: filters.owner,
      }),
    select: (suggestion: FilterSuggestion) => {
      searchText = "";
      applyFilters(applyProjectSuggestion(filters, suggestion.action));
    },
    groupLabels: {
      tags: t("Tags", locale),
      categories: t("Categories", locale),
      status: t("Status", locale),
      owners: t("Owner", locale),
      other: t("More filters", locale),
    },
    listLabel: t("Filter suggestions", locale),
    announce: (count: number) =>
      count === 1
        ? t("1 filter suggestion", locale)
        : t("{count} filter suggestions", locale).replace(
            "{count}",
            String(count),
          ),
  });

  function applyQuery(query: string) {
    searchText = query;
    applyFilters({ ...filters, query }, true);
  }

  function clearFilters() {
    searchText = "";
    applyFilters({
      query: "",
      category: "",
      tag: "",
      favorite: false,
      status: "",
      owner: "",
      trashed: "",
      page: 1,
    });
  }

  function clearBrowseFilters() {
    applyFilters({
      ...filters,
      category: "",
      tag: "",
      favorite: false,
      status: "",
      owner: "",
      trashed: "",
    });
  }

  function changePage(nextPage: number) {
    const query = searchText.trim();
    const search = searchFromFilters({
      ...filters,
      query,
      page: query !== filters.query ? 1 : nextPage,
    });
    void goto(`${resolve("/projects")}${search ? `?${search}` : ""}`, {
      reset: false,
    });
  }

  let favoriteBusyIds = $state<number[]>([]);

  async function toggleFavorite(item: ProjectSummary) {
    const currentSession = session.data;
    if (!currentSession?.user || favoriteBusyIds.includes(item.id)) return;
    const ownerId = currentSession.user.id;
    const generation = library.generation;
    const favorite = !item.is_favorite;
    favoriteBusyIds = [...favoriteBusyIds, item.id];
    try {
      await setProjectFavorite(item.id, favorite, currentSession);
      library.update(generation, (current) =>
        current.map((entry) =>
          entry.id === item.id ? { ...entry, is_favorite: favorite } : entry,
        ),
      );
    } catch (error) {
      // The user or scope changed meanwhile: the failure belongs to a list that is gone.
      if (
        session.data?.user?.id !== ownerId ||
        generation !== library.generation
      )
        return;
      library.setError(
        error instanceof Error
          ? error.message
          : t("The favorite could not be updated.", locale),
      );
    } finally {
      favoriteBusyIds = favoriteBusyIds.filter((id) => id !== item.id);
    }
  }
</script>

<svelte:head>
  <title>Stricknani · {t("Projects", locale)}</title>
  <meta
    name="description"
    content={t("Browse and find your knitting projects.", locale)}
  />
</svelte:head>

<section
  class="library page-container page-container--wide"
  aria-labelledby="library-title"
>
  <PageHeader title={t("Projects", locale)} titleId="library-title">
    {#snippet actions()}
      <a
        class="ui-button ui-button--primary ui-button--md desktop-create"
        href={resolve("/projects/new")}
      >
        <ActionLabel icon="add">{t("New project", locale)}</ActionLabel>
      </a>
    {/snippet}
  </PageHeader>

  <ImportDraftCards target="project" />

  <LibrarySearch
    query={filters.query}
    queryLabel={t("Search your projects", locale)}
    placeholder={t("Search", locale)}
    removeFilterLabel={t("Remove filter", locale)}
    onquerydraft={(query) => (searchText = query)}
    onquerycommit={applyQuery}
    suggestions={suggestionConfig}
  />

  <FilterChipRow label={t("Filter", locale)} testid="project-filter-pills">
    <FiltersDialog
      {locale}
      count={dialogFilterCount}
      testid="project-filters"
      onclear={() =>
        applyFilters({ ...filters, owner: "", category: "", tag: "" })}
    >
      <FilterSection title={t("Owner", locale)} testid="project-filters-owner">
        <OwnerFilterChips
          choice={filters.owner}
          {owners}
          {locale}
          kind="project"
          onselect={(owner) => applyFilters({ ...filters, owner })}
        />
      </FilterSection>
      {#if availableCategories.length}
        <FilterSection
          title={t("Category", locale)}
          testid="project-filters-category"
        >
          {#each availableCategories as category (category)}
            <FilterChip
              label={category}
              selected={filters.category === category}
              testid="project-filter-category"
              onclick={() =>
                applyFilters({
                  ...filters,
                  category: filters.category === category ? "" : category,
                })}
            />
          {/each}
        </FilterSection>
      {/if}
      {#if availableTags.length}
        <FilterSection title={t("Tags", locale)} testid="project-filters-tags">
          {#each availableTags as tag (tag)}
            {const tagSelected = $derived(
              filters.tag.toLocaleLowerCase(locale) ===
                tag.toLocaleLowerCase(locale),
            )}
            <FilterChip
              label={tag}
              selected={tagSelected}
              testid="project-filter-tag"
              onclick={() =>
                applyFilters({ ...filters, tag: tagSelected ? "" : tag })}
            >
              {#snippet leading()}<NavIcon name="categories" />{/snippet}
            </FilterChip>
          {/each}
        </FilterSection>
      {/if}
    </FiltersDialog>
    <FilterChip
      label={t("All", locale)}
      selected={allFilterSelected}
      testid="project-filter-all"
      onclick={clearBrowseFilters}
    />
    <FilterChip
      label={t("Favorites only", locale)}
      selected={filters.favorite}
      testid="project-filter-favorites"
      onclick={() => applyFilters({ ...filters, favorite: !filters.favorite })}
    />
    {#each statusFilters as option (option.value)}
      <FilterChip
        label={option.label}
        selected={filters.status === option.value}
        testid={`project-filter-status-${option.value}`}
        onclick={() =>
          applyFilters({
            ...filters,
            status: filters.status === option.value ? "" : option.value,
          })}
      />
    {/each}
    <FilterChip
      label={t("Trash", locale)}
      selected={filters.trashed === "only"}
      testid="project-filter-trash"
      onclick={() =>
        applyFilters({
          ...filters,
          trashed: filters.trashed === "only" ? "" : "only",
        })}
    />
  </FilterChipRow>

  {#if library.error}
    <div class="notice-error" role="alert">
      <p>{library.error}</p>
      <Button icon="reset" onclick={() => library.reload()}>
        {t("Try again", locale)}
      </Button>
    </div>
  {/if}

  {#if library.status === "loading"}
    <LibraryGrid busy>
      {#each [1, 2, 3] as skeleton (skeleton)}
        <div class="library-skeleton" aria-hidden="true">
          <span></span><i></i><i></i>
        </div>
      {/each}
    </LibraryGrid>
  {:else if library.status === "ready" && items.length === 0}
    <div class="empty-state" aria-live="polite">
      <EmptyArt icon="projects" tone="projects" />
      {#if hasFilters}
        <h2>{t("No projects match those filters.", locale)}</h2>
        <p>{t("Try a different name, category, or tag.", locale)}</p>
        <Button variant="secondary" icon="reset" onclick={clearFilters}>
          {t("Clear filters", locale)}
        </Button>
      {:else}
        <h2>{t("Nothing on the needles yet", locale)}</h2>
        <p>
          {t(
            "Start with one project to keep its pattern and progress together.",
            locale,
          )}
        </p>
      {/if}
    </div>
  {:else if library.status === "ready"}
    <LibraryGrid refreshing={library.refreshing}>
      {#each items as item (item.id)}
        <LibraryCard
          class="project-card"
          kind="project"
          href={`${resolve("/projects")}/${item.id}`}
          imageUrl={item.preview_url}
          name={item.name}
          meta={item.category}
          updated={`${t("Updated", locale)} ${formatDate(item.updated_at, locale, "short")}`}
          chips={item.tags}
          status={item.status}
          trashDaysLeft={trashDaysLeft(item)}
          owner={foreignOwner(item.owner, userId)}
          favorite={item.is_favorite}
          favoriteBusy={favoriteBusyIds.includes(item.id)}
          {locale}
          onfavorite={() => toggleFavorite(item)}
        />
      {/each}
    </LibraryGrid>
    {#if library.meta.page > 1 || library.meta.has_more}
      <nav class="pagination" aria-label={t("Project pages", locale)}>
        <Button
          variant="secondary"
          icon="previous"
          disabled={library.meta.page <= 1}
          onclick={() => changePage(library.meta.page - 1)}
        >
          {t("Previous", locale)}
        </Button>
        <span>{t("Page", locale)} {library.meta.page}</span>
        <Button
          variant="secondary"
          icon="next"
          disabled={!library.meta.has_more}
          onclick={() => changePage(library.meta.page + 1)}
        >
          {t("Next", locale)}
        </Button>
      </nav>
    {/if}
  {/if}

  <CreateFab
    href={resolve("/projects/new")}
    label={t("New project", locale)}
    testId="create-fab-project"
  />
</section>

<style>
  .library {
    display: grid;
    gap: 0.85rem;
    min-width: 0;
    container-type: inline-size;
  }

  .desktop-create {
    min-height: 44px;
  }

  .notice-error {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.8rem;
    border: 1px solid color-mix(in srgb, var(--danger) 35%, transparent);
    border-radius: var(--radius-xs);
    padding: 0.75rem 0.9rem;
    color: var(--danger);
    background: color-mix(in srgb, var(--danger) 7%, var(--surface));
  }

  .notice-error p {
    margin: 0;
  }

  .pagination {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 0.75rem;
    padding-block: 0.4rem;
  }

  .pagination span {
    color: var(--ink-muted);
    font-size: 0.88rem;
  }

  .library-skeleton {
    display: grid;
    min-height: 72px;
    grid-template-columns: 64px minmax(0, 1fr);
    align-items: center;
    gap: 0.4rem 0.8rem;
    border-bottom: 1px solid var(--line);
  }

  .library-skeleton span {
    grid-row: span 2;
    width: 64px;
    aspect-ratio: 4 / 3;
    border-radius: 10px;
    background: var(--surface-raised);
  }

  .library-skeleton i {
    display: block;
    width: 70%;
    height: 0.7rem;
    border-radius: 999px;
    background: var(--surface-raised);
  }

  .library-skeleton i:last-child {
    width: 42%;
  }

  @container library-grid (min-width: 720px) {
    .library-skeleton {
      min-height: 0;
      grid-template-columns: 1fr;
      border: 1px solid var(--line);
      border-radius: 16px;
      padding-bottom: 1.1rem;
      overflow: hidden;
    }

    .library-skeleton span {
      grid-row: auto;
      width: 100%;
      border-radius: 0;
    }

    .library-skeleton i {
      margin-inline: 1.05rem;
    }
  }

  @media (max-width: 640px) {
    .desktop-create {
      display: none;
    }

    /* Room under the last card for the floating create button. */
    .library {
      padding-bottom: 5.5rem;
    }
  }
</style>
