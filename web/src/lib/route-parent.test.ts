import { describe, expect, it } from "vitest";
import { routeParent } from "./route-parent";

describe("routeParent", () => {
  it.each([
    ["/app/imports", "/app", "/app/create"],
    ["/app/imports/preview", "/app", "/app/imports"],
    ["/app/imports/preview/42", "/app", "/app/imports"],
    ["/app/projects/new", "/app", "/app/projects"],
    ["/app/projects/42", "/app", "/app/projects"],
    ["/app/projects/42/edit", "/app", "/app/projects/42"],
    ["/app/yarns/new", "/app", "/app/yarns"],
    ["/app/yarns/17", "/app", "/app/yarns"],
    ["/app/yarns/17/edit", "/app", "/app/yarns/17"],
    ["/app/activity", "/app", "/app/more"],
    ["/app/privacy", "/app", "/app/about"],
    ["/app/about", "/app", "/app/more"],
    ["/app/backups", "/app", "/app/more"],
    ["/app/trash", "/app", "/app/more"],
    ["/app/admin/audit/123", "/app", "/app/admin/audit"],
    ["/app/admin/resources/projects/42", "/app", "/app/admin/audit"],
    ["/workspace/projects/42/edit", "/workspace/", "/workspace/projects/42"],
    ["/projects/42/edit", "", "/projects/42"],
  ])("maps %s under base %s to %s", (pathname, basePath, expected) => {
    expect(routeParent(pathname, basePath)).toBe(expected);
  });

  it.each([
    ["/app/projects/42", "home", "/app/"],
    ["/app/yarns/17", "home", "/app/"],
    ["/app/projects/42", "activity", "/app/activity"],
    ["/app/yarns/17", "activity", "/app/activity"],
    ["/app/projects/42", "https://example.invalid", "/app/projects"],
    ["/app/projects/42/edit", "home", "/app/projects/42"],
    ["/app/projects/new", "home", "/app/projects"],
  ])(
    "uses an activity source for %s only when safe",
    (pathname, source, expected) => {
      expect(routeParent(pathname, "/app", source)).toBe(expected);
    },
  );

  it.each([
    ["/app", "/app"],
    ["/app/projects", "/app"],
    ["/app/yarns", "/app"],
    ["/app/admin/audit", "/app"],
    ["/app/admin/resources/projects", "/app"],
    ["/app/unknown/42", "/app"],
    ["/application/projects/42", "/app"],
    ["/app/projects/42/unknown", "/app"],
  ])("has no parent for unmapped route %s", (pathname, basePath) => {
    expect(routeParent(pathname, basePath)).toBeNull();
  });

  it.each([
    ["/app/create", "/app/more"],
    ["/app/categories", "/app/more"],
    ["/app/gauge", "/app/more"],
    ["/app/account", "/app/more"],
    ["/app/delete-account", "/app/more"],
    ["/app/admin/users", "/app/more"],
    ["/app/admin/audit", "/app/more"],
    ["/app/admin/backups", "/app/more"],
    ["/app/admin/audit/123", "/app/admin/audit"],
    ["/app/projects/42", "/app/projects"],
  ])("on a phone maps %s to %s", (pathname, expected) => {
    expect(routeParent(pathname, "/app", null, true)).toBe(expected);
  });

  it.each([["/app/more"], ["/app/projects"], ["/app/yarns"], ["/app"]])(
    "keeps the top-level section %s chevron-free on a phone",
    (pathname) => {
      expect(routeParent(pathname, "/app", null, true)).toBeNull();
    },
  );

  it("leaves the pages reached from the rail without a parent on a wide screen", () => {
    for (const pathname of ["/app/categories", "/app/gauge", "/app/account"])
      expect(routeParent(pathname, "/app")).toBeNull();
  });
});
