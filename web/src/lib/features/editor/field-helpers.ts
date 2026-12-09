/** Field helpers shared by the project, yarn and import editors. */

/** Trimmed text, or null when nothing is left. */
export function optionalText(value: string): string | null {
  const cleaned = value.trim();
  return cleaned ? cleaned : null;
}

/** A whole number of zero or more from text, or null when it is not one. */
export function parseNonnegativeInteger(value: string): number | null {
  const cleaned = value.trim();
  if (!/^\d+$/.test(cleaned)) return null;
  const parsed = Number(cleaned);
  return Number.isSafeInteger(parsed) ? parsed : null;
}

/** True for an absolute http or https URL. */
export function isHttpOrHttpsUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return url.protocol === "http:" || url.protocol === "https:";
  } catch {
    return false;
  }
}
