import { redirect } from "next/navigation";
import { Suspense, type ReactNode } from "react";
import { getSessionStatus } from "@/lib/auth/session";
import DashboardShell from "./_components/dashboard-shell";

export default function DashboardLayout({ children }: LayoutProps<"/dashboard">) {
    return (
        <Suspense fallback={<SessionStatus message="Checking your session…" />}>
            <AuthenticatedShell>{children}</AuthenticatedShell>
        </Suspense>
    );
}

function SessionStatus({ message }: { message: string }) {
    return (
        <main className="grid min-h-svh place-items-center bg-[#0b0b0d] px-4 font-sans text-sm text-zinc-200">
            <p role="status">{message}</p>
        </main>
    );
}

async function AuthenticatedShell({ children }: { children: ReactNode }) {
    const status = await getSessionStatus();
    if (status === "unauthenticated") {
        redirect("/");
    }
    if (status === "unavailable") {
        return <SessionStatus message="Unable to verify your session. Reload this page to try again." />;
    }

    return <DashboardShell>{children}</DashboardShell>;
}
