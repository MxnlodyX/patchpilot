"use client";

import { useEffect, useState } from "react";
import { fetchAuthenticated } from "@/lib/api/client";

export type GitHubRepository = { id: number; full_name: string; html_url: string; private: boolean };
export type ScanSummary = {
  id: string;
  repository: string;
  branch: string | null;
  commitSha: string | null;
  status: "QUEUED" | "RUNNING" | "COMPLETED" | "FAILED";
  createdAt: string;
  findingCount: number;
};
export type ScanFinding = { advisoryId: string; ecosystem: string; packageName: string; installedVersion: string };
export type ScanDetails = { scan: ScanSummary; findings: ScanFinding[] };
export type PatchSuggestion = Omit<ScanFinding, "advisoryId"> & {
  advisoryIds: string[];
  suggestedVersion: string | null;
};
export type PatchPreview = {
  repository: string;
  branch: string;
  baseCommitSha: string;
  packageName: string;
  installedVersion: string;
  targetVersion: string;
  files: { path: string; before: string; after: string }[];
};
export type PatchSelection = Pick<PatchSuggestion, "packageName" | "installedVersion">;
export type BatchPatchPreview = Pick<PatchPreview, "repository" | "branch" | "baseCommitSha" | "files"> & {
  previewFingerprint: string | null;
  upgrades: (PatchSelection & { targetVersion: string; lockfilePath: string })[];
  skipped: (PatchSelection & { lockfilePath: string | null; reason: string; projectBlocked?: boolean })[];
  blockers?: {
    lockfilePath: string;
    reason: string;
    affectedSelections: number;
    sources: { packageName: string; hostname: string; file: string; declaredBy: string | null }[];
  }[];
};

export type PatchPullRequest = { number: number; url: string; branch: string; status: "OPEN" | "MERGED" | "CLOSED" };

type Load<T> = { status: "loading" | "error" | "missing" } | { status: "ready"; data: T };

export function useWorkspaceData<T>(path: `/api/${string}`, shouldPoll?: (data: T) => boolean) {
  const [attempt, setAttempt] = useState(0);
  const [completion, setCompletion] = useState<{ path: string; attempt: number; load: Load<T> }>();

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let poll: ReturnType<typeof setTimeout> | undefined;
    async function load() {
      let result: Load<T>;
      try {
        const response = await fetchAuthenticated(path, { signal });
        if (!response) return;
        if (response.status === 404) result = { status: "missing" };
        else if (!response.ok) result = { status: "error" };
        else result = { status: "ready", data: await response.json() };
      } catch {
        result = { status: "error" };
      }
      if (signal.aborted) return;
      setCompletion({ path, attempt, load: result });
      if (result.status === "ready" && shouldPoll?.(result.data)) {
        poll = setTimeout(load, 2000);
      }
    }
    void load();
    return () => {
      controller.abort();
      clearTimeout(poll);
    };
  }, [path, attempt, shouldPoll]);

  const load: Load<T> = completion?.path === path && completion.attempt === attempt
    ? completion.load : { status: "loading" };
  return { load, retry: () => setAttempt((current) => current + 1) };
}
