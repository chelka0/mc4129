<div align="center">
  <img src="gr_logo.png">
  <br><br>

  **A patched Minecraft Launcher 1.6.44 for legacy OS X**

  <br> 
</div>

# What is this?

So, on September 11, 2015 - the Minecraft Launcher version 1.6.44 was released.
That was exactly 4129 days ago, and it was precisely 4129 days later that THIS patched Launcher was built.

This Launcher, which served as the basis - was built for Mac OS X versions ranging from 10.7 to 10.10 and for use with Java 6 (or Java 7-8 if newer). 
In general, most people are using Mac OS X 10.9, so this version is sufficient.


And this Launcher is an enhanced build, put together 4129 days later (yes, that’s the second time I’ve mentioned it :D).

# Why this particular version?

Honestly, it was the first one I came across while looking for a working launcher for Mac OS X 10.7. 
As for the other options: MultiMC couldn't detect Java 6 due to a stupid bug. BetaCraft, despite claiming to support 10.7 - wouldn't launch at all.
And the original launcher could no longer download the necessary archives and versions on its own. Furthermore, it REQUIRED me to log into an account that I had lost long ago.

# Features

<div align="center">
  
# 1. Working offline multi-users and multi-profiles
No need to modify .json files or a registration mechanism that uses valid Mojang/Microsoft email addresses.

At present, there is no legitimate way to sign into a real account without patching the Launcher itself.
Moreover, the original Launcher FORCES you to sign in to an account, 
unless you swap out the .json file for one with a fake user, which will end up working poorly.
  
  <img src="gr_acc.png">

</div>

### Operating principle:

The patched Launcher uses a built-in local server `LionMirrorServer` that replaces Mojang's download and authentication endpoints, allowing it to work fully offline.
Any password works for login, as the server neither reads nor verifies it - everything is sent to the local `http://127.0.0.1:8765/auth/...`.

The same username always yields the same UUID on any machine, while a different username corresponds to a different "player". Like this:
```java
String profileId = UUID.nameUUIDFromBytes(
        ("OfflinePlayer:" + nick).getBytes("UTF-8"))
        .toString().replace("-", "");
```


<div align="center">

---

# 2. Two local news pages
It’s already built-in and doesn’t require the internet.

The client includes two built-in pages: one for version mc4129, featuring a brief backstory and a list of all available versions, 
and another containing Minecraft news from 2014 regarding the release of version 1.7.10.
  
  <img src="gr_web.png">

</div>

### Operating principle:

The original Launcher's built-in news browser opened `mcupdate.tumblr.com`, but it failed with a TLS protocol-version error when Tumblr redirected HTTP to modern HTTPS. This address also redirects to the local `LionMirrorServer`.

The patched Launcher redirects that address to the local server at `http://127.0.0.1:8765/`, so the tab works offline. (You can open both start pages in your browser too :D).

Also, `mirror/startpage.txt` remembers which one opens by default.

When the launcher closes, the local server stops with it. In short: the old client still thinks it is talking to internet services, while in reality its whole "internet" is a small loopback server sitting right beside it.

<div align="center">

---

# 3. 213 game versions from Mojang and Celestia manifests
It’s already built-in and doesn’t require the internet.

They are all located in a local mirror, and therefore do not require an internet connection to download game files.
  
  <img src="gr_v.png">

</div>

### Operating principle:

When the patched launcher starts, its built-in `LionMirrorServer` listens on `127.0.0.1:8765`. The patched jar redirects the old launcher's hardcoded download, library, asset and authentication URLs to that local HTTP server. From the launcher's point of view, nothing unusual happens: it asks for a version manifest, a library, an asset index or a login response, and receives a perfectly ordinary HTTP answer. The difference is that the answer comes from the same machine - usually from the same process.

The server serves the prepared `mirror/` directory. It contains 213 game versions laid out exactly where the old launcher expects them: version jars and JSON files, libraries, asset indexes and objects. `tools/client_prepare.sh` builds this mirror once from the Mojang and Celestia manifests; after that first preparation, launching the versions needs no network at all.

---

# Local mirror and Launcher Guide

**[MaL.md](https://github.com/chelka0/mc4129/blob/main/MaL.md)** — instructions for preparing and using the mirror, as well as for building the Patched Launcher from source.

---

<div align="center">

Fan preservation project, not affiliated with Mojang or Microsoft.
Minecraft, Launcher 1.6.44 and all game files, names and artwork belong
to their respective owners. See `NOTICE`. The MIT license in this
repository covers only the original code written for this project.



**Original client by: Mojang. Patched client (mc4129) by: chelka0 and Arena AI.**
