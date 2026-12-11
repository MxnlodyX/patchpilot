"use client";

import { createTwoFilesPatch } from "diff";
import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { postAuthenticated } from "@/lib/api/client";
import type { BatchPatchPreview, PatchPreview, PatchPullRequest, PatchSelection } from "./workspace-data";

type PreviewState =
  | { status: "loading" }
  | { status: "choose-lockfile"; paths: string[]; message: string }
  | { status: "error"; message: string; retryable: boolean }
  | { status: "ready"; preview: PatchPreview | BatchPatchPreview; dependencies?: PatchSelection[] };

export default function PatchPreviewButton(props: PatchSelection & { scanId: string }) {
  return <PreviewButton kind="single" {...props} />;
}

export function BatchPatchPreviewButton(props: { scanId: string; dependencies: PatchSelection[] }) {
  return <PreviewButton kind="batch" {...props} />;
}

type PreviewRequest = { scanId: string } & (
  | ({ kind: "single" } & PatchSelection)
  | { kind: "batch"; dependencies: PatchSelection[] }
);

function PreviewButton(input: PreviewRequest) {
  const titleId = useId();
  const dialog = useRef<HTMLDialogElement>(null);
  const request = useRef<AbortController>(null);
  const [state, setState] = useState<PreviewState>();
  const [selectedPath, setSelectedPath] = useState("");
  const [publishing, setPublishing] = useState(false);
  const [publishError, setPublishError] = useState<{ message: string; requiresPreview?: boolean }>();
  const [pull, setPull] = useState<PatchPullRequest>();

  useEffect(() => () => request.current?.abort(), []);

  async function loadPreview(lockfilePath?: string) {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    const { signal } = controller;
    setState({ status: "loading" });
    setPublishError(undefined);
    setPull(undefined);
    const dependencies = input.kind === "batch" ? input.dependencies : undefined;
    try {
      const response = await postAuthenticated(
        `/api/scans/${encodeURIComponent(input.scanId)}/${input.kind === "single" ? "patch-preview" : "patch-previews"}`,
        signal,
        input.kind === "single"
          ? { packageName: input.packageName, installedVersion: input.installedVersion, lockfilePath }
          : { dependencies },
      );
      if (!response || signal.aborted) return;

      if (!response.ok) {
        const problem = await response.json().catch(() => null);
        if (!signal.aborted) {
          const message = typeof problem?.detail === "string" ? problem.detail : `Could not prepare preview (${response.status}).`;
          const paths = Array.isArray(problem?.lockfilePaths)
            ? problem.lockfilePaths.filter((path: unknown): path is string => typeof path === "string" && path.length > 0)
            : [];
          if (input.kind === "single" && response.status === 409 && paths.length > 0) {
            setSelectedPath(paths[0]);
            setState({ status: "choose-lockfile", paths, message });
          } else {
            setState({ status: "error", message, retryable: response.status >= 500 || response.status === 429 });
          }
        }
        return;
      }

      const preview: PatchPreview | BatchPatchPreview = await response.json();
      if (!signal.aborted) setState({ status: "ready", preview, dependencies });
    } catch {
      if (!signal.aborted) setState({ status: "error", message: "Could not prepare patch preview.", retryable: true });
    }
  }

  async function createPullRequest() {
    if (publishing || pull || state?.status !== "ready" || !state.dependencies || !("upgrades" in state.preview)
        || !state.preview.previewFingerprint) return;
    const controller = new AbortController();
    request.current = controller;
    setPublishing(true);
    setPublishError(undefined);
    try {
      const response = await postAuthenticated(
        `/api/scans/${encodeURIComponent(input.scanId)}/patch-pull-requests`,
        controller.signal,
        { selection: { dependencies: state.dependencies }, previewFingerprint: state.preview.previewFingerprint },
      );
      if (!response || controller.signal.aborted) return;
      const result = await response.json().catch(() => null);
      if (controller.signal.aborted) return;
      if (response.ok && result) setPull(result);
      else setPublishError({
        message: typeof result?.detail === "string" ? result.detail : "Could not create the pull request.",
        requiresPreview: result?.code === "PATCH_PREVIEW_UNAVAILABLE",
      });
    } catch {
      if (!controller.signal.aborted) setPublishError({ message: "Could not create the pull request. You can retry." });
    } finally {
      if (!controller.signal.aborted) setPublishing(false);
    }
  }

  return (
    <>
      <button type="button"
        className={input.kind === "single" ? "pp-button pp-button-small" : "pp-button pp-button-primary"}
        aria-haspopup="dialog"
        disabled={input.kind === "batch" && input.dependencies.length === 0}
        aria-label={input.kind === "single" ? `Preview patch for ${input.packageName} ${input.installedVersion}` : undefined}
        onClick={() => {
          dialog.current?.showModal();
          setSelectedPath("");
          void loadPreview();
        }}>
        {input.kind === "single" ? "Preview patch" : `Preview selected (${input.dependencies.length})`}
      </button>
      <dialog ref={dialog} className="pp-preview-dialog" data-ready={state?.status === "ready" || undefined}
        aria-labelledby={titleId}
        onCancel={(event) => { if (publishing) event.preventDefault(); }}
        onClose={() => {
        if (dialog.current?.open) return;
        request.current?.abort();
        setState(undefined);
      }}>
        <header className="pp-card-heading pp-inline-feedback">
          <div className="min-w-0">
            <h2 id={titleId}>Patch preview</h2>
            {state?.status === "ready" ? (
              <p className="pp-help pp-code" title={state.preview.baseCommitSha}>
                {state.preview.branch} · {state.preview.baseCommitSha.slice(0, 12)}
              </p>
            ) : input.kind === "single" && <p className="pp-help pp-code">{input.packageName} · {input.installedVersion}</p>}
          </div>
          <button type="button" className="pp-button pp-button-small" disabled={publishing}
            onClick={() => dialog.current?.close()}>Close</button>
        </header>
        {state?.status === "loading" && <p className="pp-empty" role="status">Preparing patch preview…</p>}
        {state?.status === "choose-lockfile" && (
          <div className="pp-preview-body pp-preview-choice">
            <p className="pp-help" role="status">{state.message}</p>
            <label className="pp-field">
              Lockfile
              <select value={selectedPath} onChange={(event) => setSelectedPath(event.target.value)}>
                {state.paths.map((path) => <option key={path} value={path}>{path}</option>)}
              </select>
            </label>
            <button type="button" className="pp-button pp-button-primary" onClick={() => void loadPreview(selectedPath)}>
              Generate preview
            </button>
          </div>
        )}
        {state?.status === "error" && (
          <div className="pp-empty">
            <p className="pp-error" role="alert">{state.message}</p>
            {state.retryable && <button type="button" className="pp-button pp-button-small"
              onClick={() => void loadPreview(selectedPath || undefined)}>Retry</button>}
          </div>
        )}
        {state?.status === "ready" && <PatchChanges preview={state.preview} />}
        {state?.status === "ready" && "upgrades" in state.preview && state.preview.previewFingerprint && (
          <footer className="pp-preview-footer">
            {publishError && <p className="pp-error" role="alert">{publishError.message}</p>}
            {pull ? (
              <a className="pp-button" href={pull.url} target="_blank" rel="noreferrer">
                View PR #{pull.number}{pull.status !== "OPEN" && ` · ${pull.status.toLowerCase()}`}
              </a>
            ) : publishError?.requiresPreview ? (
              <button type="button" className="pp-button pp-button-primary" onClick={() => void loadPreview()}>
                Generate new preview
              </button>
            ) : (
              <button type="button" className="pp-button pp-button-primary" disabled={publishing}
                onClick={() => void createPullRequest()}>
                {publishing ? "Creating PR…" : "Create PR"}
              </button>
            )}
          </footer>
        )}
      </dialog>
    </>
  );
}

function PatchChanges({ preview }: { preview: PatchPreview | BatchPatchPreview }) {
  const tabId = useId();
  const batch = "upgrades" in preview ? preview : null;
  const tabs = batch ? [
    { value: "upgrades", label: "Upgrades", count: batch.upgrades.length },
    { value: "skipped", label: "Skipped", count: batch.skipped.length },
    { value: "files", label: "File changes", count: batch.files.length },
  ] as const : [];
  const [activeTab, setActiveTab] = useState<"upgrades" | "skipped" | "files">(
    batch ? (batch.upgrades.length === 0 && batch.skipped.length > 0 ? "skipped" : "upgrades") : "files",
  );
  const [activePath, setActivePath] = useState(preview.files[0]?.path);
  const file = preview.files.find(({ path }) => path === activePath);
  const tabList = useRef<HTMLDivElement>(null);

  function navigateTabs(event: KeyboardEvent<HTMLDivElement>) {
    const index = tabs.findIndex(({ value }) => value === activeTab);
    let next: number;
    switch (event.key) {
      case "ArrowLeft": next = (index - 1 + tabs.length) % tabs.length; break;
      case "ArrowRight": next = (index + 1) % tabs.length; break;
      case "Home": next = 0; break;
      case "End": next = tabs.length - 1; break;
      default: return;
    }
    event.preventDefault();
    setActiveTab(tabs[next].value);
    tabList.current?.querySelectorAll("button")[next]?.focus();
  }

  const fileChanges = (
    <div className="pp-preview-file-panel">
      {!("upgrades" in preview) && (
        <p className="pp-code pp-preview-single-version">{preview.packageName} {preview.installedVersion} → {preview.targetVersion}</p>
      )}
      {file ? <>
        <div className="pp-preview-files" role="group" aria-label="Changed files">
          {preview.files.map(({ path }) => (
            <button key={path} type="button" className="pp-button pp-button-small pp-code" aria-pressed={activePath === path}
              onClick={() => setActivePath(path)}>{path}</button>
          ))}
        </div>
        <FileDiff key={file.path} file={file} />
      </> : <p className="pp-preview-empty">No file changes.</p>}
    </div>
  );

  if (!batch) return <div className="pp-preview-panel">{fileChanges}</div>;

  return (
    <>
      <div ref={tabList} className="pp-preview-tabs" role="tablist" aria-label="Patch results" onKeyDown={navigateTabs}>
        {tabs.map(({ value, label, count }) => (
          <button key={value} id={`${tabId}-${value}`} type="button" role="tab"
            aria-selected={value === activeTab} aria-controls={`${tabId}-${value}-panel`}
            tabIndex={value === activeTab ? 0 : -1} onClick={() => setActiveTab(value)}>
            {label} <span className="pp-preview-count" data-result={value}>{count}</span>
          </button>
        ))}
      </div>
      {tabs.map(({ value }) => (
        <div key={value} id={`${tabId}-${value}-panel`} role="tabpanel" aria-labelledby={`${tabId}-${value}`}
          className="pp-preview-panel" tabIndex={0} hidden={value !== activeTab}>
          {value === activeTab && (
            value === "upgrades" ? <UpgradeTable upgrades={batch.upgrades} />
              : value === "skipped" ? <SkippedResults skipped={batch.skipped} blockers={batch.blockers} />
                : fileChanges
          )}
        </div>
      ))}
    </>
  );
}

function UpgradeTable({ upgrades }: Pick<BatchPatchPreview, "upgrades">) {
  if (upgrades.length === 0) return <p className="pp-preview-empty">No verified upgrades.</p>;
  return (
    <table className="pp-preview-table" aria-label="Upgraded dependencies">
      <thead><tr><th scope="col">Package</th><th scope="col">Installed</th><th scope="col">Upgrade to</th></tr></thead>
      <tbody>
        {upgrades.map(({ packageName, installedVersion, targetVersion, lockfilePath }) => (
          <tr key={JSON.stringify([packageName, installedVersion, lockfilePath])}>
            <th scope="row">
              <span className="pp-preview-package">{packageName}</span>
              <span className="pp-help pp-code">{lockfilePath}</span>
            </th>
            <td className="pp-code">{installedVersion}</td>
            <td><span className="pp-preview-version pp-code">{targetVersion}</span></td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function SkippedResults({ skipped, blockers = [] }: Pick<BatchPatchPreview, "skipped" | "blockers">) {
  const individualSkips = skipped.filter(({ projectBlocked }) => !projectBlocked);
  if (!skipped.length && !blockers.length) return <p className="pp-preview-empty">No dependencies were skipped.</p>;
  return (
    <div className="pp-preview-skipped">
      {blockers.length > 0 && <ul className="pp-preview-blockers" aria-label="Project blockers">
        {blockers.map(({ lockfilePath, reason, affectedSelections, sources }) => (
          <li key={lockfilePath}>
            <p className="pp-row-title pp-code">{lockfilePath} <span className="pp-preview-count" data-result="skipped">{affectedSelections} blocked</span></p>
            <p className="pp-error">{reason}</p>
            {sources.length > 0 ? (
              <>
                <p className="pp-help">URL references to check</p>
                <ul aria-label="Dependency URL references">
                  {sources.map(({ packageName, hostname, file, declaredBy }) => (
                    <li key={JSON.stringify([packageName, hostname, file, declaredBy])}>
                      <p className="pp-code">{packageName} · {hostname}</p>
                      <p className="pp-help">{file}{declaredBy && ` · ${declaredBy}`}</p>
                    </li>
                  ))}
                </ul>
              </>
            ) : <p className="pp-help">The scanned dependency files contain no matching URL declaration. Check dependencies introduced by the requested versions.</p>}
            <details>
              <summary className="pp-help">Blocked selections</summary>
              <ul>
                {skipped.filter((item) => item.projectBlocked && item.lockfilePath === lockfilePath)
                  .map(({ packageName, installedVersion }) => (
                    <li className="pp-code" key={JSON.stringify([packageName, installedVersion])}>
                      {packageName} {installedVersion}
                    </li>
                  ))}
              </ul>
            </details>
          </li>
        ))}
      </ul>}
      {individualSkips.length > 0 && (
        <table className="pp-preview-table pp-preview-skipped-table" aria-label="Skipped dependencies">
          <thead><tr><th scope="col">Package</th><th scope="col">Reason</th></tr></thead>
          <tbody>
            {individualSkips.map(({ packageName, installedVersion, lockfilePath, reason }) => (
              <tr key={JSON.stringify([packageName, installedVersion, lockfilePath])}>
                <th scope="row">
                  <span className="pp-preview-package">{packageName} <span className="pp-preview-installed">{installedVersion}</span></span>
                  {lockfilePath && <span className="pp-help pp-code">{lockfilePath}</span>}
                </th>
                <td>{reason}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}

function FileDiff({ file }: { file: PatchPreview["files"][number] }) {
  const patch = useMemo(() => createTwoFilesPatch(file.path, file.path, file.before, file.after, undefined, undefined, {
    context: 3, maxEditLength: 2000, timeout: 100, stripTrailingCr: true,
  }), [file]);

  if (!patch) {
    return (
      <div className="pp-preview-fallback">
        <p className="pp-help">This diff is too large to render inline.</p>
        <details><summary>Before</summary><pre className="pp-preview-diff">{file.before}</pre></details>
        <details><summary>After</summary><pre className="pp-preview-diff">{file.after}</pre></details>
      </div>
    );
  }

  return (
    <pre className="pp-preview-diff" tabIndex={0} aria-label={`Diff for ${file.path}`}>
      <code>{patch.replace(/\n$/, "").split("\n").map((line, index) => {
        const meta = line.startsWith("+++") || line.startsWith("---") || line.startsWith("@@") || line.startsWith("Index:");
        const kind = meta ? "context" : line.startsWith("+") ? "added" : line.startsWith("-") ? "removed" : "context";
        return <span key={index} data-kind={kind}>{line}{"\n"}</span>;
      })}</code>
    </pre>
  );
}
