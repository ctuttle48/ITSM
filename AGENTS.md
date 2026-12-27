# Review locally before committing or pushing

Work from the user's local `main` checkout. Check the repository root, branch, status and remote tips. Preserve unrelated changes and local commits. Never publish from a detached copy of `main`.

## Preview every proposed release

1. For changes under `app/`, also follow `docs/SETUP.md`. Run the PostgreSQL suite, use the self-hosted preview on port 8090, and verify the browser workflows with synthetic data. The original preview on port 8080 remains a separate app. Do not copy server files or its data into GitHub Pages.
2. Keep the public demo self-contained in `frontend/`. Never include ticket data, credentials, or files from `.itsm-demo/`. Update the asset versions in `frontend/index.html` when scripts or styles change so returning visitors get the new version.
3. Run `java tests/PreviewTest.java` from the repository root with a JDK 17+ (the Windows portable JDK may be in `../.tools/jdk*/bin/`). The test uses a temporary store.
4. Launch `.\start.cmd` on Windows or `java backend/ServiceCenter.java --open` elsewhere. Restart the matching preview if the Java code changed. Use the actual port printed by the launcher or recorded in `.itsm-demo/port`. Confirm that the latest files from this checkout are served.
5. Verify the page in a browser and exercise changed behavior with fictional data. Test the static frontend too if it changed. Keep the local preview running, share its clickable link and summarize the changes in plain language. Fix a failed preview or explain the blocker before proceeding.

## Wait for the user's approval

Show the proposed commit messages and which branches will be pushed. Ask for explicit approval **after** showing the local preview. Wait for the reply before committing or pushing. A single approval can cover both `main` and `gh-pages` when both are listed. If the proposed changes differ from what was reviewed, preview them again and obtain fresh approval.

## Publish only after approval

1. Stage only the reviewed files in the local `main` checkout. Check the staged diff, commit with the approved message and push to `origin/main`. Do not force-push.
2. Publish the exact approved `main:frontend` tree at the root of `gh-pages`, including `.nojekyll`. Use a separate clean worktree for the Pages branch only. Ensure it matches `origin/gh-pages` first. From that worktree, `git restore --source=main:frontend --staged --worktree -- .` stages the frontend snapshot. Review the diff before committing. Skip an empty Pages commit. Push `gh-pages` and remove only the clean temporary worktree.
3. Fetch and confirm local `main` matches `origin/main` and `git diff --exit-code origin/main:frontend origin/gh-pages` is clean. Check the working tree. Verify the rendered [live site](https://ctuttle48.github.io/ITSM/) and its deployed assets after Pages updates. Report any remaining differences or delay.
