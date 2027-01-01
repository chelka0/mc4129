# mc4129

A patched Minecraft Launcher 1.6.44 client for OS X 10.7 (Lion) running on
Apple Java 6, with a built-in local mirror server.

The name is the exact distance between the two releases: Launcher 1.6.44 was
released on 11 September 2015, this patched client on 31 December 2026 —
**4129 days** later.

## What this is

- The original 1.6.44 launcher, patched to talk to a local mirror server
  (`http://127.0.0.1:8765`, plain HTTP — this is what makes it work on
  Java 6, where modern TLS endpoints are unreachable).
- The mirror can hold **213 preserved versions**: Pre-Classic, Classic,
  Indev, Infdev, Alpha (including the long-lost a1.1.1 "Seecret Saturday"
  build, byte-patched for its grey-screen bug), Beta, releases 1.0–1.7.10
  and the "Minecraft 2.0" April Fools builds. Everything works fully offline.
- The dead `mcupdate.tumblr.com` news tab is replaced by a local page:
  the mc4129 start page, with a toggle link to a preserved snapshot of the
  original 2014 blog. Your choice is stored in `mirror/startpage.txt`.
- Fake offline login: any `nick@example.com` + any password. Your player
  name is the part before `@`.

**This repository contains no game files.** The mirror with the actual
game versions is prepared separately with `tools/client_prepare.sh`
(see below). See `NOTICE` for details.

## Quick start

### 1. Prepare the mirror (on a modern Mac or PC)

```sh
git clone <this repo>
cd mc4129
sh tools/client_prepare.sh
```

This downloads the official versions from Mojang's piston-meta and the
recovered versions from the Celestia/OmniArchive vaults, and builds a
`mirror/` directory (~700 MB).

Platforms: macOS and Linux work out of the box with a POSIX shell plus
`curl`, `awk`, `sed`, `grep`, `perl`, `unzip`/`zip` and
`shasum`/`sha1sum`. On Debian/Ubuntu install them with
`sudo apt-get install -y curl gawk perl unzip zip`.
On Windows, run the script inside **Git Bash** (from Git for Windows) —
`cmd.exe` and PowerShell cannot run it. Git Bash provides most of the
tools above; if `zip` is missing, install it in your MSYS2/Git Bash
environment (`pacman -S zip`) or use WSL2 with Ubuntu and follow the
Linux steps. `.gitattributes` keeps `*.sh` files LF-only on checkout.

Useful knobs: `OUT=/path/to/mirror`, `ONLY="b1.7.3 1.6.4"`,
`SKIP_ASSETS=1`.

Then copy the prepared `mirror/` contents into
`mc4129.app/Contents/Resources/mirror/` (keep the shipped
`news-header.png`, `blog-assets/` and `startpage.txt`).

### 2. Run on Lion

Copy `mc4129.app` to a machine running OS X 10.7 with Apple Java 6
installed and double-click it. A prebuilt Release zip contains the app
skeleton with `PatchedLauncher.jar` already inside.

In **Edit Profile**, enable "Use old versions" (old alpha / old beta)
and snapshots (for the 2.0 builds) to see the full version list.

## Build from source

`PatchedLauncher.jar` is the original 1.6.44 launcher patched at the
bytecode level (URL splices to the local server; see `scripts/`) with
three original classes compiled in: `LionMain`, `LionMirrorServer`,
`LocalLinkHelper` (see `src/`). The original launcher jar is **not**
included in this repository; you need your own copy to rebuild.
The server and helper are Java 6 compatible:

```sh
javac -source 6 -target 6 -cp <original-1.6.44.jar> -d classes \
    src/LionMain.java src/LionMirrorServer.java src/LocalLinkHelper.java
```

## Legal

Fan preservation project, not affiliated with Mojang or Microsoft.
Minecraft, Launcher 1.6.44 and all game files, names and artwork belong
to their respective owners. See `NOTICE`. The MIT license in this
repository covers only the original code written for this project.

## Credits

Original client by Mojang. Patched client (mc4129) by chelka0.
