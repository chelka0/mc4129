<div align="center">
  <img src="gr_logo.png">
  <br><br>

  **Tutorial on preparing a local mirror for the Launcher and building Patched Launcher from source**

  <br> 
</div>

# Quick start

<div align="center">

## 1. Prepare the mirror (on a modern Mac or PC)

</div>

```sh
git clone <this repo>
cd mc4129
sh tools/client_prepare.sh
```

This downloads the official versions from Mojang's `piston-meta` and the
recovered versions from the Celestia/OmniArchive vaults, and builds a
`mirror/` directory (It will download about 500-700 MB and take about 10-20 minutes to download).

## Platforms: 

macOS and Linux work out of the box with a POSIX shell plus
`curl`, `awk`, `sed`, `grep`, `perl`, `unzip`/`zip` and
`shasum`/`sha1sum`. 

On Debian/Ubuntu install them with
`sudo apt-get install -y curl gawk perl unzip zip`.


On Windows, run the script inside **Git Bash** (from Git for Windows) —
`cmd.exe` and PowerShell cannot run it. Git Bash provides most of the
tools above; if `zip` is missing, install it in your MSYS2/Git Bash
environment (`pacman -S zip`) or use WSL2 with Ubuntu and follow the
Linux steps. `.gitattributes` keeps `*.sh` files LF-only on checkout.

## Useful knobs: 

`OUT=/path/to/mirror`, `ONLY="b1.7.3 1.6.4"`,
`SKIP_ASSETS=1`.

Then copy the prepared `mirror/` contents into
`mc4129.app/Contents/Resources/mirror/` (keep the shipped
`news-header.png`, `blog-assets/` and `startpage.txt`).

<div align="center">

---

## 2. Run on a legacy OS X machine

</div>

Copy `mc4129.app` to a machine running Mac OS X 10.7-10.10 with Apple Java 6 installed (or Java 7-8 if newer) 
and double-click it. A prebuilt Release zip contains the app
skeleton with `PatchedLauncher.jar` already inside.

In `Edit Profile`, enable "Use old versions" (old alpha / old beta)
and snapshots (for the 2.0 builds) to see the full version list.

# Build from source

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

---

<div align="center">

Fan preservation project, not affiliated with Mojang or Microsoft.
Minecraft, Launcher 1.6.44 and all game files, names and artwork belong
to their respective owners. See `NOTICE`. The MIT license in this
repository covers only the original code written for this project.



**Original client by: Mojang. Patched client (mc4129) by: chelka0 and Arena AI.**
