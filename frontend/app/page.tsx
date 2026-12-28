import type { Metadata } from "next";
import { publicApiBaseUrl } from "@/lib/api/base-url";
import styles from "./sign-in.module.css";

export const metadata: Metadata = {
  title: "Sign in",
};

const oauthSignInUrl =
  process.env.OAUTH_SIGNIN_ROUTE || `${publicApiBaseUrl}/oauth2/authorization/github`;

export default function SignIn() {
  return (
    <main className={styles.page}>
      <section className={styles.card} aria-labelledby="sign-in-title">
        <div className={styles.brand}>
          <span className={styles.mark} aria-hidden="true">
            <svg viewBox="0 0 24 24" width="32" height="32" fill="none">
              <path
                d="M12 2.75 20 6v5.5c0 4.7-3.2 7.9-8 9.75-4.8-1.85-8-5.05-8-9.75V6l8-3.25Z"
                stroke="currentColor"
                strokeWidth="1.5"
                strokeLinejoin="round"
              />
              <path
                d="m9.5 10-2 2 2 2m5-4 2 2-2 2m-1.7-5-1.6 6"
                stroke="currentColor"
                strokeWidth="1.4"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
            </svg>
          </span>
          PatchPilot
        </div>

        <h1 id="sign-in-title" className={styles.heading}>Sign in</h1>
        <p className={styles.description}>
          Use your GitHub account to access your workspace.
        </p>

        <a
          className={styles.github}
          href={oauthSignInUrl}
        >
          <svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="currentColor">
            <path d="M12 .75a11.25 11.25 0 0 0-3.56 21.92c.56.1.77-.25.77-.54l-.01-2.1c-3.13.68-3.8-1.33-3.8-1.33-.51-1.3-1.25-1.65-1.25-1.65-1.02-.7.08-.68.08-.68 1.13.08 1.73 1.16 1.73 1.16 1 1.72 2.63 1.22 3.27.93.1-.73.39-1.22.71-1.5-2.5-.29-5.13-1.26-5.13-5.57 0-1.23.44-2.24 1.16-3.03-.12-.28-.5-1.43.11-2.98 0 0 .95-.3 3.1 1.16a10.8 10.8 0 0 1 5.64 0c2.15-1.46 3.1-1.16 3.1-1.16.61 1.55.23 2.7.11 2.98.72.79 1.16 1.8 1.16 3.03 0 4.32-2.64 5.28-5.15 5.56.4.35.76 1.03.76 2.08l-.01 3.1c0 .3.2.65.77.54A11.25 11.25 0 0 0 12 .75Z" />
          </svg>
          Continue with GitHub
        </a>
      </section>
    </main>
  );
}
