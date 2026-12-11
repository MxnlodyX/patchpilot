"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useState } from "react";
import DashboardIcon from "./dashboard-icon";
import PatchPreviewButton, { BatchPatchPreviewButton } from "./patch-preview";
import { useWorkspaceData, type PatchSuggestion, type ScanDetails, type ScanFinding, type ScanSummary } from "./workspace-data";

const PAGE_SIZE = 25;
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" });
const statusLabels: Record<ScanSummary["status"], string> = {
  COMPLETED: "Completed", RUNNING: "Running", QUEUED: "Queued", FAILED: "Failed",
};

function isActiveScan({ status }: ScanSummary) {
  return status === "QUEUED" || status === "RUNNING";
}

function hasActiveScan(scans: ScanSummary[]) {
  return scans.some(isActiveScan);
}

function hasActiveScanDetails({ scan }: ScanDetails) {
  return isActiveScan(scan);
}

function ScanStatus({ status }: { status: ScanSummary["status"] }) {
  return (
    <span className="pp-status" data-status={status}>
      {(status === "QUEUED" || status === "RUNNING") && <span className="pp-spinner" aria-hidden="true" />}
      {statusLabels[status]}
    </span>
  );
}

function ScanLoading({ title, description }: { title: string; description?: string }) {
  return (
    <div className="pp-scan-loading" role="status">
      <span className="pp-spinner" aria-hidden="true" />
      <strong>{title}</strong>
      {description && <p>{description}</p>}
    </div>
  );
}

function ScanRows({ scans, compact = false }: { scans: ScanSummary[]; compact?: boolean }) {
  return (
    <ul className={compact ? "pp-rows pp-recent-rows" : "pp-rows"}>
      {scans.map((scan) => (
        <li key={scan.id}>
          <Link className="pp-scan-row" href={`/dashboard/scan-history/${scan.id}`}>
            {!compact && <span className="pp-icon-box"><DashboardIcon name="repository" /></span>}
            <div className="min-w-0">
              <strong className="pp-row-title">{scan.repository}</strong>
              <p className="pp-help pp-code">{scan.branch ?? "Branch unavailable"}{!compact && scan.commitSha ? ` · ${scan.commitSha.slice(0, 8)}` : ""}</p>
            </div>
            <div className="pp-row-meta">
              <ScanStatus status={scan.status} />
              {!compact && <time dateTime={scan.createdAt}>{dateFormat.format(new Date(scan.createdAt))}</time>}
            </div>
            {!compact && <span className="pp-scan-count">{scan.status === "COMPLETED" ? `${scan.findingCount} findings` : null}</span>}
            <DashboardIcon name="chevron" className="size-4 shrink-0 pp-row-arrow" />
          </Link>
        </li>
      ))}
    </ul>
  );
}

function LoadError({ retry }: { retry: () => void }) {
  return (
    <div className="pp-empty">
      <p className="pp-error" role="alert">Could not load scan data.</p>
      <button type="button" className="pp-button pp-button-small" onClick={retry}>Retry</button>
    </div>
  );
}

export function RecentScans() {
  const { load, retry } = useWorkspaceData<ScanSummary[]>("/api/scans?limit=5", hasActiveScan);

  return (
    <section className="pp-card pp-recent-card" aria-labelledby="recent-scans">
      <div className="pp-card-heading">
        <h2 id="recent-scans">Recent scans</h2>
      </div>
      {load.status === "loading" && <ScanLoading title="Loading recent scans…" />}
      {(load.status === "error" || load.status === "missing") && <LoadError retry={retry} />}
      {load.status === "ready" && (load.data.length ? <ScanRows scans={load.data} compact /> : (
        <div className="pp-empty pp-recent-empty">
          <strong>No scans yet</strong>
        </div>
      ))}
      <footer className="pp-card-footer">
        <Link className="pp-text-link" href="/dashboard/scan-history">View scan history <DashboardIcon name="chevron" /></Link>
      </footer>
    </section>
  );
}

export function ScanHistory() {
  const [page, setPage] = useState(0);
  const { load, retry } = useWorkspaceData<ScanSummary[]>(
    `/api/scans?limit=${PAGE_SIZE + 1}&offset=${page * PAGE_SIZE}`, hasActiveScan,
  );

  return (
    <section className="pp-card" aria-label="Scan history">
      {load.status === "loading" && <ScanLoading title="Loading scans…" />}
      {(load.status === "error" || load.status === "missing") && <LoadError retry={retry} />}
      {load.status === "ready" && (load.data.length ? <ScanRows scans={load.data.slice(0, PAGE_SIZE)} /> : (
        <div className="pp-empty">
          <strong>{page === 0 ? "No scans yet" : "No scans on this page"}</strong>
          {page === 0 && <Link href="/dashboard" className="pp-button pp-button-primary">Run a scan</Link>}
        </div>
      ))}
      {(page > 0 || (load.status === "ready" && load.data.length > PAGE_SIZE)) && (
        <footer className="pp-form-footer pp-pagination">
          <button type="button" className="pp-button pp-button-small" onClick={() => setPage((p) => p - 1)} disabled={page === 0}>Previous</button>
          <span>Page {page + 1}</span>
          <button type="button" className="pp-button pp-button-small" onClick={() => setPage((p) => p + 1)}
            disabled={load.status !== "ready" || load.data.length <= PAGE_SIZE}>Next</button>
        </footer>
      )}
    </section>
  );
}

export function ScanDetailsView() {
  const { scanId } = useParams<{ scanId: string }>();
  const { load, retry } = useWorkspaceData<ScanDetails>(`/api/scans/${encodeURIComponent(scanId)}`, hasActiveScanDetails);

  return (
    <>
      <Link href="/dashboard/scan-history" className="pp-text-link pp-back"><DashboardIcon name="chevron" className="size-4 rotate-180" /> Scan history</Link>
      {load.status === "loading" && <div className="pp-card"><ScanLoading title="Loading scan details…" /></div>}
      {load.status === "missing" && <p className="pp-card pp-empty" role="alert">Scan not found.</p>}
      {load.status === "error" && <section className="pp-card"><LoadError retry={retry} /></section>}
      {load.status === "ready" && <ScanReport data={load.data} />}
    </>
  );
}

function ScanReport({ data: { scan, findings } }: { data: ScanDetails }) {
  return (
    <>
      <header className="pp-page-header">
        <div><h1>{scan.repository}</h1><p className="pp-code">{scan.branch ?? "Branch unavailable"}{scan.commitSha ? ` · ${scan.commitSha.slice(0, 12)}` : ""}</p></div>
        <ScanStatus status={scan.status} />
      </header>
      <section className="pp-card" aria-labelledby="scan-findings">
        <div className="pp-card-heading">
          <span className="pp-icon-box"><DashboardIcon name="shield" /></span>
          <div><h2 id="scan-findings">Findings</h2><p>{dateFormat.format(new Date(scan.createdAt))}</p></div>
        </div>
        {isActiveScan(scan) ? (
          <ScanLoading
            title={scan.status === "QUEUED" ? "Waiting to start…" : "Scanning dependencies…"}
            description="Findings will appear here when the scan finishes."
          />
        ) : findings.length > 0 ? (
          scan.status === "COMPLETED"
            ? <ScanFindings key={scan.id} scanId={scan.id} findings={findings} />
            : <FindingList findings={findings} />
        ) : (
          <p className="pp-empty">{scan.status === "COMPLETED" ? "No matching advisories were found." : "The scan failed. Run a new scan from the dashboard to try again."}</p>
        )}
      </section>
    </>
  );
}

function ScanFindings({ scanId, findings }: { scanId: string; findings: ScanFinding[] }) {
  const { load, retry } = useWorkspaceData<PatchSuggestion[]>(
    `/api/scans/${encodeURIComponent(scanId)}/patch_suggestions`,
  );

  return (
    <>
      {load.status === "loading" && <ScanLoading title="Checking suggested upgrades…" />}
      {(load.status === "error" || load.status === "missing") && (
        <div className="pp-findings-feedback pp-inline-feedback">
          <p className="pp-error" role="alert">Could not load suggested upgrades.</p>
          <button type="button" className="pp-button pp-button-small" onClick={retry}>Retry</button>
        </div>
      )}
      <FindingList scanId={scanId} findings={findings} suggestions={load.status === "ready" ? load.data : undefined} />
    </>
  );
}

function dependencyKey({ ecosystem, packageName, installedVersion }: Omit<ScanFinding, "advisoryId">) {
  return JSON.stringify([ecosystem, packageName, installedVersion]);
}

function FindingList({ scanId, findings, suggestions }: {
  scanId?: string;
  findings: ScanFinding[];
  suggestions?: PatchSuggestion[];
}) {
  const [selectedKeys, setSelectedKeys] = useState(() => new Set<string>());
  const groups = new Map<string, { dependency: ScanFinding; advisoryIds: Set<string> }>();
  for (const finding of findings) {
    const key = dependencyKey(finding);
    const group = groups.get(key);
    if (group) {
      group.advisoryIds.add(finding.advisoryId);
    } else {
      groups.set(key, { dependency: finding, advisoryIds: new Set([finding.advisoryId]) });
    }
  }

  const suggestedVersions = new Map(suggestions?.map((suggestion) => [dependencyKey(suggestion), suggestion.suggestedVersion]));
  const selectable = Array.from(groups).filter(([key, { dependency }]) =>
    dependency.ecosystem === "npm" && Boolean(suggestedVersions.get(key)));
  const selected = selectable.filter(([key]) => selectedKeys.has(key)).map(([, { dependency }]) => ({
    packageName: dependency.packageName, installedVersion: dependency.installedVersion,
  }));
  const allSelected = selectable.length > 0 && selected.length === selectable.length;

  function selectFinding(key: string, checked: boolean) {
    setSelectedKeys((current) => {
      const next = new Set(current);
      if (checked) next.add(key);
      else next.delete(key);
      return next;
    });
  }

  return (
    <>
      {scanId && selectable.length > 0 && (
        <div className="pp-findings-feedback pp-inline-feedback">
          <label className="pp-patch-select-all">
            <input type="checkbox" checked={allSelected} ref={(input) => {
              if (input) input.indeterminate = selected.length > 0 && !allSelected;
            }} onChange={(event) => setSelectedKeys(new Set(event.target.checked ? selectable.map(([key]) => key) : []))} />
            Select all
          </label>
          <BatchPatchPreviewButton scanId={scanId} dependencies={selected} />
        </div>
      )}
      <ul className="pp-rows">
      {Array.from(groups, ([key, { dependency, advisoryIds }]) => {
        const suggestedVersion = suggestedVersions.get(key);
        return (
          <li className="pp-finding-row" key={key}>
            <div className="pp-finding-package">
              {scanId && suggestedVersion && dependency.ecosystem === "npm" && (
                <input type="checkbox" aria-label={`Select ${dependency.packageName} ${dependency.installedVersion} for patching`}
                  checked={selectedKeys.has(key)} onChange={(event) => selectFinding(key, event.target.checked)} />
              )}
              <div className="min-w-0">
              <strong className="pp-row-title">{dependency.packageName}</strong>
              <p className="pp-help pp-code">{dependency.ecosystem} · {dependency.installedVersion}</p>
              <ul className="pp-advisory-links" aria-label="Advisories">
                {Array.from(advisoryIds, (id) => (
                  <li key={id}>
                    <a className="pp-text-link" href={`https://osv.dev/vulnerability/${encodeURIComponent(id)}`} target="_blank" rel="noreferrer">
                      {id}<DashboardIcon name="chevron" className="size-3 shrink-0" />
                    </a>
                  </li>
                ))}
              </ul>
              </div>
            </div>
            {suggestions && (
              <div className="pp-upgrade">
                <dl>
                  <dt className="pp-help">Suggested upgrade</dt>
                  <dd className={suggestedVersion ? "pp-code" : "pp-help"}>
                    {suggestedVersion === undefined ? "Unavailable" : suggestedVersion ?? "No verified upgrade"}
                  </dd>
                </dl>
                {scanId && suggestedVersion && dependency.ecosystem === "npm" && (
                  <PatchPreviewButton scanId={scanId} packageName={dependency.packageName}
                    installedVersion={dependency.installedVersion} />
                )}
              </div>
            )}
          </li>
        );
      })}
      </ul>
    </>
  );
}
