import { describe, expect, it } from "vitest";
import {
  blankYarnDraft,
  parseStoredYarnDraft,
  validateYarnDraft,
  yarnDraftFromDetail,
  yarnWriteFromDraft,
} from "./yarn-editor-state.ts";
import type { YarnDetail } from "./yarn-api";

function detail(overrides: Partial<YarnDetail> = {}): YarnDetail {
  return {
    id: 3,
    name: "Merino",
    brand: null,
    colorway: null,
    dye_lot: null,
    fiber_content: null,
    weight_category: null,
    recommended_needles: null,
    weight_grams: null,
    length_meters: null,
    description: null,
    notes: null,
    washing_instructions: "",
    washing_symbols: null,
    link: null,
    ...overrides,
  } as unknown as YarnDetail;
}

describe("yarn editor state", () => {
  it("fills the draft from a saved yarn, turning nulls into empty text", () => {
    const draft = yarnDraftFromDetail(
      detail({ brand: "Drops", weight_grams: 50, length_meters: 0 }),
    );
    expect(draft.brand).toBe("Drops");
    expect(draft.weight_grams).toBe("50");
    expect(draft.length_meters).toBe("0");
    expect(draft.colorway).toBe("");
    expect(draft.washingSymbols).toEqual({});
  });

  it("requires a name of at most 256 characters", () => {
    expect(validateYarnDraft(blankYarnDraft()).name).toBe("required");
    expect(
      validateYarnDraft({ ...blankYarnDraft(), name: "x".repeat(257) }).name,
    ).toBe("too_long");
    expect(validateYarnDraft({ ...blankYarnDraft(), name: "  ok  " })).toEqual(
      {},
    );
  });

  it("accepts whole numbers of zero or more and blanks", () => {
    const base = { ...blankYarnDraft(), name: "n" };
    expect(validateYarnDraft({ ...base, weight_grams: "100" })).toEqual({});
    expect(validateYarnDraft({ ...base, weight_grams: "0" })).toEqual({});
    expect(validateYarnDraft({ ...base, weight_grams: "  " })).toEqual({});
    expect(
      validateYarnDraft({ ...base, weight_grams: "-1" }).weight_grams,
    ).toBe("invalid_number");
    expect(
      validateYarnDraft({ ...base, length_meters: "1.5" }).length_meters,
    ).toBe("invalid_number");
    expect(
      validateYarnDraft({ ...base, length_meters: "abc" }).length_meters,
    ).toBe("invalid_number");
  });

  it("accepts only complete http and https links", () => {
    const base = { ...blankYarnDraft(), name: "n" };
    expect(
      validateYarnDraft({ ...base, link: "https://example.test/a" }),
    ).toEqual({});
    expect(
      validateYarnDraft({ ...base, link: "ftp://example.test" }).link,
    ).toBe("invalid_url");
    expect(validateYarnDraft({ ...base, link: "example.test" }).link).toBe(
      "invalid_url",
    );
    expect(validateYarnDraft({ ...base, link: "  " })).toEqual({});
  });

  it("writes optional text as null and trims", () => {
    const write = yarnWriteFromDraft(
      {
        ...blankYarnDraft(),
        name: "  Merino ",
        brand: "  ",
        weight_grams: "50",
        washingInstructions: " cold ",
        link: " https://example.test ",
      },
      { isAiEnhanced: true },
    );
    expect(write.name).toBe("Merino");
    expect(write.brand).toBeNull();
    expect(write.weight_grams).toBe(50);
    expect(write.length_meters).toBeNull();
    expect(write.washing_instructions).toBe("cold");
    expect(write.link).toBe("https://example.test");
    expect(write.is_ai_enhanced).toBe(true);
    expect("image_urls" in write).toBe(false);
  });

  it("sends imported picture URLs only when there are some", () => {
    const write = yarnWriteFromDraft(
      { ...blankYarnDraft(), name: "n" },
      { isAiEnhanced: false, imageUrls: ["https://example.test/a.jpg"] },
    );
    expect(write.image_urls).toEqual(["https://example.test/a.jpg"]);
  });

  it("accepts a stored draft only with the right field types", () => {
    const draft = { ...blankYarnDraft(), name: "Stored" };
    expect(parseStoredYarnDraft(JSON.parse(JSON.stringify(draft)))).toEqual(
      draft,
    );
    expect(parseStoredYarnDraft({ ...draft, name: 3 })).toBeNull();
    expect(parseStoredYarnDraft({ ...draft, washingSymbols: null })).toBeNull();
    expect(parseStoredYarnDraft(null)).toBeNull();
    expect(parseStoredYarnDraft("x")).toBeNull();
  });
});
