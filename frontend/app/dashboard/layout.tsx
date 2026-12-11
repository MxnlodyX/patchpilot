import { redirect } from "next/navigation";
import { Suspense, type ReactNode } from "react";
import { getSession } from "@/lib/auth/session";
import DashboardShell from "./_components/dashboard-shell";
import "./workspace.css";

export default function DashboardLayout({ children }: LayoutProps<"/dashboard">) {
    return (
        <Suspense fallback={<SessionStatus message="Checking your session…" />}>
            <AuthenticatedShell>{children}</AuthenticatedShell>
        </Suspense>
    );
}

function SessionStatus({ message }: { message: string }) {
    return (
        <main className="grid min-h-svh place-items-center bg-zinc-50 px-4 font-sans text-sm text-zinc-900">
            <p role="status">{message}</p>
        </main>
    );
}

async function AuthenticatedShell({ children }: { children: ReactNode }) {
    const session = await getSession();
    if (session.status === "unauthenticated") {
        redirect("/");
    }
    if (session.status !== "authenticated") {
        return <SessionStatus message="Unable to verify your session. Reload this page to try again." />;
    }

    return <DashboardShell profile={session.profile}>{children}</DashboardShell>;
}
