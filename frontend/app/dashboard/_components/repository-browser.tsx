"use client";

import Link from "next/link";
import { useState } from "react";
import DashboardIcon from "./dashboard-icon";
import { useWorkspaceData, type GitHubRepository } from "./workspace-data";

export default function RepositoryBrowser() {
  const [query, setQuery] = useState("");
  const { load, retry } = useWorkspaceData<GitHubRepository[]>("/api/github/repositories/getrepo");

  if (load.status === "loading") return <p className="pp-card pp-empty" role="status">Loading repositories…</p>;
  if (load.status !== "ready") {
    return <div className="pp-card pp-empty"><p role="alert">Could not load repositories.</p>
      <button className="pp-button" type="button" onClick={retry}>Retry</button></div>;
  }

  const visible = load.data.filter(({ full_name }) => full_name.toLowerCase().includes(query.trim().toLowerCase()));

  return (
    <section className="pp-card pp-repositories" aria-label="GitHub repositories">
      <div className="pp-list-toolbar">
        <label className="pp-search">
          <DashboardIcon name="search" /><span className="sr-only">Search repositories</span>
          <input type="search" placeholder="Search repositories…" value={query} onChange={(event) => setQuery(event.target.value)} />
        </label>
        <span className="pp-help">{visible.length} shown</span>
      </div>
      {visible.length === 0 ? <p className="pp-empty" role="status">{load.data.length ? "No repositories match your search." : "No repositories are available."}</p> : (
        <ul className="pp-rows">
          {visible.map((repository) => (
            <li key={repository.id} className="pp-repository-row">
              <span className="pp-icon-box"><DashboardIcon name="repository" /></span>
              <div className="min-w-0">
                <a className="pp-row-title" href={repository.html_url} target="_blank" rel="noreferrer">{repository.full_name}</a>
                <p className="pp-help">{repository.private ? "Private repository" : "Public repository"}</p>
              </div>
              <Link href={`/dashboard?repo=${repository.id}`} className="pp-button pp-button-small" aria-label={`Scan ${repository.full_name}`}>
                Scan <DashboardIcon name="chevron" />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
