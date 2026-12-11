"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, useTransition, type FormEvent } from "react";
import { fetchAuthenticated, postAuthenticated } from "@/lib/api/client";
import DashboardIcon from "./dashboard-icon";
import { RecentScans } from "./scan-history";
import { useWorkspaceData, type GitHubRepository } from "./workspace-data";

type Branches = { defaultBranch: string; branches: string[] };
type BranchLoad =
  | { status: "loading"; repository: string }
  | { status: "error"; repository: string; message: string }
  | { status: "ready"; repository: string; trackedId: string; data: Branches };
type ScanState =
  | { status: "idle" | "starting" }
  | { status: "error"; message: string };

export default function ScanWorkspace() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { load: repositories, retry } = useWorkspaceData<GitHubRepository[]>("/api/github/repositories/getrepo");
  const [repositoryOverride, setRepositoryOverride] = useState<string>();
  const [branchLoad, setBranchLoad] = useState<BranchLoad>();
  const [branch, setBranch] = useState("");
  const [path, setPath] = useState("");
  const [scan, setScan] = useState<ScanState>({ status: "idle" });
  const [openingDetails, startNavigation] = useTransition();
  const request = useRef<AbortController>(null);

  useEffect(() => () => request.current?.abort(), []);

  const requestedRepository = repositoryOverride ?? searchParams.get("repo") ?? "";
  const repository = repositories.status === "ready"
    ? repositories.data.find(({ id }) => String(id) === requestedRepository)
    : undefined;
  const branches = branchLoad?.repository === requestedRepository ? branchLoad : undefined;
  const starting = scan.status === "starting" || openingDetails;

  function beginRequest() {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    return controller.signal;
  }

  async function loadBranches(repositoryId: string) {
    const signal = beginRequest();
    setBranchLoad({ status: "loading", repository: repositoryId });
    try {
      const tracked = await postAuthenticated(`/api/github/repositories/track?githubRepoId=${repositoryId}`, signal);
      if (!tracked) return;
      if (!tracked.ok) throw new Error("Could not connect this repository.");
      const { id } = await tracked.json() as { id: string };
      const response = await fetchAuthenticated(`/api/github/repositories/${id}/branches`, { signal });
      if (!response) return;
      if (!response.ok) throw new Error("Could not load the branches for this repository.");
      const data: Branches = await response.json();
      if (signal.aborted) return;
      setBranch(data.branches.includes(data.defaultBranch) ? data.defaultBranch : data.branches[0] ?? "");
      setBranchLoad({ status: "ready", repository: repositoryId, trackedId: id, data });
    } catch (error) {
      if (!signal.aborted) {
        setBranchLoad({ status: "error", repository: repositoryId,
          message: error instanceof Error ? error.message : "Could not load branches." });
      }
    }
  }

  function selectRepository(repositoryId: string) {
    setRepositoryOverride(repositoryId);
    setScan({ status: "idle" });
    setBranch("");
    setPath("");
    if (repositoryId) void loadBranches(repositoryId);
    else request.current?.abort();
  }

  async function scanBranch(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!repository || branches?.status !== "ready" || !branch || starting) return;

    const signal = beginRequest();
    const params = new URLSearchParams({ branch, background: "true" });
    if (path.trim()) params.set("path", path.trim());
    setScan({ status: "starting" });
    try {
      const response = await postAuthenticated(`/api/github/repositories/${branches.trackedId}/scans?${params}`, signal);
      if (!response) return;
      if (!response.ok) {
        const problem = await response.json().catch(() => null);
        throw new Error(typeof problem?.detail === "string" ? problem.detail : `Scan failed (${response.status}).`);
      }
      const { scanId }: { scanId: string } = await response.json();
      if (signal.aborted) return;
      setScan({ status: "idle" });
      startNavigation(() => router.push(`/dashboard/scan-history/${encodeURIComponent(scanId)}`));
    } catch (error) {
      if (!signal.aborted) setScan({ status: "error", message: error instanceof Error ? error.message : "Scan failed." });
    }
  }

  return (
    <div className="pp-workspace-grid">
      <section className="pp-card" aria-labelledby="scan-configuration">
        <div className="pp-card-heading">
          <h2 id="scan-configuration">New scan</h2>
        </div>
        <form onSubmit={scanBranch} className="pp-scan-form">
          <label className="pp-field">
            <span>GitHub repository</span>
            <select value={repository?.id ?? ""} onChange={(event) => selectRepository(event.target.value)}
              disabled={repositories.status !== "ready" || repositories.data.length === 0 || starting}>
              <option value="">
                {repositories.status === "loading" ? "Loading repositories…" : "Select a repository"}
              </option>
              {repositories.status === "ready" && repositories.data.map(({ id, full_name }) => (
                <option key={id} value={id}>{full_name}</option>
              ))}
            </select>
          </label>
          {(repositories.status === "error" || repositories.status === "missing") && (
            <div className="pp-inline-feedback">
              <p role="alert" className="pp-error">Could not load GitHub repositories.</p>
              <button className="pp-button pp-button-small" type="button" onClick={retry}>Retry</button>
            </div>
          )}
          {repositories.status === "ready" && repositories.data.length === 0 && (
            <p className="pp-help" role="status">No repositories are available to this GitHub account.</p>
          )}
          <label className="pp-field">
            <span>Branch</span>
            <select required value={branches?.status === "ready" ? branch : ""}
              disabled={branches?.status !== "ready" || branches.data.branches.length === 0 || starting}
              onChange={(event) => { setBranch(event.target.value); setScan({ status: "idle" }); }}>
              <option value="" disabled>
                {branches?.status === "loading" ? "Loading branches…" : "Select a branch"}
              </option>
              {branches?.status === "ready" && branches.data.branches.map((name) => (
                <option key={name} value={name}>{name}{name === branches.data.defaultBranch ? " (default)" : ""}</option>
              ))}
            </select>
          </label>
          {repository && (!branches || branches.status === "error") && (
            <div className="pp-inline-feedback">
              {branches?.status === "error" && <p role="alert" className="pp-error">{branches.message}</p>}
              <button className="pp-button pp-button-small" type="button" onClick={() => loadBranches(String(repository.id))}>
                {branches?.status === "error" ? "Retry branches" : "Load branches"}
              </button>
            </div>
          )}
          {branches?.status === "ready" && branches.data.branches.length === 0 && (
            <p className="pp-help" role="status">This repository has no branches.</p>
          )}
          <label className="pp-field">
            <span>Lockfile path <small>Optional</small></span>
            <input value={path} disabled={starting} placeholder="e.g. frontend/package-lock.json"
              onChange={(event) => { setPath(event.target.value); setScan({ status: "idle" }); }} />
          </label>
          <p className="pp-help">Leave empty to discover package-lock.json files across the branch.</p>
          {scan.status === "error" && <p role="alert" className="pp-error">{scan.message}</p>}
          <footer className="pp-form-footer">
            {starting && <span className="sr-only" role="status">Starting scan…</span>}
            <button type="submit" className="pp-button pp-button-primary" disabled={!repository || !branch || branches?.status !== "ready" || starting}>
              {starting ? <span className="pp-spinner" aria-hidden="true" /> : <DashboardIcon name="play" />}
              {starting ? "Starting scan…" : "Run scan"}
            </button>
          </footer>
        </form>
      </section>
      <RecentScans />
    </div>
  );
}
