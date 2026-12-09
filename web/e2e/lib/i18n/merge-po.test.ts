import { describe, expect, it } from "vitest";

// @ts-ignore -- untyped .mjs module
import { parsePo } from "../../../scripts/i18n/catalog.mjs";
// @ts-ignore -- untyped .mjs module
import { mergeCatalogs } from "../../../scripts/i18n/merge-po.mjs";

function po(entries: Record<string, string>) {
  const body = Object.entries(entries)
    .map(
      ([id, str]) =>
        `msgid ${JSON.stringify(id)}\nmsgstr ${JSON.stringify(str)}\n`,
    )
    .join("\n");
  return parsePo(
    `msgid ""\nmsgstr ""\n"Content-Type: text/plain; charset=utf-8\\n"\n\n${body}`,
    {
      locale: "de",
    },
  );
}

function strings(catalog: { messages: Map<string, { string: string }> }) {
  return Object.fromEntries(
    [...catalog.messages].filter(([id]) => id).map(([id, m]) => [id, m.string]),
  );
}

describe("mergeCatalogs", () => {
  it("keeps strings added on both sides", () => {
    const base = po({ Save: "Speichern" });
    const ours = po({ Save: "Speichern", Undo: "Rückgängig" });
    const theirs = po({ Save: "Speichern", "Try again": "Erneut versuchen" });

    const { catalog, conflicts } = mergeCatalogs(base, ours, theirs);

    expect(strings(catalog)).toEqual({
      Save: "Speichern",
      Undo: "Rückgängig",
      "Try again": "Erneut versuchen",
    });
    expect(conflicts).toEqual([]);
  });

  it("takes a translation changed on one side only", () => {
    const base = po({ Save: "Sichern", Undo: "Zurück" });
    const ours = po({ Save: "Sichern", Undo: "Rückgängig" });
    const theirs = po({ Save: "Speichern", Undo: "Zurück" });

    expect(strings(mergeCatalogs(base, ours, theirs).catalog)).toEqual({
      Save: "Speichern",
      Undo: "Rückgängig",
    });
  });

  it("drops a string removed on one side and unchanged on the other", () => {
    const base = po({ Save: "Speichern", Old: "Alt" });
    const ours = po({ Save: "Speichern", Old: "Alt" });
    const theirs = po({ Save: "Speichern" });

    expect(strings(mergeCatalogs(base, ours, theirs).catalog)).toEqual({
      Save: "Speichern",
    });
    expect(
      strings(
        mergeCatalogs(base, theirs, po({ Save: "Speichern", Old: "Alt" }))
          .catalog,
      ),
    ).toEqual({
      Save: "Speichern",
    });
  });

  it("reports a string both sides translated differently and keeps ours", () => {
    const base = po({ Save: "" });
    const ours = po({ Save: "Speichern" });
    const theirs = po({ Save: "Sichern" });

    const { catalog, conflicts } = mergeCatalogs(base, ours, theirs);

    expect(conflicts).toEqual(["Save"]);
    expect(strings(catalog)).toEqual({ Save: "Speichern" });
  });
});
