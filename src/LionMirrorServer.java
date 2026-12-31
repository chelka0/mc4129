import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Локальный раздаточник для патченого лаунчера 1.6.44 на OS X 10.7 (Java 6).
 * Только стандартная библиотека Java 6, без Python и без TLS:
 * слушает 127.0.0.1:8765 и раздаёт файлы из папки mirror/ рядом с jar.
 */
public class LionMirrorServer implements Runnable {
    static final int PORT = 8765;
    static final String ACCESS_TOKEN = "0123456789abcdef0123456789abcdef";
    static final String DEFAULT_CLIENT_TOKEN = "11111111-2222-3333-4444-555555555555";
    static String lastNick = "Steve";
    static String lastClientToken = DEFAULT_CLIENT_TOKEN;

    private final File mirrorRoot;
    private final int port;

    public LionMirrorServer(File mirrorRoot, int port) {
        this.mirrorRoot = mirrorRoot;
        this.port = port;
    }

    public static LionMirrorServer startDefault() throws Exception {
        LionMirrorServer server = new LionMirrorServer(findMirrorDir(), PORT);
        Thread t = new Thread(server, "lion-mirror");
        t.setDaemon(true);
        t.start();
        return server;
    }

    static File findMirrorDir() {
        String prop = System.getProperty("patched.mirror.dir");
        if (prop != null) {
            return new File(prop);
        }
        try {
            java.security.CodeSource cs = LionMirrorServer.class.getProtectionDomain().getCodeSource();
            if (cs != null && cs.getLocation() != null) {
                File loc = new File(cs.getLocation().toURI());
                File parent = loc.isDirectory() ? loc : loc.getParentFile();
                if (parent != null) {
                    File m = new File(parent, "mirror");
                    if (m.isDirectory()) {
                        return m;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new File("mirror");
    }

    public void run() {
        ServerSocket ss = null;
        try {
            ss = new ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"));
            System.err.println("Patched launcher local mirror: http://127.0.0.1:"
                    + port + "  mirror=" + mirrorRoot.getAbsolutePath());
            while (true) {
                Socket s = ss.accept();
                new Thread(new MirrorHandler(s, mirrorRoot)).start();
            }
        } catch (Throwable t) {
            System.err.println("Локальный сервер остановлен/не запустился: " + t);
        } finally {
            if (ss != null) {
                try { ss.close(); } catch (Throwable ignored) { }
            }
        }
    }

    // ---------- общие утилиты ----------

    static String digestHex(File f, String algo) throws Exception {
        MessageDigest md = MessageDigest.getInstance(algo);
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) {
                    md.update(buf, 0, n);
                }
            }
        } finally {
            in.close();
        }
        return hex(md.digest());
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (int i = 0; i < bytes.length; i++) {
            sb.append(String.format("%02x", bytes[i] & 0xff));
        }
        return sb.toString();
    }

    static String cleanNick(String raw) {
        if (raw == null) {
            return "Steve";
        }
        String s = raw.trim();
        int at = s.indexOf('@');
        if (at >= 0) {
            s = s.substring(0, at);
        }
        s = s.replaceAll("[^A-Za-z0-9_]", "");
        if (s.length() > 16) {
            s = s.substring(0, 16);
        }
        return s.length() == 0 ? "Steve" : s;
    }

    static String profileId(String nick) {
        try {
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + nick).getBytes("UTF-8"))
                    .toString().replace("-", "");
        } catch (Exception e) {
            return "00000000000000000000000000000000";
        }
    }

    static String jsonEscape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                sb.append("\\\"");
            } else if (c == '\\') {
                sb.append("\\\\");
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static String jsonString(String body, String key) {
        if (body == null) {
            return null;
        }
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher m = p.matcher(body);
        if (!m.find()) {
            return null;
        }
        return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\").replace("\\/", "/");
    }

    static boolean jsonBool(String body, String key) {
        if (body == null) {
            return false;
        }
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(true|false)");
        Matcher m = p.matcher(body);
        return m.find() && "true".equals(m.group(1));
    }
}

class MirrorHandler implements Runnable {
    private final Socket socket;
    private final File mirrorRoot;

    MirrorHandler(Socket socket, File mirrorRoot) {
        this.socket = socket;
        this.mirrorRoot = mirrorRoot;
    }

    public void run() {
        InputStream in = null;
        OutputStream out = null;
        try {
            socket.setSoTimeout(60000);
            in = new BufferedInputStream(socket.getInputStream());
            out = socket.getOutputStream();
            String requestLine = readLine(in);
            if (requestLine == null) {
                return;
            }
            String[] parts = requestLine.trim().split("\\s+");
            if (parts.length < 2) {
                return;
            }
            String method = parts[0].toUpperCase();
            String path = parts[1];
            MapHolder headers = new MapHolder();
            String line;
            while ((line = readLine(in)) != null && line.length() > 0) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim().toLowerCase(), line.substring(colon + 1).trim());
                }
            }
            int len = 0;
            String cl = headers.get("content-length");
            if (cl != null) {
                try { len = Integer.parseInt(cl); } catch (NumberFormatException ignored) { }
            }
            byte[] body = new byte[0];
            if (len > 0) {
                body = readFully(in, len);
            }
            route(method, path, headers, body, out);
            out.flush();
        } catch (Throwable t) {
            try {
                if (out != null) {
                    writeAscii(out, "HTTP/1.0 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n");
                    out.flush();
                }
            } catch (Throwable ignored) { }
        } finally {
            closeQuiet(in);
            closeQuiet(out);
            try { socket.close(); } catch (Throwable ignored) { }
        }
    }

    // минимальный контейнер заголовков без Java 7+ удобств
    static class MapHolder {
        private final java.util.Map<String, String> map = new java.util.HashMap<String, String>();
        void put(String k, String v) { map.put(k, v); }
        String get(String k) { return map.get(k); }
    }

    private void route(String method, String path, MapHolder headers, byte[] body, OutputStream out) throws Exception {
        // отсекаем query string
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        if (path.startsWith("/auth/")) {
            handleAuth(method, path, body, out);
            return;
        }
        if (path.startsWith("/dl/") || path.startsWith("/lib/") || path.startsWith("/res/") || path.startsWith("/blog-assets/")) {
            handleStatic(method, path, headers, out);
            return;
        }
        if (path.equals("/switch-blog")) {
            setStartPage("blog");
            handleBlog(method, out);
            return;
        }
        if (path.equals("/switch-mc4129")) {
            setStartPage("mc4129");
            handleNews(method, out);
            return;
        }
        if (path.equals("/blog") || path.equals("/blog.html")) {
            handleBlog(method, out);
            return;
        }
        if (path.equals("/mc4129") || path.equals("/mc4129.html")) {
            handleNews(method, out);
            return;
        }
        if (path.equals("/news-header.png")) {
            handleStatic(method, path, headers, out);
            return;
        }
        if (path.equals("/") || path.equals("/news") || path.equals("/news.html")) {
            if ("blog".equals(getStartPage())) {
                handleBlog(method, out);
            } else {
                handleNews(method, out);
            }
            return;
        }
        sendText(out, 404, "unknown path: " + path + "\n", "text/plain", "GET".equals(method));
    }

    private void handleStatic(String method, String path, MapHolder headers, OutputStream out) throws Exception {
        boolean headOnly = "HEAD".equals(method);
        String decoded = path;
        try {
            decoded = URLDecoder.decode(path, "UTF-8");
        } catch (Throwable ignored) { }
        boolean wantSha1 = decoded.endsWith(".sha1");
        String rel = decoded.substring(1);
        if (wantSha1) {
            rel = rel.substring(0, rel.length() - 5);
        }
        File file = new File(mirrorRoot, rel.replace('/', File.separatorChar));
        String rootCanon = mirrorRoot.getCanonicalPath();
        String fileCanon = file.getCanonicalPath();
        if (!fileCanon.startsWith(rootCanon + File.separator) || !file.isFile()) {
            sendText(out, 404, "not mirrored: " + path + "\n", "text/plain", headOnly);
            return;
        }
        if (wantSha1) {
            String sha1 = LionMirrorServer.digestHex(file, "SHA-1") + "\n";
            byte[] b = sha1.getBytes("UTF-8");
            writeAscii(out, "HTTP/1.0 200 OK\r\nContent-Type: text/plain\r\nContent-Length: " + b.length + "\r\n\r\n");
            if (!headOnly) {
                out.write(b);
            }
            return;
        }
        String md5 = LionMirrorServer.digestHex(file, "MD5");
        String etag = "\"" + md5 + "\"";
        String inm = headers.get("if-none-match");
        if (inm != null && inm.trim().replace("\"", "").equalsIgnoreCase(md5)) {
            writeAscii(out, "HTTP/1.0 304 Not Modified\r\nETag: " + etag + "\r\nContent-Length: 0\r\n\r\n");
            return;
        }
        String ctype = "application/octet-stream";
        if (file.getName().endsWith(".json")) {
            ctype = "application/json";
        } else if (file.getName().endsWith(".jar")) {
            ctype = "application/java-archive";
        } else if (file.getName().endsWith(".png")) {
            ctype = "image/png";
        } else if (file.getName().endsWith(".jpg") || file.getName().endsWith(".jpeg")) {
            ctype = "image/jpeg";
        } else if (file.getName().endsWith(".gif")) {
            ctype = "image/gif";
        }
        writeAscii(out, "HTTP/1.0 200 OK\r\nContent-Type: " + ctype
                + "\r\nETag: " + etag
                + "\r\nContent-Length: " + file.length() + "\r\n\r\n");
        if (!headOnly) {
            InputStream fin = new FileInputStream(file);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = fin.read(buf)) >= 0) {
                    if (n > 0) {
                        out.write(buf, 0, n);
                    }
                }
            } finally {
                fin.close();
            }
        }
    }

    private String getStartPage() {
        try {
            File f = new File(mirrorRoot, "startpage.txt");
            if (f.isFile()) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
                String line = r.readLine();
                r.close();
                if (line != null && line.trim().toLowerCase().indexOf("blog") >= 0) {
                    return "blog";
                }
            }
        } catch (Throwable ignored) { }
        return "mc4129";
    }

    private void setStartPage(String mode) {
        try {
            java.io.FileWriter w = new java.io.FileWriter(new File(mirrorRoot, "startpage.txt"));
            w.write(mode);
            w.close();
        } catch (Throwable ignored) { }
    }

    private void handleBlog(String method, OutputStream out) throws Exception {
        sendText(out, 200, buildBlogHtml(), "text/html; charset=UTF-8", "HEAD".equals(method));
    }

    private String buildBlogHtml() {
        StringBuilder sb = new StringBuilder();
        sb.append("<html><head><title>Minecraft Update News</title></head>");
        sb.append("<body bgcolor=\"#222222\" background=\"http://127.0.0.1:8765/blog-assets/bg_main.png\" text=\"#e0d0d0\">");
        sb.append("<center><font face=\"Helvetica\" size=\"2\" color=\"#888888\">Start page: <a href=\"http://127.0.0.1:8765/switch-mc4129\"><font color=\"#aaaaff\">Back to the mc4129 start page</font></a></font></center><br>");
        sb.append("<table width=\"100%\" cellpadding=\"4\"><tr><td><font face=\"Helvetica\" size=\"6\" color=\"#ffffff\"><b>Minecraft News</b></font></td>");
        sb.append("<td align=\"right\"><a href=\"http://www.tumblr.com/\"><font face=\"Helvetica\" size=\"1\" color=\"#888888\">Powered by Tumblr</font></a></td></tr></table>");
        sb.append("<table width=\"100%\" cellpadding=\"10\" cellspacing=\"0\"><tr><td valign=\"top\" width=\"640\">");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/89960443749/minecraft-1-7-10\">Minecraft 1.7.10</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">+ Added Realms world uploader<br>+ Added Realms player activity monitor<br>+ Realms worlds now have more options and settings<br>* Command blocks in Realms have been re-enabled<br>* Improvements in Realms UI<br>* Bugfixing<br><br></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/86488766399/realms-is-available-world-wide\">Realms is available world wide!</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">Hello!</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">We just wanted to let you know that Realms is available world wide for everyone to enjoy now.</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">You can read more about Realms here <a href=\"https://minecraft.net/realms\">minecraft.net/realms</a></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/82203913927/minecraft-1-7-9\">Minecraft 1.7.9</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">We have pushed out an update that supports name changes, however we will not allow name changes until a future date. For information on how name changes will work, please <a href=\"https://mojang.com/2014/04/minecraft-1-7-6-pre-release/\">see these frequently asked questions.</a></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/82184228190/recent-security-issues\">Recent Security Issues</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">There has recently been a security incident that affected Minecraft (and two thirds of the internet). It is strongly advised that you change your Minecraft/Mojang password. Please <a href=\"https://mojang.com/2014/04/heartbleed/\">see here for more information.</a></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/80782655516/minecraft-realms-now-available-in-the-uk\">Minecraft Realms Now Available in the UK</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">&#8230; and Ireland and The Netherlands!</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">This means Minecraft Realms is available in the following countries:</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">* Denmark<br>* Finland<br>* Faroe Islands<br>* Greenland<br>* Iceland<br>* Ireland<br>* Netherlands<br>* Norway<br>* Sweden<br>* United Kingdom<br>* Åland<br><br></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">The list will be expanded in the coming weeks. Keep an eye on the Realms team&#8217;s twitter accounts for updates: @danfrisk @mamirm @xlson and @jeb_</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">Not sure what Minecraft Realms is? Read more about it here: <a href=\"https://minecraft.net/realms\">https://minecraft.net/realms</a></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/77895831027/minecraft-1-7-5\">Minecraft 1.7.5</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">* Minecraft Realms adds mini game support<br>* Several server-side performance improvements and bug fixes<br>* Preparations to bring Minecraft Realms to more countries!<br><br></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/69579395178/minecraft-1-7-3-1-7-4\">Minecraft 1.7.3 &amp; 1.7.4</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">It&#8217;s time for an update again!</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">+ Added Twitch.tv broadcasting integration (see below)<br>* Improved Realms menus<br>* Fixed render distance above 8<br>* Various bugs have been taken care of</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">To use the Twitch broadcasting you need to link your Mojang account with your Twitch account. This only works with migrated accounts (in other words, if you login using your email address instead of your username, you can use the Twitch integration). The linking is done via the account settings, which can be found here:</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\"><a href=\"https://account.mojang.com/me/settings\">https://account.mojang.com/me/settings</a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">To start broadcasting, simply press F6 while playing. You find more options in the menus.</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">The integration currently only works on Windows Vista or later, and on Mac OS X Lion (10.7) or later.</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">You can always get more in-depth development updates on the official <a href=\"http://mojang.com/\">Mojang blog!</a></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/69065053821/holidays-are-coming\">Holidays are Coming!</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">Is there a special Minecrafter in your life who&#8217;d appreciate the gift of merch? - Tees, stickers, wallets, LEGO, and calendars are all in-stock at J!NX - Save 10 USD/EUR/GBP on certain combos - The offers run until December 25th on <a href=\"http://www.jinx.com/shop/coll/minecraft/srt/new/\">J!NX.com</a></font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/65040832258/minecraft-1-7-2\">Minecraft 1.7.2</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\"><strong>THE UPDATE THAT CHANGED THE WORLD</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">(This update includes 1.7 and 1.7.1)</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">+ Added lots of new biomes!<br> + Added &#8220;AMPLIFIED&#8221; world type<br> + Added Acacia and Old Oak wood types<br> + Added Stained Glass<br> + Added Packed Ice, Red Sand, Podzol<br> + Added a bunch of new flowers, including double-height flowers and grass<br> + Added more types of fish<br> + Fishing rods can be enchanted<br> + Achievements are now world specific<br> + Gaining achievements now announced to other players<br> + Added a few new achievements<br> + Servers can now have a &#8220;server-icon.png&#8221; that is displayed in the multiplayer list<br> + You can see who&#8217;s online before joining, just hover the player count number in the server list<br> + New /summon command<br> + Added Command Block minecart<br> + Links in chat are now clickable<br> + Click on somebody&#8217;s name to send a private message<br> + Added a bunch of new graphics options<br> + Added some shader tests (click on the &#8220;Super Secret Settings&#8221; a couple of times&#8230;)<br> * Biome placement has been improved, and oceans are smaller<br> * Portals to the Nether can now have different shapes<br> * Fishing is now more interesting<br> * Maps in item frames are now extra big<br> * The achievement screen is zoomable<br> * Preparations have been made to offer name change in the future<br> * You can now have multiple resource packs loaded at the same time<br> * Resource packs can now hold sound effects<br> * Servers can recommend resource packs<br> * Network code has been rewritten<br> * Sound manager has been rewritten<br> * Many many bug fixes&#8230;<br> - Removed the Rose flower<br> - Removed Herobrine</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">Next up: MINECON 2013, Orlando, Florida, USA</font></p>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b><a href=\"http://mcupdate.tumblr.com/post/62046814967/minecraft-1-6-4\">Minecraft 1.6.4</a></b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">This update fixes world generation bugs that would appear in 1.7. It is recommended that you use this version and load up important areas of your world before heading into Minecraft 1.7.</font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#e0d0d0\">If you haven&#8217;t got it already, this update requires the new launcher that you can find here: <a href=\"http://minecraft.net/download\">http://minecraft.net/download</a></font></p>");
        sb.append("</td><td valign=\"top\" width=\"210\" bgcolor=\"#1a1a1a\">");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b>Official links:</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"https://minecraft.net/\"><font color=\"#aaaaff\">Minecraft.net</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"https://www.facebook.com/minecraft\"><font color=\"#aaaaff\">Minecraft on Facebook</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://jinx.com/minecraft.aspx\"><font color=\"#aaaaff\">Merchandise</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"https://bugs.mojang.com/browse/MC\"><font color=\"#aaaaff\">Bug tracker</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"https://help.mojang.com/\"><font color=\"#aaaaff\">Account Support</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Try our other games!</b></font></p>");
        sb.append("<p><a href=\"http://scrolls.com/welcome?utm_source=mcl\"><img src=\"http://127.0.0.1:8765/blog-assets/scrolls_logo_150.png\"></a></p>");
        sb.append("<p><a href=\"http://playcobalt.com/?utm_source=mcl\"><img src=\"http://127.0.0.1:8765/blog-assets/cobalt_logo_150.png\"></a></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b>Community links:</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://minecraftforum.net/\"><font color=\"#aaaaff\">Minecraft Forums</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://www.twitch.tv/directory/game/Minecraft\"><font color=\"#aaaaff\">Minecraft on Twitch.tv</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b>Mojang on Twitter:</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Minecraft Team</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/jeb_\"><font color=\"#aaaaff\">Jens Bergensten</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/_grum\"><font color=\"#aaaaff\">Erik Broes</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/Dinnerbone\"><font color=\"#aaaaff\">Nathan Adams</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/TheMogMiner\"><font color=\"#aaaaff\">Ryan Holtz</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/SeargeDP\"><font color=\"#aaaaff\">Michael Stoyke</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/danfrisk\"><font color=\"#aaaaff\">Daniel Frisk</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/mamirm\"><font color=\"#aaaaff\">Amir Moulavi</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/xlson\"><font color=\"#aaaaff\">Leonard Axelsson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/dmarby\"><font color=\"#aaaaff\">David Marby</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>MC:PE Team</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/jbernhardsson\"><font color=\"#aaaaff\">Johan Bernhardsson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/_tomcc\"><font color=\"#aaaaff\">Tommaso Checchi</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Web Force</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/mollstam\"><font color=\"#aaaaff\">Tobias Mollstam</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/modhelius\"><font color=\"#aaaaff\">Martin Odhelius</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/KrisJelbring\"><font color=\"#aaaaff\">Kristoffer Jelbring</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/TomasSommar\"><font color=\"#aaaaff\">Tomas Sommar</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Mojang Founders</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/Notch\"><font color=\"#aaaaff\">Markus Persson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/carlmanneh\"><font color=\"#aaaaff\">Carl Manneh</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/jahkob\"><font color=\"#aaaaff\">Jakob Porser</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Biz Team</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/kappische\"><font color=\"#aaaaff\">Daniel Kaplan</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/KarinSeverinson\"><font color=\"#aaaaff\">Karin Sverinson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/LydiaWinters\"><font color=\"#aaaaff\">Lydia Winters</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/pgeuder\"><font color=\"#aaaaff\">Patrick Geuder</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/VuBui\"><font color=\"#aaaaff\">Vu Bui</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/Bopogamel\"><font color=\"#aaaaff\">Owen Hill</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Art Direction</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/jnkboy\"><font color=\"#aaaaff\">Junkboy</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Scrolls Team</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/MansOlson\"><font color=\"#aaaaff\">Måns Olson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/carnalizer\"><font color=\"#aaaaff\">Henrik Pettersson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/jonkagstrom\"><font color=\"#aaaaff\">Jon Kågström</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/BomuBoi\"><font color=\"#aaaaff\">Mattis Grahm</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/PoiPoiChen\"><font color=\"#aaaaff\">Poi Poi Chen</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Prototyping Team</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/eldrone\"><font color=\"#aaaaff\">Jonatan Pöljö</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>Support Team</b></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/Marc_IRL\"><font color=\"#aaaaff\">Marc Watson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/91maan90\"><font color=\"#aaaaff\">Mathias Andersson</font></a></font></p>");
        sb.append("<p><font face=\"Helvetica\" size=\"3\"><a href=\"http://twitter.com/MissMarzenia\"><font color=\"#aaaaff\">Ola Zajac</font></a></font></p>");
        sb.append("</td></tr></table>");
        sb.append("<hr color=\"#111111\"><br>");
        sb.append("<center><font face=\"Courier New\" size=\"2\" color=\"#9a9a9a\">Served locally by the patched launcher at 127.0.0.1:8765 - works fully offline.</font></center>");
        sb.append("<br>");
        sb.append("<center><font face=\"Helvetica\" size=\"3\" color=\"#e8e8e8\">Original client by: Mojang / Patched client (mc4129) by: chelka0</font></center>");
        sb.append("<br>");
        sb.append("<center><font face=\"Helvetica\" size=\"2\" color=\"#808080\">Client Build at 31.12.26</font></center>");
        sb.append("</body></html>");
        return sb.toString();
    }
    private void handleNews(String method, OutputStream out) throws Exception {
        sendText(out, 200, buildNewsHtml(), "text/html; charset=UTF-8", "HEAD".equals(method));
    }

    private String buildNewsHtml() {
        java.util.List<String> ids = new java.util.ArrayList<String>();
        File vdir = new File(mirrorRoot, "dl" + File.separator + "versions");
        String[] names = vdir.list();
        if (names != null) {
            java.util.Arrays.sort(names);
            for (int i = 0; i < names.length; i++) {
                File jar = new File(new File(vdir, names[i]), names[i] + ".jar");
                if (jar.isFile()) {
                    ids.add(names[i]);
                }
            }
        }
        int nRd = 0, nClassic = 0, nIndev = 0, nInfdev = 0, nAlpha = 0, nBeta = 0, nAux = 0, nRelease = 0;
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            if (id.startsWith("rd-")) nRd++;
            else if (id.startsWith("c0.")) nClassic++;
            else if (id.startsWith("inf-")) nInfdev++;
            else if (id.startsWith("in-")) nIndev++;
            else if (id.startsWith("a1.")) nAlpha++;
            else if (id.startsWith("b1.")) nBeta++;
            else if (id.startsWith("2.0")) nAux++;
            else nRelease++;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("<html><head><title>Minecraft Update</title></head>");
        sb.append("<body bgcolor=\"#000000\" text=\"#e8e8e8\">");
        sb.append("<center>");
        sb.append("<img src=\"http://127.0.0.1:8765/news-header.png\"><br>");
        sb.append("<font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b>4129</b> days have passed since the release of Launcher <b>1.6.44</b>.</font><br>");
        sb.append("<font face=\"Helvetica\" size=\"4\" color=\"#ffffff\">And exactly <b>4129</b> days later its patched implementation appeared.</font><br><br>");
        sb.append("<font face=\"Helvetica\" size=\"3\" color=\"#9a9a9a\">This client carries a local mirror with ");
        sb.append(ids.size());
        sb.append(" versions,<br>so everything starts instantly and works completely offline.</font><br><br>");
        sb.append("<font face=\"Helvetica\" size=\"2\" color=\"#808080\">If you see this page, it means that the redirection of <b>mcupdate.tumblr.com</b> is working successfully.</font><br><br>");
        sb.append("</center><hr color=\"#1a1a1a\">");
        String[] epochNames = {"Pre-Classic", "Classic", "Indev", "Infdev", "Alpha", "Beta", "April Fools 2.0", "Releases 1.0-1.7.10"};
        java.util.List[] groups = new java.util.List[8];
        for (int g = 0; g < 8; g++) {
            groups[g] = new java.util.ArrayList<String>();
        }
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            int g;
            if (id.startsWith("rd-")) g = 0;
            else if (id.startsWith("c0.")) g = 1;
            else if (id.startsWith("in-")) g = 2;
            else if (id.startsWith("inf-")) g = 3;
            else if (id.startsWith("a1.")) g = 4;
            else if (id.startsWith("b1.")) g = 5;
            else if (id.startsWith("2.0")) g = 6;
            else g = 7;
            groups[g].add(id);
        }
        for (int g = 0; g < 8; g++) {
            java.util.Collections.sort(groups[g], new java.util.Comparator<String>() {
                public int compare(String a, String b) {
                    return naturalCompare(a, b);
                }
            });
        }


        sb.append("<p align=\"center\"><font face=\"Helvetica\" size=\"4\" color=\"#ffffff\"><b>All preserved versions</b></font></p>");
        for (int g = 0; g < 8; g++) {
            if (groups[g].isEmpty()) {
                continue;
            }
            sb.append("<p align=\"center\"><font face=\"Helvetica\" size=\"3\" color=\"#ffffff\"><b>");
            sb.append(epochNames[g]);
            sb.append(" (");
            sb.append(groups[g].size());
            sb.append(")</b></font></p>");
            sb.append("<center><table cellpadding=\"3\" cellspacing=\"0\">");
            int cols = 4;
            for (int i = 0; i < groups[g].size(); i++) {
                if (i % cols == 0) {
                    sb.append("<tr>");
                }
                sb.append("<td><font face=\"Courier New\" size=\"2\" color=\"#cccccc\">");
                sb.append((String) groups[g].get(i));
                sb.append("</font></td>");
                if (i % cols == cols - 1) {
                    sb.append("</tr>");
                }
            }
            int rem = groups[g].size() % cols;
            if (rem != 0) {
                for (int i = rem; i < cols; i++) {
                    sb.append("<td></td>");
                }
                sb.append("</tr>");
            }
            sb.append("</table></center>");
        }
        sb.append("<hr color=\"#1a1a1a\">");
        sb.append("<p align=\"center\"><font face=\"Courier New\" size=\"2\" color=\"#9a9a9a\">");
        sb.append("Served locally by the patched launcher at 127.0.0.1:8765 - works fully offline.</font></p>");
        sb.append("<p align=\"center\"><font face=\"Helvetica\" size=\"2\" color=\"#808080\">Start page: <a href=\"http://127.0.0.1:8765/switch-blog\"><font color=\"#aaaaff\">Switch to the original 2014 blog</font></a></font></p>");
        sb.append("<br>");
        sb.append("<p align=\"center\"><font face=\"Helvetica\" size=\"3\" color=\"#e8e8e8\">Original client by: Mojang / Patched client (mc4129) by: chelka0</font></p>");
        sb.append("<p align=\"center\"><font face=\"Helvetica\" size=\"2\" color=\"#808080\">Client Build at 31.12.26</font></p>");
        sb.append("</body></html>");
        return sb.toString();
    }

    private static int naturalCompare(String a, String b) {
        int ia = 0, ib = 0;
        while (ia < a.length() && ib < b.length()) {
            char ca = a.charAt(ia);
            char cb = b.charAt(ib);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int sa = ia, s2 = ib;
                while (ia < a.length() && Character.isDigit(a.charAt(ia))) ia++;
                while (ib < b.length() && Character.isDigit(b.charAt(ib))) ib++;
                String na = a.substring(sa, ia);
                String nb = b.substring(s2, ib);
                int za = 0;
                while (za < na.length() - 1 && na.charAt(za) == '0') za++;
                int zb = 0;
                while (zb < nb.length() - 1 && nb.charAt(zb) == '0') zb++;
                na = na.substring(za);
                nb = nb.substring(zb);
                if (na.length() != nb.length()) {
                    return na.length() - nb.length();
                }
                int c = na.compareTo(nb);
                if (c != 0) {
                    return c;
                }
            } else {
                if (ca != cb) {
                    return ca - cb;
                }
                ia++;
                ib++;
            }
        }
        return (a.length() - ia) - (b.length() - ib);
    }

    private void handleAuth(String method, String path, byte[] bodyBytes, OutputStream out) throws Exception {
        String body = "";
        try {
            body = new String(bodyBytes, "UTF-8");
        } catch (Throwable ignored) { }
        String endpoint = path.substring(path.lastIndexOf('/') + 1);
        if (!"POST".equals(method)) {
            sendText(out, 404, "{\"error\":\"POST only\"}", "application/json", false);
            return;
        }
        if ("validate".equals(endpoint) || "invalidate".equals(endpoint) || "signout".equals(endpoint)) {
            writeAscii(out, "HTTP/1.0 204 No Content\r\nContent-Length: 0\r\n\r\n");
            return;
        }
        if ("authenticate".equals(endpoint)) {
            String username = LionMirrorServer.jsonString(body, "username");
            LionMirrorServer.lastNick = LionMirrorServer.cleanNick(username);
            String ct = LionMirrorServer.jsonString(body, "clientToken");
            if (ct != null && ct.length() > 0) {
                LionMirrorServer.lastClientToken = ct;
            }
            String profileId = LionMirrorServer.profileId(LionMirrorServer.lastNick);
            StringBuilder sb = new StringBuilder();
            sb.append("{\"accessToken\":\"").append(LionMirrorServer.ACCESS_TOKEN).append("\",");
            sb.append("\"clientToken\":\"").append(LionMirrorServer.jsonEscape(LionMirrorServer.lastClientToken)).append("\",");
            sb.append("\"availableProfiles\":[{\"id\":\"").append(profileId).append("\",\"name\":\"")
                    .append(LionMirrorServer.jsonEscape(LionMirrorServer.lastNick)).append("\"}],");
            sb.append("\"selectedProfile\":{\"id\":\"").append(profileId).append("\",\"name\":\"")
                    .append(LionMirrorServer.jsonEscape(LionMirrorServer.lastNick)).append("\"}");
            if (LionMirrorServer.jsonBool(body, "requestUser")) {
                sb.append(",\"user\":{\"id\":\"").append(profileId).append("\",\"username\":\"")
                        .append(LionMirrorServer.jsonEscape(username == null ? LionMirrorServer.lastNick : username))
                        .append("\",\"properties\":[]}");
            }
            sb.append("}");
            sendText(out, 200, sb.toString(), "application/json", false);
            return;
        }
        if ("refresh".equals(endpoint)) {
            String name = null;
            Pattern p = Pattern.compile("\"selectedProfile\"\\s*:\\s*\\{[^}]*\"name\"\\s*:\\s*\"([^\"]*)\"");
            Matcher m = p.matcher(body);
            if (m.find()) {
                name = m.group(1);
            }
            if (name != null && name.length() > 0) {
                LionMirrorServer.lastNick = LionMirrorServer.cleanNick(name);
            }
            String ct = LionMirrorServer.jsonString(body, "clientToken");
            if (ct != null && ct.length() > 0) {
                LionMirrorServer.lastClientToken = ct;
            }
            String profileId = LionMirrorServer.profileId(LionMirrorServer.lastNick);
            StringBuilder sb = new StringBuilder();
            sb.append("{\"accessToken\":\"").append(LionMirrorServer.ACCESS_TOKEN).append("\",");
            sb.append("\"clientToken\":\"").append(LionMirrorServer.jsonEscape(LionMirrorServer.lastClientToken)).append("\",");
            sb.append("\"selectedProfile\":{\"id\":\"").append(profileId).append("\",\"name\":\"")
                    .append(LionMirrorServer.jsonEscape(LionMirrorServer.lastNick)).append("\"}");
            if (LionMirrorServer.jsonBool(body, "requestUser")) {
                sb.append(",\"user\":{\"id\":\"").append(profileId).append("\",\"username\":\"")
                        .append(LionMirrorServer.jsonEscape(LionMirrorServer.lastNick))
                        .append("\",\"properties\":[]}");
            }
            sb.append("}");
            sendText(out, 200, sb.toString(), "application/json", false);
            return;
        }
        sendText(out, 404, "{\"error\":\"unknown auth endpoint\"}", "application/json", false);
    }

    private void sendText(OutputStream out, int code, String text, String contentType, boolean headOnly) throws Exception {
        byte[] b = text.getBytes("UTF-8");
        writeAscii(out, "HTTP/1.0 " + code + " " + reason(code) + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + b.length + "\r\n\r\n");
        if (!headOnly) {
            out.write(b);
        }
    }

    private static String reason(int code) {
        if (code == 200) return "OK";
        if (code == 204) return "No Content";
        if (code == 404) return "Not Found";
        return "Error";
    }

    private static void writeAscii(OutputStream out, String s) throws Exception {
        out.write(s.getBytes("ISO-8859-1"));
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) >= 0) {
            any = true;
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                buf.write(c);
            }
            if (buf.size() > 65536) {
                break;
            }
        }
        if (!any) {
            return null;
        }
        return new String(buf.toByteArray(), "ISO-8859-1");
    }

    private static byte[] readFully(InputStream in, int len) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int remaining = len;
        while (remaining > 0) {
            int n = in.read(tmp, 0, Math.min(tmp.length, remaining));
            if (n < 0) {
                break;
            }
            buf.write(tmp, 0, n);
            remaining -= n;
        }
        return buf.toByteArray();
    }

    private static void closeQuiet(InputStream in) {
        if (in != null) {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static void closeQuiet(OutputStream out) {
        if (out != null) {
            try { out.flush(); } catch (Throwable ignored) { }
            try { out.close(); } catch (Throwable ignored) { }
        }
    }
}
