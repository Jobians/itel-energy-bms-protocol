# Android reference app

## Android releases

The workflow in
[`../.github/workflows/android-release.yml`](../.github/workflows/android-release.yml)
builds the reference app and publishes an APK.

It runs when a tag starting with `v` is pushed, or manually from the Actions
tab:

```bash
git tag v0.1.0
git push origin v0.1.0
```

The tag name becomes `versionName` and the GitHub run number becomes
`versionCode`.

### Optional signing

A signed release APK is produced when these repository secrets exist:

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded release keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Key password |

Create a keystore outside the repository:

```bash
keytool -genkeypair -v \
  -keystore release.keystore \
  -alias bms-monitor \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000

base64 release.keystore > release.keystore.b64
```

Then add the secrets in GitHub under **Settings → Secrets and variables →
Actions**. Do not commit the keystore or the `.b64` file; both are ignored by
Git.

If signing secrets are not configured, the workflow still builds and publishes
the debug-signed APK so the app can be tested. The artifact name records
whether it is a `release` or `debug` build.
