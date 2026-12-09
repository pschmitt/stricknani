/** Shared date formatting for the lists, the readers and the admin pages. */

export type DateStyle = "medium" | "short" | "datetime";

/**
 * A stored timestamp as a localized date, or "" when it is not a date.
 *
 * `medium` is the full date ("Nov 28, 2025"). `short` drops the year for dates in the current
 * year ("Nov 28") and keeps it otherwise, so a phone row does not truncate "Updated Nov 28, 20…".
 * `datetime` adds the time of day (the admin pages).
 */
export function formatDate(
  value: string,
  locale: string,
  style: DateStyle = "medium",
  now: Date = new Date(),
): string {
  const date = new Date(value);
  if (Number.isNaN(date.valueOf())) return "";
  if (style === "short" && date.getFullYear() === now.getFullYear()) {
    return new Intl.DateTimeFormat(locale, {
      month: "short",
      day: "numeric",
    }).format(date);
  }
  return new Intl.DateTimeFormat(locale, {
    dateStyle: "medium",
    ...(style === "datetime" ? { timeStyle: "short" as const } : {}),
  }).format(date);
}
