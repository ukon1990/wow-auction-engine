# Tradewright desktop app

Kotlin + Compose Desktop shell around the website (KCEF/Chromium). Contract and behaviour:
[`docs/desktop-app.md`](../docs/desktop-app.md).

Needs JDK 25 (Gradle toolchain). The first start downloads the browser bundle to `~/.tradewright-app/kcef-bundle`.

```sh
./gradlew run                       # start against https://tw.jonaskf.net/<siteLocale>/app
./gradlew run -Psite=http://localhost:4200/en/app   # against a local frontend (TRADEWRIGHT_URL works too; the jar takes --site <url>)
./gradlew test                      # unit tests
./gradlew createDistributable       # app folder in build/compose/binaries/main/app
./gradlew packageDistributionForCurrentOS -Pversion=0.2.0  # msi / dmg / deb (deb needs dpkg)
```

Local testing without S3: `TRADEWRIGHT_RELEASES_URL=file:///path/to/releases/`,
`TRADEWRIGHT_DATA_BASE_EU=file:///path/to/data/`, `TRADEWRIGHT_HOME=/tmp/tw-home` (own settings and cache; link
`kcef-bundle` from `~/.tradewright-app` to skip the download). `TRADEWRIGHT_DEBUG_PORT=9333` opens the DevTools
port, so `http://localhost:9333/json` lists the page for scripted tests.
