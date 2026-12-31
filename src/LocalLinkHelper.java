package net.minecraft.launcher.ui.tabs.website;

import com.mojang.launcher.OperatingSystem;
import java.net.URL;
import javax.swing.JTextPane;

/**
 * Помощник для патченого LegacySwingBrowser: локальные ссылки зеркала
 * (127.0.0.1) грузятся в той же панели вкладки, внешние — как раньше,
 * в системном браузере через OperatingSystem.openLink.
 */
public class LocalLinkHelper {
    public static void open(JTextPane pane, URL url) throws Exception {
        if (url != null && "127.0.0.1".equals(url.getHost())) {
            pane.setPage(url);
        } else {
            OperatingSystem.openLink(url.toURI());
        }
    }
}
