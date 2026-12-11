# Ad-iós

An ad-free, privacy-focused YouTube app for Android.

- **No ads, ever.** Videos are played straight from their own streams (via [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)), so ads are never requested.
- **Subscriptions stay on your phone.** Your feed is built from each channel's public RSS feed. You don't need an account and nothing is tied to you.
- **SponsorBlock** skips sponsor reads, self-promotion and "like and subscribe" segments. Lookups use hashed prefixes, so the server can't tell which video you're watching.
- Search, quality cap (480p–4K), fullscreen, picture-in-picture, "Share to Ad-iós", and opening YouTube links directly.
- Optional one-time **Copy from my YouTube account** using a read-only token.
- **Check for updates** in Settings reads this repo's GitHub releases.

## Building

Every push to `main` builds a signed APK with GitHub Actions and publishes it as a release (`v0.1.<run number>`).

### Signing key (repo secrets)

Add these under *Settings → Secrets and variables → Actions*:

| Secret | Value |
|---|---|
| `ADIOS_KEYSTORE_BASE64` | `base64 -w0 your-key.jks` |
| `ADIOS_KEYSTORE_PASSWORD` | keystore password |
| `ADIOS_KEY_ALIAS` | key alias |
| `ADIOS_KEY_PASSWORD` | key password |

Without them, the workflow signs with a throwaway debug key, which changes on every run, so each update would need an uninstall first.

## Optional: "Copy from my YouTube account"

This needs a free Google Cloud project, set up once:

1. In [Google Cloud Console](https://console.cloud.google.com/), create a project and enable **YouTube Data API v3**.
2. Under **Google Auth Platform → Audience**, keep the app in **Testing** and add your own Google account as a test user.
3. Under **Clients**, create an **Android** OAuth client with package name `com.wellsey.adios` and the **SHA-1 of your signing key** (`keytool -list -v -keystore your-key.jks`).
4. In the app, go to **Settings → Copy from my YouTube account**.

While the project is in Testing, Google expires the grant after 7 days. That only matters if you sync again, because your copied subscriptions stay on your phone. You can also skip this whole section and import your `subscriptions.csv` from [Google Takeout](https://takeout.google.com/takeout/custom/youtube).

## Opening YouTube links in Ad-iós

On Android 12+, go to *Settings → Apps → Ad-iós → Open by default → Add links* and tick the YouTube domains. "Share → Ad-iós" works without this.

## Licence

GPL-3.0. Ad-iós uses NewPipeExtractor and adapts NewPipe's YouTube data source and PO token code (`player/YoutubeHttpDataSource.java`, `potoken/`), all GPL-3.0.
