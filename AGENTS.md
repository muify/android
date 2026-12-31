# Agent rules

## Versioning, tags, and GitHub workflows

Version bumps, tags, and GitHub release/workflow runs consume GitHub Actions minutes and
release quota. Treat them as costly and opt-in.

- **Always ask the user before doing any version work.** Never bump `versionName` or
  `versionCode` in `app/build.gradle.kts`, bump a README version, create or push a `v*` tag,
  dispatch a workflow, or publish/edit a GitHub release unless the user explicitly asked for
  that version/release beforehand.
- Do not decide to "just cut a release" after a fix, even a small micro/patch bump. Finish the
  code change, commit if asked, then ask the user whether to version/release.
- Only bump a version or trigger a release automatically when **both** are true:
  1. the user said beforehand to do that version/release, and
  2. the repo changes for it are committed and tests pass.
- Pushing normal commits to `main` does not require a tag or release. Do not push tags, run
  the release workflow, or create GitHub releases as a side effect of an ordinary commit.
- Release tags must match `versionName` without the `v` (for example `1.0.2` and `v1.0.2`) and
  `versionCode` must increase; see [docs/UPDATES.md](docs/UPDATES.md). Keep the same
  `applicationId` and signing key so in-place updates keep user data.
- If a task only makes sense with a new release, stop and ask for approval first rather than
  guessing.
- Any future client release (`linux`, `android`, or `webplayer`) must also update `muify.ir`
  (`muify/webpage`: download links, version badges in both Persian and English,
  `deploy/mirror/install.sh`, mirrored assets in `/srv/muify-site/downloads/`, and redeploy to
  `muify.ir`) as well as `muify/muify.github.io` (`website`) download links.

## Branching and `main` hygiene

- Work directly on `main` (synced with `origin/main`) unless the user explicitly asks for a
  feature branch or pull request.
- If a temporary branch or worktree is created, verify non-breaking behavior, merge it into
  `main` promptly, remove the worktree, and delete the branch once merged so stale branches
  do not accumulate.
- Never leave uncommitted changes or unpushed commits stranded on an old release or feature
  branch.
