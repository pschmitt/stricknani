import type { WashingSymbols } from "#lib/components/washing-symbols.ts";
import { isHttpOrHttpsUrl, optionalText } from "../editor/field-helpers.ts";
import type { YarnDetail, YarnWrite } from "./yarn-api";

export interface YarnDraft {
  name: string;
  brand: string;
  colorway: string;
  dye_lot: string;
  fiber_content: string;
  weight_category: string;
  recommended_needles: string;
  weight_grams: string;
  length_meters: string;
  description: string;
  notes: string;
  washingInstructions: string;
  washingSymbols: WashingSymbols;
  link: string;
}

export type YarnDraftField = keyof YarnDraft;

/** Codes, not messages: the editor turns them into translated text. */
export interface YarnDraftErrors {
  name?: "required" | "too_long";
  weight_grams?: "invalid_number";
  length_meters?: "invalid_number";
  link?: "invalid_url";
}

export function blankYarnDraft(): YarnDraft {
  return {
    name: "",
    brand: "",
    colorway: "",
    dye_lot: "",
    fiber_content: "",
    weight_category: "",
    recommended_needles: "",
    weight_grams: "",
    length_meters: "",
    description: "",
    notes: "",
    washingInstructions: "",
    washingSymbols: {},
    link: "",
  };
}

export function yarnDraftFromDetail(yarn: YarnDetail): YarnDraft {
  return {
    name: yarn.name,
    brand: yarn.brand ?? "",
    colorway: yarn.colorway ?? "",
    dye_lot: yarn.dye_lot ?? "",
    fiber_content: yarn.fiber_content ?? "",
    weight_category: yarn.weight_category ?? "",
    recommended_needles: yarn.recommended_needles ?? "",
    weight_grams: yarn.weight_grams === null ? "" : String(yarn.weight_grams),
    length_meters:
      yarn.length_meters === null ? "" : String(yarn.length_meters),
    description: yarn.description ?? "",
    notes: yarn.notes ?? "",
    washingInstructions: yarn.washing_instructions ?? "",
    washingSymbols: yarn.washing_symbols ?? {},
    link: yarn.link ?? "",
  };
}

/** A whole number of zero or more; empty text is no value. */
function measurement(value: string): {
  value: number | null;
  invalid: boolean;
} {
  if (!value.trim()) return { value: null, invalid: false };
  const parsed = Number(value.trim());
  return Number.isSafeInteger(parsed) && parsed >= 0
    ? { value: parsed, invalid: false }
    : { value: null, invalid: true };
}

export function validateYarnDraft(draft: YarnDraft): YarnDraftErrors {
  const errors: YarnDraftErrors = {};
  const name = draft.name.trim();
  if (!name) errors.name = "required";
  else if (name.length > 256) errors.name = "too_long";
  if (measurement(draft.weight_grams).invalid)
    errors.weight_grams = "invalid_number";
  if (measurement(draft.length_meters).invalid)
    errors.length_meters = "invalid_number";
  const link = optionalText(draft.link);
  if (link && !isHttpOrHttpsUrl(link)) errors.link = "invalid_url";
  return errors;
}

export interface YarnWriteContext {
  isAiEnhanced: boolean;
  /** Pictures chosen in an import review; sent only for a new yarn. */
  imageUrls?: string[];
}

/** The write payload for a draft that already passed `validateYarnDraft`. */
export function yarnWriteFromDraft(
  draft: YarnDraft,
  context: YarnWriteContext,
): YarnWrite {
  const imageUrls = context.imageUrls ?? [];
  return {
    name: draft.name.trim(),
    description: optionalText(draft.description),
    brand: optionalText(draft.brand),
    colorway: optionalText(draft.colorway),
    dye_lot: optionalText(draft.dye_lot),
    fiber_content: optionalText(draft.fiber_content),
    weight_category: optionalText(draft.weight_category),
    recommended_needles: optionalText(draft.recommended_needles),
    weight_grams: measurement(draft.weight_grams).value,
    length_meters: measurement(draft.length_meters).value,
    notes: optionalText(draft.notes),
    washing_instructions: draft.washingInstructions.trim(),
    washing_symbols: draft.washingSymbols,
    link: optionalText(draft.link),
    is_ai_enhanced: context.isAiEnhanced,
    ...(imageUrls.length ? { image_urls: imageUrls } : {}),
  };
}

/** Accepts a stored draft only when every field has the right type. */
export function parseStoredYarnDraft(value: unknown): YarnDraft | null {
  if (typeof value !== "object" || value === null) return null;
  const candidate = value as Record<string, unknown>;
  const blank = blankYarnDraft();
  for (const [key, fallback] of Object.entries(blank)) {
    if (key === "washingSymbols") {
      const symbols = candidate[key];
      if (
        typeof symbols !== "object" ||
        symbols === null ||
        Array.isArray(symbols)
      )
        return null;
    } else if (typeof candidate[key] !== typeof fallback) return null;
  }
  return { ...blank, ...(candidate as unknown as YarnDraft) };
}
