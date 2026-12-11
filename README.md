# patchpilot
An automated vulnerability detection and remediation platform for software dependencies, built with Spring Boot and Next.js.

## Patch pull requests

GitHub OAuth signs users in and reads the repositories they can access. To publish patch branches and pull requests, register a [GitHub App](https://docs.github.com/en/apps/creating-github-apps/registering-a-github-app/registering-a-github-app) with **Contents** and **Pull requests** set to **Read and write**, then install it on the repositories you want PatchPilot to update. The signed-in GitHub user also needs write access to the repository.

Set these environment variables for the Spring Boot process, then restart it.

- `PATCHPILOT_GITHUB_APP_ID` — the numeric App ID from GitHub.
- `PATCHPILOT_GITHUB_APP_PRIVATE_KEY_FILE` — the absolute path to the downloaded PEM private key. Store the key outside the repository.

Run a scan, select dependencies, and open **Preview selected**. Review the generated files and click **Create PR** when the preview shows verified upgrades. Each PR targets the scanned branch. After review and merge, developers can pull the branch and run `npm ci`.
