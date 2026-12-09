// Resolve merge or rebase conflicts in the translation catalogs.
//
// The `.po` catalogs conflict whenever both sides add strings near each
// other, or only move source references. This merges them message by message
// against the common base (a message added on either side is kept, a
// translation changed on one side wins over the unchanged other side), then
// `just i18n-merge` regenerates the template, the references and the runtime
// catalogs from the merged sources.

import { execFileSync } from "node:child_process";
import { pathToFileURL } from "node:url";

import { parsePo, renderPo, writeText } from "./catalog.mjs";
import {
  ENGLISH_PO,
  GERMAN_PO,
  POT_PATH,
  ROOT,
  RUST_RUNTIME_CATALOG,
  WEB_RUNTIME_CATALOG,
  relativeToRoot,
} from "./paths.mjs";

/** Generated files: take one side, the regeneration rewrites them. */
const GENERATED = [POT_PATH, RUST_RUNTIME_CATALOG, WEB_RUNTIME_CATALOG];
const CATALOGS = [
  [ENGLISH_PO, "en"],
  [GERMAN_PO, "de"],
];

function sameMessage(a, b) {
  return (
    a.string === b.string &&
    [...a.flags].sort().join() === [...b.flags].sort().join()
  );
}

/**
 * Three-way merge of parsed catalogs. Returns the merged catalog (based on
 * `ours`) and the msgids both sides translated differently.
 */
export function mergeCatalogs(base, ours, theirs) {
  const conflicts = [];
  const merged = ours;
  for (const [id, mine] of [...ours.messages]) {
    if (!id) continue;
    const other = theirs.messages.get(id);
    const original = base?.messages.get(id);
    if (!other) {
      // Removed on their side and untouched on ours: removed.
      if (original && sameMessage(original, mine)) merged.messages.delete(id);
      continue;
    }
    if (sameMessage(mine, other)) continue;
    if (original && sameMessage(original, mine)) {
      merged.messages.set(id, other.clone());
    } else if (!original || !sameMessage(original, other)) {
      conflicts.push(id);
    }
  }
  for (const [id, other] of theirs.messages) {
    if (!id || ours.messages.has(id)) continue;
    const original = base?.messages.get(id);
    // Removed on our side and untouched on theirs: stays removed.
    if (original && sameMessage(original, other)) continue;
    merged.messages.set(id, other.clone());
  }
  return { catalog: merged, conflicts };
}

function git(...args) {
  return execFileSync("git", args, { cwd: ROOT, encoding: "utf8" });
}

function stage(number, path) {
  try {
    return git("show", `:${number}:${relativeToRoot(path)}`);
  } catch {
    return null;
  }
}

export function main() {
  const unmerged = new Set(
    git("diff", "--name-only", "--diff-filter=U").split("\n").filter(Boolean),
  );
  let failed = false;
  for (const [path, locale] of CATALOGS) {
    const rel = relativeToRoot(path);
    if (!unmerged.has(rel)) continue;
    const [base, ours, theirs] = [1, 2, 3].map((n) => stage(n, path));
    if (ours === null || theirs === null) {
      console.error(`${rel}: deleted on one side, resolve it by hand`);
      failed = true;
      continue;
    }
    const { catalog, conflicts } = mergeCatalogs(
      base === null ? null : parsePo(base, { locale }),
      parsePo(ours, { locale }),
      parsePo(theirs, { locale }),
    );
    writeText(path, renderPo(catalog));
    for (const id of conflicts) {
      console.error(
        `${rel}: both sides changed ${JSON.stringify(id)}, kept ours`,
      );
    }
    console.log(`${rel}: merged`);
  }
  for (const path of GENERATED) {
    const rel = relativeToRoot(path);
    if (!unmerged.has(rel)) continue;
    git("checkout", "--ours", "--", rel);
    console.log(`${rel}: taken from ours, regenerated next`);
  }
  if (failed) process.exitCode = 1;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  main();
}
