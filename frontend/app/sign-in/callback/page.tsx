"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";

export default function SignInCallback() {
    const router = useRouter();
    const [failed, setFailed] = useState(false);
    useEffect(() => {
        const controller = new AbortController();
        async function completeSignIn() {
            try {
                const response = await fetch("http://localhost:8081/api/auth/me", {
                    credentials: "include",
                    cache: "no-store",
                    signal: controller.signal,
                });
                if (controller.signal.aborted) return;
                if (response.status === 200) {
                    router.replace("/");
                } else if (response.status === 401) {
                    router.replace("/sign-in");
                } else {
                    setFailed(true);
                }
            } catch {
                if (!controller.signal.aborted) setFailed(true);
            }
        }
        void completeSignIn();
        return () => controller.abort();
    }, [router]);
    if (!failed) return null;
    return (
        <main>
            <p role="alert">Unable to verify your session. Reload this page to try again.</p>
        </main>
    );
}
