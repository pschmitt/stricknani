import type { WashingSymbols } from "#lib/components/washing-symbols.ts";
import { optionalText } from "../editor/field-helpers.ts";
import {
  isProjectStatus,
  type ProjectDetail,
  type ProjectStatus,
  type ProjectWrite,
} from "./project-api";

export interface ProjectStepDraft {
  key: number;
  id?: number;
  title: string;
  description: string;
}

export interface ProjectDraft {
  name: string;
  category: string;
  needles: string;
  stitchSample: string;
  description: string;
  notes: string;
  washingInstructions: string;
  washingSymbols: WashingSymbols;
  otherMaterials: string;
  tags: string[];
  link: string;
  status: ProjectStatus;
  yarnIds: number[];
  steps: ProjectStepDraft[];
}

export interface ProjectDraftErrors {
  name?: string;
  link?: string;
  steps?: string;
}

export function blankProjectDraft(): ProjectDraft {
  return {
    name: "",
    category: "",
    needles: "",
    stitchSample: "",
    description: "",
    notes: "",
    washingInstructions: "",
    washingSymbols: {},
    otherMaterials: "",
    tags: [],
    link: "",
    status: "in_progress",
    yarnIds: [],
    steps: [],
  };
}

export function projectDraftFromDetail(
  project: ProjectDetail,
  nextKey: () => number,
  /** Keeps a saved step's list key across a reload, so its photos do not remount. */
  existingKey: (stepId: number) => number | undefined = () => undefined,
): ProjectDraft {
  return {
    name: project.name,
    category: project.category ?? "",
    needles: project.needles ?? "",
    stitchSample: project.stitch_sample ?? "",
    description: project.description ?? "",
    notes: project.notes ?? "",
    washingInstructions: project.washing_instructions ?? "",
    washingSymbols: project.washing_symbols ?? {},
    otherMaterials: project.other_materials ?? "",
    tags: [...project.tags],
    link: project.link ?? "",
    status: project.status,
    yarnIds: [...project.yarn_ids],
    steps: [...project.steps]
      .sort((left, right) => left.step_number - right.step_number)
      .map((step) => ({
        key: existingKey(step.id) ?? nextKey(),
        id: step.id,
        title: step.title,
        description: step.description ?? "",
      })),
  };
}

export function projectWriteFromDraft(
  draft: ProjectDraft,
  isAiEnhanced: boolean,
): ProjectWrite {
  return {
    name: draft.name.trim(),
    category: optionalText(draft.category),
    needles: optionalText(draft.needles),
    stitch_sample: optionalText(draft.stitchSample),
    description: optionalText(draft.description),
    notes: optionalText(draft.notes),
    washing_instructions: draft.washingInstructions.trim(),
    washing_symbols: draft.washingSymbols,
    other_materials: optionalText(draft.otherMaterials),
    tags: [...draft.tags],
    link: optionalText(draft.link),
    is_ai_enhanced: isAiEnhanced,
    status: draft.status,
    yarn_ids: [...new Set(draft.yarnIds)],
    steps: draft.steps.map((step, index) => ({
      ...(step.id === undefined ? {} : { id: step.id }),
      title: step.title.trim(),
      description: optionalText(step.description),
      step_number: index + 1,
    })),
  };
}

export function validateProjectDraft(draft: ProjectDraft): ProjectDraftErrors {
  const errors: ProjectDraftErrors = {};
  const name = draft.name.trim();
  if (!name) errors.name = "required";
  else if (name.length > 256) errors.name = "too_long";

  const link = draft.link.trim();
  if (link) {
    try {
      const url = new URL(link);
      if (url.protocol !== "https:" && url.protocol !== "http:")
        throw new Error("scheme");
    } catch {
      errors.link = "invalid_url";
    }
  }

  if (
    draft.steps.some((step) => {
      const title = step.title.trim();
      return !title || title.length > 256;
    })
  )
    errors.steps = "invalid_steps";

  return errors;
}

/** The storable form of a draft: the step list keys are per-session only. */
export function serializeProjectDraft(draft: ProjectDraft): unknown {
  return {
    ...draft,
    steps: draft.steps.map(({ key: _key, ...step }) => step),
  };
}

const TEXT_FIELDS = [
  "name",
  "category",
  "needles",
  "stitchSample",
  "description",
  "notes",
  "washingInstructions",
  "otherMaterials",
  "link",
] as const;

/** Accepts a stored draft only when every field has the right type. */
export function parseStoredProjectDraft(value: unknown): ProjectDraft | null {
  if (typeof value !== "object" || value === null) return null;
  const candidate = value as Record<string, unknown>;
  if (TEXT_FIELDS.some((field) => typeof candidate[field] !== "string"))
    return null;
  const { washingSymbols, tags, yarnIds, steps, status } = candidate;
  if (
    typeof washingSymbols !== "object" ||
    washingSymbols === null ||
    Array.isArray(washingSymbols) ||
    !Array.isArray(tags) ||
    !tags.every((tag) => typeof tag === "string") ||
    !Array.isArray(yarnIds) ||
    !yarnIds.every((id) => Number.isSafeInteger(id)) ||
    !isProjectStatus(status) ||
    !Array.isArray(steps)
  )
    return null;
  const parsedSteps: ProjectStepDraft[] = [];
  for (const step of steps) {
    if (typeof step !== "object" || step === null) return null;
    const entry = step as Record<string, unknown>;
    if (
      typeof entry.title !== "string" ||
      typeof entry.description !== "string" ||
      (entry.id !== undefined && !Number.isSafeInteger(entry.id))
    )
      return null;
    parsedSteps.push({
      key: 0,
      ...(entry.id === undefined ? {} : { id: entry.id as number }),
      title: entry.title,
      description: entry.description,
    });
  }
  return {
    ...(candidate as unknown as ProjectDraft),
    washingSymbols: washingSymbols as ProjectDraft["washingSymbols"],
    tags: [...(tags as string[])],
    yarnIds: [...(yarnIds as number[])],
    status,
    steps: parsedSteps,
  };
}
