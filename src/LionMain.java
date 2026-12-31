/**
 * Точка входа патченого лаунчера: сначала поднимает локальный зеркальный
 * сервер (127.0.0.1:8765, plain HTTP, без Python и без TLS), затем запускает
 * оригинальный net.minecraft.launcher.Main.
 */
public class LionMain {
    public static void main(String[] args) throws Exception {
        // Имя приложения в верхней панели macOS (Apple Java 6).
        System.setProperty("com.apple.mrj.application.name", "MinecraftLauncher");
        try {
            LionMirrorServer.startDefault();
        } catch (Throwable t) {
            System.err.println("Failed to start local mirror server: " + t);
            t.printStackTrace();
        }
        net.minecraft.launcher.Main.main(args);
    }
}
