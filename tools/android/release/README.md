# Android Port release signing

The release identity starts with 0.2 (versionCode 2). The application ID is `com.gow3.android.port`. Only the public X.509 certificate and the tools belong in this directory. Its SHA-256 fingerprint is `3c80d0e7c1c1d15de4f80899faef4728e03bb21b470bc43fcf26c3abc92bd574`.

## Key continuity

1. Run `Sign-AndroidPort.ps1` using PowerShell 7 on the signing machine. Supply `-KeyDirectory` if the owner's private signing folder is outside the current workspace. Without a request the script only loads the existing key and verifies a random challenge against the pinned certificate.
2. The private directory contains `android-port.pfx.dpapi`, `android-port.cer` and `certificate.sha256`. The envelope is a PKCS#12 file protected by Windows DPAPI CurrentUser with null optional entropy. No working directory, build ID, random session value or release version is part of the encryption context. Copying that envelope alone to a different Windows account is insufficient.
3. To create a portable backup, pass `-BackupPath` pointing at a new .p12 file on a private offline drive. The script prompts locally for the password and checks the backup certificate. Keep the password separate. Never share or commit the private directory, credentials, or a PFX. If a check fails, stop publication and restore the original key.
4. All future updates require the identical certificate, a higher versionCode, a higher numeric versionName, and a matching APK name and release tag. An ephemeral CI signer cannot update a release install.

## Offline approval

The preparation job builds the reviewed release, checks native libraries and payloads, then uses Android SDK apksig to obtain the v3 signing request for each aligned input. It keeps only unsigned inputs in a temporary job cache. An empty lower-version fixture is only for an isolated emulator install test.

Check the repository, source SHA, CI result, input hashes, app identity and pinned SDK before signing. Use the owner script with `-AndroidV3Request` and `-RequestHash` for the approved v3 data and its SHA-256. Return only the resulting public signatures to OfflineApk. The SDK checks the provided signature against the exact input. Verify the final APK with apksigner, zipalign and the pinned certificate. Install over a signed lower version on a clean Android emulator before publication. Release only the verified APK, then download it through the public URL and recheck its digest.
