"use client";

import { useId, useRef, useState } from "react";
import { fetchAuthenticated } from "@/lib/api/client";
import DashboardIcon from "./dashboard-icon";

type Repository = {
  id: number;
  full_name: string;
  html_url: string;
  private: boolean;
};

type RepositoryLoad =
  | { status: "loading" }
  | { status: "ready"; repositories: Repository[] }
  | { status: "error"; message: string };

const primaryButton = "inline-flex min-h-9 items-center justify-center gap-2 rounded-lg border border-indigo-400/70 bg-indigo-600 px-3.5 text-sm font-semibold text-white enabled:cursor-pointer enabled:hover:bg-indigo-500 disabled:opacity-50";
const secondaryButton = "inline-flex min-h-9 cursor-pointer items-center justify-center rounded-lg border border-zinc-700 bg-zinc-900 px-3.5 text-sm font-medium text-zinc-200 hover:bg-zinc-800";

export default function ConnectRepository() {
  const dialog = useRef<HTMLDialogElement>(null);
  const request = useRef<AbortController | null>(null);
  const titleId = useId();
  const [load, setLoad] = useState<RepositoryLoad>({ status: "loading" });
  const [query, setQuery] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [showPreview, setShowPreview] = useState(false);

  const repositories = load.status === "ready" ? load.repositories : [];
  const selected = repositories.find((repository) => repository.id === selectedId);
  const preview = showPreview ? selected : undefined;
  const visibleRepositories = repositories.filter((repository) =>
    repository.full_name.toLowerCase().includes(query.trim().toLowerCase()),
  );

  async function loadRepositories() {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setLoad({ status: "loading" });

    try {
      const response = await fetchAuthenticated("/api/github/repositories/getrepo", {
        signal: controller.signal,
      });
      if (!response || controller.signal.aborted) return;

      if (!response.ok) throw new Error(`Request failed (${response.status})`);
      const repositories: Repository[] = await response.json();
      if (!Array.isArray(repositories)) throw new Error("Expected a repository list");
      if (!controller.signal.aborted) setLoad({ status: "ready", repositories });
    } catch {
      if (!controller.signal.aborted) {
        setLoad({ status: "error", message: "Could not load repositories. Please try again." });
      }
    }
  }

  function openDialog() {
    setQuery("");
    setSelectedId(null);
    setShowPreview(false);
    dialog.current?.showModal();
    void loadRepositories();
  }

  return (
    <>
      <button type="button" onClick={openDialog} aria-haspopup="dialog" className={primaryButton}>
        <DashboardIcon name="plus" />
        Connect repository
      </button>

      <dialog
        ref={dialog}
        aria-labelledby={titleId}
        onClose={() => {
          if (!dialog.current?.open) request.current?.abort();
        }}
        className="fixed inset-0 m-auto max-h-[calc(100dvh-2rem)] w-[calc(100%-2rem)] max-w-xl flex-col overflow-hidden rounded-2xl border border-zinc-700/80 bg-[#151518] text-zinc-100 shadow-2xl shadow-black/60 scheme-dark backdrop:bg-black/65 backdrop:backdrop-blur-sm open:flex"
      >
        <header className="flex shrink-0 items-start gap-3 border-b border-zinc-800 px-5 py-5 sm:px-6">
          <span className="grid size-10 shrink-0 place-items-center rounded-xl border border-indigo-400/25 bg-indigo-500/15 text-indigo-300">
            <DashboardIcon name="repository" className="size-5" />
          </span>
          <div className="min-w-0 flex-1">
            <h2 id={titleId} className="text-lg font-semibold tracking-tight">
              {preview ? "Repository preview" : "Connect repository"}
            </h2>
            <p className="mt-0.5 text-sm text-zinc-400">
              {preview ? "Review the GitHub repository you selected." : "Choose a repository from your GitHub account."}
            </p>
          </div>
          <button
            type="button"
            aria-label="Close dialog"
            onClick={() => dialog.current?.close()}
            className="grid size-8 shrink-0 cursor-pointer place-items-center rounded-lg text-zinc-400 hover:bg-zinc-800 hover:text-white"
          >
            <DashboardIcon name="close" />
          </button>
        </header>

        <div className="min-h-0 overflow-y-auto px-5 py-5 sm:px-6">
          {preview ? (
            <div className="rounded-xl border border-zinc-800 bg-[#1b1b20] p-4">
              <p className="text-base font-semibold wrap-anywhere">{preview.full_name}</p>
              <p className="mt-1 text-sm text-zinc-400">{preview.private ? "Private repository" : "Public repository"}</p>
              <a
                href={preview.html_url}
                target="_blank"
                rel="noreferrer"
                className="mt-4 inline-flex items-center gap-1 text-sm font-medium text-indigo-300 hover:underline"
              >
                View on GitHub
                <DashboardIcon name="chevron" className="size-3.5" />
              </a>
            </div>
          ) : (
            <>
              {load.status === "loading" && (
                <p role="status" className="flex min-h-32 items-center justify-center gap-3 text-sm text-zinc-400">
                  <span className="size-4 rounded-full border-2 border-indigo-300/30 border-t-indigo-300 motion-safe:animate-spin" aria-hidden="true" />
                  Loading repositories…
                </p>
              )}
              {load.status === "error" && (
                <div className="rounded-xl border border-zinc-800 bg-[#1b1b20] p-4">
                  <p role="alert" className="mb-3 text-sm text-zinc-300">{load.message}</p>
                  <button type="button" onClick={loadRepositories} className={secondaryButton}>Try again</button>
                </div>
              )}
              {load.status === "ready" && repositories.length === 0 && (
                <p role="status" className="py-8 text-center text-sm text-zinc-400">No repositories found in your GitHub account.</p>
              )}
              {load.status === "ready" && repositories.length > 0 && (
                <>
                  <label className="flex items-center gap-2.5 rounded-lg border border-zinc-700 bg-[#101012] px-3 text-zinc-400 focus-within:border-indigo-400">
                    <DashboardIcon name="search" />
                    <span className="sr-only">Search repositories</span>
                    <input
                      type="search"
                      placeholder="Search repositories…"
                      value={query}
                      onChange={(event) => setQuery(event.target.value)}
                      className="min-w-0 flex-1 py-2.5 text-sm text-zinc-100 outline-none placeholder:text-zinc-500"
                    />
                  </label>
                  <fieldset className="mt-3 flex flex-col gap-2">
                    <legend className="sr-only">Select one repository</legend>
                    {visibleRepositories.map((repository) => (
                      <label
                        key={repository.id}
                        className="flex cursor-pointer items-center gap-3 rounded-xl border border-zinc-800 bg-[#1b1b20] px-3 py-2.5 hover:border-zinc-600 has-checked:border-indigo-400/70 has-checked:bg-indigo-500/10 has-focus-visible:outline-2 has-focus-visible:outline-indigo-300"
                      >
                        <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-zinc-800 text-zinc-400">
                          <DashboardIcon name="repository" />
                        </span>
                        <span className="min-w-0 flex-1">
                          <span className="block text-sm font-medium wrap-anywhere">{repository.full_name}</span>
                          <span className="block text-xs text-zinc-400">{repository.private ? "Private" : "Public"}</span>
                        </span>
                        <input
                          type="radio"
                          name={titleId}
                          checked={selectedId === repository.id}
                          onChange={() => setSelectedId(repository.id)}
                          className="size-4 shrink-0 accent-indigo-500"
                        />
                      </label>
                    ))}
                  </fieldset>
                  {visibleRepositories.length === 0 && (
                    <p role="status" className="py-5 text-center text-sm text-zinc-400">No repositories match your search.</p>
                  )}
                </>
              )}
            </>
          )}
        </div>

        <footer className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-t border-zinc-800 bg-[#111114] px-5 py-4 sm:px-6">
          <p className="min-w-0 flex-1 basis-32 text-xs text-zinc-400 wrap-anywhere">
            {preview ? "This preview does not connect the repository." : selected?.full_name || "Select one repository"}
          </p>
          <div className="ml-auto flex gap-2">
            {preview ? (
              <>
                <button type="button" onClick={() => setShowPreview(false)} className={secondaryButton}>Back</button>
                <button type="button" onClick={() => dialog.current?.close()} className={primaryButton}>Done</button>
              </>
            ) : (
              <>
                <button type="button" onClick={() => dialog.current?.close()} className={secondaryButton}>Cancel</button>
                <button type="button" onClick={() => setShowPreview(true)} disabled={!selected} className={primaryButton}>
                  Preview repository
                </button>
              </>
            )}
          </div>
        </footer>
      </dialog>
    </>
  );
}
