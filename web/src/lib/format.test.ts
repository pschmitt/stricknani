import { describe, expect, it } from "vitest";
import { formatDate } from "./format";

const now = new Date("2026-12-09T12:00:00Z");

describe("formatDate", () => {
  it("formats the full date by default", () => {
    expect(formatDate("2026-11-28T10:00:00Z", "en", "medium", now)).toBe(
      "Nov 28, 2026",
    );
  });

  it("drops the year of a short date in the current year", () => {
    expect(formatDate("2026-11-28T10:00:00Z", "en", "short", now)).toBe(
      "Nov 28",
    );
  });

  it("keeps the year of a short date in another year", () => {
    expect(formatDate("2025-11-28T10:00:00Z", "en", "short", now)).toBe(
      "Nov 28, 2025",
    );
  });

  it("returns an empty string for an invalid date", () => {
    expect(formatDate("not a date", "en")).toBe("");
  });
});
