"use client";

import Image from "next/image";
import Link from "next/link";
import { useSelectedLayoutSegment } from "next/navigation";
import { useEffect, useId, useRef, useState } from "react";
import { postAuthenticated } from "@/lib/api/client";
import type { AccountProfile } from "@/lib/auth/session";
import { dashboardSections } from "../navigation";
import DashboardIcon from "./dashboard-icon";

function AccountAvatar({ name, url, size, onError }: {
  name: string;
  url: string | null;
  size: number;
  onError: (url: string) => void;
}) {
  return (
    <span className="pp-account-avatar" aria-hidden="true">
      {url ? (
        <Image src={url} alt="" width={size} height={size} unoptimized onError={() => onError(url)} />
      ) : Array.from(name)[0]?.toUpperCase()}
    </span>
  );
}

export default function Topbar({ profile }: { profile: AccountProfile }) {
  const activeSegment = useSelectedLayoutSegment();
  const account = useRef<HTMLDivElement>(null);
  const profileButton = useRef<HTMLButtonElement>(null);
  const panelId = useId();
  const [accountOpen, setAccountOpen] = useState(false);
  const [failedAvatar, setFailedAvatar] = useState<string>();
  const [signingOut, setSigningOut] = useState(false);
  const [error, setError] = useState("");
  const displayName = profile.name || profile.username || "Account";
  const avatarUrl = profile.avatarUrl === failedAvatar ? null : profile.avatarUrl;

  useEffect(() => {
    if (!accountOpen) return;

    function closeOutside(event: PointerEvent) {
      if (event.target instanceof Node && !account.current?.contains(event.target)) setAccountOpen(false);
    }

    document.addEventListener("pointerdown", closeOutside);
    return () => document.removeEventListener("pointerdown", closeOutside);
  }, [accountOpen]);

  async function signOut() {
    if (signingOut) return;
    setSigningOut(true);
    setError("");
    try {
      const response = await postAuthenticated("/api/auth/logout", new AbortController().signal);
      if (response?.ok) window.location.replace("/");
      else if (response) throw new Error("Sign out failed");
    } catch {
      setError("Could not sign out. Try again.");
    } finally {
      setSigningOut(false);
    }
  }

  return (
    <header className="pp-topbar">
      <div className="pp-topbar-inner">
        <Link href="/dashboard" className="pp-brand">
          <DashboardIcon name="brand" className="size-5 shrink-0" />
          PatchPilot
        </Link>
        <nav aria-label="Workspace navigation" className="pp-nav">
          {dashboardSections.map(({ label, href, segment }) => (
            <Link key={href} href={href} aria-current={segment === activeSegment ? "page" : undefined}>
              {label}
            </Link>
          ))}
        </nav>
        <div ref={account} className="pp-session"
          onKeyDown={(event) => {
            if (event.key === "Escape" && accountOpen) {
              event.stopPropagation();
              setAccountOpen(false);
              profileButton.current?.focus();
            }
          }}
          onBlur={(event) => {
            if (!event.currentTarget.contains(event.relatedTarget)) setAccountOpen(false);
          }}>
          <button ref={profileButton} type="button" className="pp-account-trigger"
            aria-label={`Account for ${displayName}`} aria-expanded={accountOpen} aria-controls={panelId}
            onClick={() => setAccountOpen((open) => !open)}>
            <AccountAvatar name={displayName} url={avatarUrl} size={28} onError={setFailedAvatar} />
            <span className="pp-account-trigger-name">{displayName}</span>
            <DashboardIcon name="chevron" className="pp-account-chevron" />
          </button>
          <div id={panelId} className="pp-account-panel" hidden={!accountOpen}>
            <div className="pp-account-profile">
              <AccountAvatar name={displayName} url={avatarUrl} size={36} onError={setFailedAvatar} />
              <div className="pp-account-identity">
                <p>{displayName}</p>
                {profile.username && <p className="pp-help">@{profile.username}</p>}
              </div>
            </div>
            <button type="button" className="pp-account-sign-out" onClick={signOut} aria-disabled={signingOut}>
              <DashboardIcon name="signOut" />
              {signingOut ? "Signing out…" : "Sign out"}
            </button>
            {error && <p role="alert" className="pp-account-error pp-error">{error}</p>}
          </div>
        </div>
      </div>
    </header>
  );
}
