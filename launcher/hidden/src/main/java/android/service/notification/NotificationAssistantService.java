package android.service.notification;

public abstract class NotificationAssistantService extends NotificationListenerService {
    public abstract void onNotificationSnoozedUntilContext(StatusBarNotification sbn, String snoozeCriterionId);
    public abstract Adjustment onNotificationEnqueued(StatusBarNotification sbn);
}
