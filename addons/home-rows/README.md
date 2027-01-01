# Home rows

A background helper for the [Clean Your TV](../../README.md) launcher's scenic home screen. With it installed,
pressing **Down** on an app shows two rows under the dock: **Continue watching** and **Recommended**, with
posters, for whatever that app shares with the TV's home screen. OK on a card opens it in that app.

It has no screen and no tile of its own. The launcher has no network permission and cannot read other apps'
rows, so this app does both and hands the launcher the result.

Tested on a Hisense HiSmartTV A4 (43A52EXAT), Android TV 9, where Netflix's Recommended row came up with posters.

![The Recommended row under Netflix, posters blanked out](screenshot.jpg)

## Permissions

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | Download poster pictures over `https`, from the address the publishing app put in its row. Nothing else is sent anywhere. |
| `android.permission.READ_TV_LISTINGS` | Read the rows other apps share (`TvContract.WatchNextPrograms` and `PreviewPrograms`). Runtime permission; grant it with `pm grant`. |
| `com.android.providers.tv.permission.READ_EPG_DATA` | Open the TV provider those rows live in. Granted at install. |

What someone watches passes through this app, so its provider answers only an app signed with the same key.
Posters are kept in the app's cache (at most 20 MB); their file names are hashes. No background service, no
polling, no accounts, no analytics. It reads only when the launcher asks.

## Build and install

Build this app and the launcher on the same computer, so both are signed with the same key.

**Windows (Docker, no local JDK needed):**

```powershell
tools\docker-build.ps1 -Project addons\home-rows -Tasks testReleaseUnitTest,lintRelease,assembleRelease
```

**macOS / Linux:**

```bash
cd addons/home-rows && ./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease && cd ../..
```

Install, then grant the permission:

```bash
adb install -r addons/home-rows/app/build/outputs/apk/release/app-release.apk
adb shell pm grant io.github.cleanyourtv.homerows android.permission.READ_TV_LISTINGS
```

Remove it with `adb uninstall io.github.cleanyourtv.homerows`. The launcher then shows no rows.

## What the launcher reads

| Address | Answer |
|---|---|
| `content://io.github.cleanyourtv.homerows/rows` | `package`, `kind` (0 continue watching, 1 recommended), `title`, `poster`, `intent`, `progress` (0 to 100), `left` (minutes still to watch). At most 20 cards per app and kind. |
| `content://io.github.cleanyourtv.homerows/poster?u=<poster>` | That poster as a small JPEG, or an error when there is none. |

## Limits

- Only what apps share shows up. Some share nothing, or only one of the two rows.
- A poster that cannot be fetched or read leaves a card with its title.
