package thunder.hack.market.notify;

import thunder.hack.gui.notification.Notification;
import thunder.hack.core.Managers;

/**
 * Powiadomienia AutoMarket-u. W BK był to cały własny system rysujący toasty; tutaj każda notyfikacja
 * idzie do naszego menadżera, więc wygląda i zachowuje się jak resztа klienta.
 */
public class NotificationManager {

    public void addNotification(NotificationType type, String text) {
        addNotification(type, text, 2500L);
    }

    public void addNotification(NotificationType type, String text, long durationMs) {
        Managers.NOTIFICATION.publicity("Auto-Market", text, (int) Math.max(1, durationMs / 1000), map(type));
    }

    public void addNotificationOther(NotificationType type, String title, String desc) {
        addNotificationOther(type, title, desc, 3000L);
    }

    public void addNotificationOther(NotificationType type, String title, String desc, long durationMs) {
        Managers.NOTIFICATION.publicity(title, desc, (int) Math.max(1, durationMs / 1000), map(type));
    }

    public void addThemedNotification(NotificationType type, String title, String desc, long durationMs) {
        addNotificationOther(type, title, desc, durationMs);
    }

    private static Notification.Type map(NotificationType type) {
        return switch (type) {
            case SUCCESS, CHECK -> Notification.Type.SUCCESS;
            case ERROR -> Notification.Type.ERROR;
            case INFO -> Notification.Type.INFO;
        };
    }
}
