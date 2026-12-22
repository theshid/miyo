---
name: miyo-release
description: Prepare, publish or verify Miyo Android releases for theshid/miyo, including the signed APK, GitHub Pages in-app update feed and the public Netlify site backed by theshid/miyo-releases. Use for Miyo release and distribution tasks.
---

# Miyo Android releases

Run commands from the root of the SaikouV2 checkout. Confirm `origin` points at `theshid/miyo`. Read `.github/workflows/release.yml` and `docs/self-update-and-release.md` for the current signing, update and recovery details. A main branch push saves code. A `vX.Y.Z` tag push publishes to users. Only push a release tag when public distribution is authorized.

## Prepare

1. Check the branch, worktree, remote HEAD, both repositories' latest releases and the [live update manifest](https://theshid.github.io/miyo/update.json). Check for an existing tag on both repositories before choosing a new version.
2. Set `versionName` in `app/build.gradle.kts` to the version without its leading v and advance `versionCode` past the published integer. Review the exact staged files. Keep signing material, server credentials and local settings out of Git.
3. Run the same checks as CI. Scan the assembled APK as well as the source. A locally assembled unsigned release is suitable for scanning only.

```sh
python3 -B scripts/check_mobile_release.py
python3 -B -m unittest discover -s scripts -p 'test_mobile_release.py'
python3 -B -m unittest discover -s backend
./gradlew --no-daemon ktlintCheck detekt :domain:testDebugUnitTest :data-android:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
python3 -B scripts/check_mobile_release.py --apk app/build/outputs/apk/release/*.apk
git diff --cached --check
git diff --cached --stat
```

## Publish

Commit the reviewed changes on main. Push main first, then tag the same commit. Use the target version in place of X.Y.Z. If a push times out, check remote refs before retrying.

```sh
tag=vX.Y.Z
git push origin main
git tag "$tag" HEAD
git push origin "refs/tags/$tag"
gh run list --repo theshid/miyo --workflow release.yml --commit "$(git rev-parse HEAD)" --limit 5
gh run watch RUN_ID --repo theshid/miyo --exit-status --interval 45
```

CI builds with the existing signing key, publishes `miyo-vX.Y.Z.apk` to [GitHub Releases](https://github.com/theshid/miyo/releases), deploys `update.json` to Pages, and mirrors the signed file as `miyo.apk`. The optional mirror job may succeed without uploading if the mirror token is missing.

## Verify distribution

- Check the published tag, APK and SHA-256 against the manifest. Confirm the version code, version name, download URL, and mandatory update policy. Allow for CDN caching.
- The [public website](https://miyo-app.netlify.app/) reads the first asset and tag from [the mirror's latest release](https://api.github.com/repos/theshid/miyo-releases/releases/latest). Its fallback is the [stable APK URL](https://github.com/theshid/miyo-releases/releases/latest/download/miyo.apk). A routine app update requires no Netlify redeploy. Verify these paths directly. Clicking the site's button also triggers a Discord download notification.
- Download the public APK and the canonical APK into a temporary directory, compare both with the manifest checksum, run the credential guard and check the signer with Android SDK `apksigner verify --print-certs` against the prior release. Report any unavailable channel separately.
- If only a CI job failed transiently, use `gh run rerun RUN_ID --failed --repo theshid/miyo` and verify again. If the mirror was skipped, copy the canonical signed download under the exact basename `miyo.apk` into a release of the same tag on `theshid/miyo-releases`. Verify the first asset and hash. The older `miyo-release` helper only publishes the mirror. Avoid moving published tags, changing signing keys, or overwriting unrelated artifacts.
- Report the commit, release link, website, APK and verification results. Publishing the APK does not change any VPS credentials or enable paid AI.
