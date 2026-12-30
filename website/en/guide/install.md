# Download and install

## Choose a package

You need a TV or TV box with Android 8.0 or later. Every version comes with three packages on [Releases](https://github.com/Gladtbam/koi-tv/releases):

| Package | For |
| --- | --- |
| `koi-<version>-armeabi-v7a.apk` | 32-bit systems (most low-end and mid-range boxes) |
| `koi-<version>-arm64-v8a.apk` | 64-bit systems |
| `koi-<version>-universal.apk` | When you don't know which one you have. Contains both 32-bit and 64-bit, so it is larger |

All three packages have the same signature, and you can install a new version over the old one. If you don't know whether your system is 32-bit or 64-bit, install the universal package first and look at the version in **Settings → About**. The part in parentheses is what the app is actually running as, for example "0.8.0 · Universal (64-bit)". You can then install the matching package over it.

Each package also has a no-telemetry build with `no-telemetry` in its file name, for example `koi-<version>-no-telemetry-arm64-v8a.apk`. It has no error reporting and sends nothing to the developer. Everything else is the same. You can install either build over the other.

## Update on the TV

When there is a new version, Koi tells you after it opens. You can also check yourself in **Settings → About → Check for updates**. After you press **Update**:

1. Koi downloads the package and checks its signature. A dialog shows the progress, and you can cancel.
2. The system installer opens. Confirm the update there. The first time, the system asks you to allow Koi to install apps.
3. The system shows the progress of the installation, and Koi closes while it runs. When it is done, choose **Open** to go to the new version of Koi. Your settings and accounts are kept.

Koi checks at most once a day. You can turn this off in **Settings → About → Check for updates automatically**. If you close the system installer by accident, go back to Koi and choose **Open the installer again**. You don't have to download the package again.

### Update from v0.10.0

On Android 9 and 10, v0.10.0 wrongly reports that the package has a different signature from the installed Koi. Download the new version from Releases and install it over the old one once. Your settings and accounts are kept, and updating on the TV works from then on.

## Test builds

When you turn on **Settings → About → Receive test builds**, Koi checks for test builds instead. They are built automatically after every change to the code and are found in the [ci pre-release](https://github.com/Gladtbam/koi-tv/releases/tag/ci). You get changes sooner, but these builds aren't fully tested.

- Test builds and stable releases have the same signature, so you can install either over the other. To go from a test build back to stable releases, turn this off. Koi offers the next stable release that is newer than your test build; it may have the same version number.
- Test builds older than v0.31 may not find newer ones. Download a new version and install it over the old one once, and updating works again.

## Download mirror

Koi connects to GitHub to check for updates and to download new versions and font packs. If GitHub is unreachable or very slow, you can enter a mirror address in **Settings → About → Download mirror**, for example `https://gh.example.com`. Mirrors in the style of gh-proxy work, where the original address follows the mirror address. When you save, Koi connects to the mirror once and tells you whether it works.

- Koi still tries GitHub directly first. It only switches to the mirror when GitHub is unreachable or a download turns out to be very slow.
- Koi doesn't come with a mirror. A mirror can see your TV's IP address and what is downloaded, so use one you run yourself or trust.
- Koi checks the signature of packages and the checksum of font packs. Files changed by a mirror are not used.
- The mirror address is not included when you export settings, and it is not synced between TVs.
