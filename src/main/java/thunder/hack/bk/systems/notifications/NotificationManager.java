package thunder.hack.bk.systems.notifications;

import thunder.hack.core.Managers;
import thunder.hack.gui.notification.Notification;

/** BK's notification calls, shown through this client's notifications. */
public final class NotificationManager {
    private static Notification.Type map(NotificationType type) {
        return switch (type) {
            case SUCCESS, CHECK -> Notification.Type.SUCCESS;
            case ERROR -> Notification.Type.ERROR;
            default -> Notification.Type.INFO;
        };
    }

    private static String strip(String s) {
        return s == null ? "" : s.replaceAll("§.", "");
    }

    public void addNotification(NotificationType type, String text) {
        Managers.NOTIFICATION.publicity("Auto Rynek", strip(text), 3, map(type));
    }

    public void addNotification(NotificationType type, String text, long durationMs) {
        Managers.NOTIFICATION.publicity("Auto Rynek", strip(text), Math.max(1, (int) (durationMs / 1000)), map(type));
    }

    public void addNotificationOther(NotificationType type, String title, String desc) {
        Managers.NOTIFICATION.publicity(strip(title), strip(desc), 3, map(type));
    }

    public void addNotificationOther(NotificationType type, String title, String desc, long durationMs) {
        Managers.NOTIFICATION.publicity(strip(title), strip(desc), Math.max(1, (int) (durationMs / 1000)), map(type));
    }
}
