# Google Play release readiness

## Prepared

- The existing Play Console account now shows an AstroDroid app dashboard. `AstroDroid` and package `com.ede.astrodroid` were entered and the package was confirmed available.
- Android target API is **36** (`targetSdk = 36` in `app/build.gradle`). Keep API 36 for Play submissions.
- Minimum Android API is 30. The prepared first release uses version 1.0 / versionCode 1.
- A dedicated Cloud project `astrodroid-play-2026` was created and the Google Play Android Developer API enabled.
- A dedicated publisher service account `astrodroid-play-publisher` was created in that Cloud project without project-level IAM roles.
- A dedicated PKCS#12 upload key is stored in the machine's protected app-specific signing directory; its password is in login Keychain. Alias: `astrodroid-upload`. The certificate is SHA-256 fingerprint `74:5A:61:84:BC:9B:B0:79:FB:46:0D:70:50:66:7C:4D:05:0D:D4:89:75:FD:DD:4A:FD:6F:25:65:1A:7B:BC:71`.
- A signed version 1 AAB was built locally at `app/build/outputs/bundle/release/app-release.aab`. `jarsigner -verify` passed and the signer fingerprint matches the upload key.
- The first manual AAB upload is now released on Play Console's **Internal testing** track as **AstroDroid 1.0 (1)**. Play shows it available to internal testers, released Dec 2, 2026, and targeting API 36. The AstroDroid internal email list is selected and has four users. Release note: “Explore the night sky with AstroDroid.” with a link to `https://github.com/ede73/AstroDroid`.
- `.github/workflows/android-release.yml` is manual-only. It supports a separate `build_verify` action and an explicit `publish_artifact_internal` action for publishing an exact earlier artifact to Internal testing. It has no push, PR, merge, or tag trigger and no Production option.
- Store copy, privacy policy, and a 1024 × 500 feature graphic are drafted in this directory. The app menu now has a privacy policy link to the repository policy page.

## Owner actions / remaining

- Make an encrypted second copy of the upload keystore in the owner's chosen offline backup location. Do not use the Android debug key.
- In Cloud Console, create and download a JSON key for the dedicated service account. Keep the file private; do not paste it into chat or commit it.
- Invite that service account in Play Console and grant only AstroDroid app access required to view app/release information and publish to Internal testing. Do not grant account administration or Production access.
- Configure GitHub environment `android-internal-testing` with secrets `ASTRODROID_UPLOAD_KEYSTORE_BASE64`, `ASTRODROID_UPLOAD_STORE_PASSWORD`, `ASTRODROID_UPLOAD_KEY_ALIAS`, `ASTRODROID_UPLOAD_KEY_PASSWORD`, and `ASTRODROID_PLAY_SERVICE_ACCOUNT_JSON`; set repository variable `ASTRODROID_RELEASE_ACTORS` to a JSON array of allowed GitHub actors.
- Keep this first release on Internal testing only. Do not promote it to Production unless the owner explicitly requests a production release.
- Add the public privacy-policy URL in Play Console. The policy URL is usable once these changes are on the default branch. Verify the in-app privacy link after that page is public.
- Capture and approve clean store screenshots from the release build; the existing S11 evidence screenshot is a build/UI check, not a finished store screenshot.
- Complete support contact, category, content rating, target audience, ads, app access, Data safety, and other Play Console declarations against the release build. Confirm the permanent Free price choice and the default automatic-protection behavior.
- The account owner must personally review any remaining policy/export declarations and perform final Play Console submission.
- The GitHub release workflow is on branch `codex/play-store-readiness`, pushed for review but not merged. The `android-internal-testing` environment is not present in GitHub yet, so its signing/publisher secrets and `ASTRODROID_RELEASE_ACTORS` variable still need configuration after the workflow is merged.
- The first AAB was built from refreshed local source commit `399f5e8`. A current tree diff against `origin/main` confirms the horizon capture and panorama app code is already present upstream; GitHub `main` is a valid source for future builds. The local history is ahead by commit ancestry, but its remaining tree differences are a duplicate README section, a comment wording change, and local UI evidence screenshots.
- Create/download the AstroDroid service-account JSON key and grant only the minimum app-level Internal testing permission in Play Console. The JSON key must stay private and must not be pasted into chat or committed.
