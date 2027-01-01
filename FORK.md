# Scenic home: a resting clock, a folding dock and rows under each app

A fork of [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv) with another home screen for its launcher.
Everything else in the repo is theirs and works as before.

![Home at rest: a large clock over the wallpaper, with a small dock](docs/switches/scenic_home.jpg)

**Built and tested on:** Hisense HiSmartTV A4 (43A52EXAT), Android TV 9, build 01.00.00.06.

## What it does

- **At rest** the TV shows a wallpaper, a large clock and a small frosted dock.
- **The first arrow or OK** opens the dock. Left and Right move through every app in one row.
- **Down on an app** shows what that app shares with the TV: Continue watching, then Recommended, with posters. Apps
  that share nothing have no rows.
- **Back, Home or 30 idle seconds** fold it again.
- **The top buttons** are round, and open into a pill with their name when you reach them.
- **The gauge button** opens a panel with CPU, RAM and storage dials, and the open apps as bubbles to pop.
- **Hold OK on a tile** for Uninstall (an app you installed) or Disable (one built into the TV, which opens its App
  info page).

![The dock open](themes/scenic/screenshot.jpg)

![The Recommended row under Netflix, with the posters blanked out for this picture](addons/home-rows/screenshot.jpg)

## The parts

| Part | Where |
|---|---|
| The home screen | `scenic_home` in the launcher, off by default. The [`scenic`](themes/scenic/) theme turns it on |
| The rows and posters | [`addons/home-rows`](addons/home-rows/README.md), a separate app |
| The dials and bubbles | [`addons/capacity-stats`](addons/capacity-stats/README.md#panel), based on the repo's own add-on |
| Held Volume with a quick Home on Android 9 | Offered to the main repo in [#5424](https://github.com/Gathin23/cleanyourtv/pull/5424) |

## Permissions

- The launcher has **no network access**. Home rows has `INTERNET`, only to download posters.
- The launcher asks for **no location** here. The main repo uses it to show the Wi-Fi name, so that name can be missing.
- The launcher adds `REQUEST_DELETE_PACKAGES`, for the Uninstall row. Android still asks you to confirm.
- Home rows reads the rows other apps share (`READ_TV_LISTINGS`). It answers only an app signed with the same key.
- Capacity Stats needs `DUMP` and `PACKAGE_USAGE_STATS` for the bubbles; the dials work without them.

## Build and install

Build all three on the same computer, so they share a signing key. There are no ready-made APKs here.

```bash
TV_HOST=<tv ip> launcher/build-and-install.sh
TV_HOST=<tv ip> tools/theme.sh themes/scenic
```

Then follow [Home rows](addons/home-rows/README.md#build-and-install) and
[Capacity Stats](addons/capacity-stats/README.md) for the two add-ons. Both are optional: without them Home has no rows
and no gauge button.

The launcher comes in every language the main repo has. For a smaller English-only build, add `-PenglishOnly` to the
Gradle command. The new texts were translated with an AI assistant and not checked by native speakers; corrections are
welcome.

To go back to the normal home screen: `TV_HOST=<tv ip> tools/theme.sh --reset`.

## Known limits

- Tried on one TV only, at 1920x1080.
- With every language the launcher is about 652 KB, over the main repo's 640 KB limit. The English-only build is about
  390 KB.
- This branch passes the launcher's unit tests and breaks none of the repo's own, but the TV runs an English-only build of the same home screen on
  an older base. This exact build has not been on a TV.
- Needs `single_row`, which the theme sets.
- The RAM panel, reordering apps and opening a show from its card have had little testing.
