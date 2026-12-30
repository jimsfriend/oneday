import Foundation
import UserNotifications

/// iOS counterpart of Android's RecordingForegroundService: a persistent local notification with
/// a "完成" action. Timing itself is derived from `live.startMillis` in SQLite, so suspending or
/// terminating the app never loses or freezes the stopwatch.
@MainActor
final class NotificationManager: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationManager()
    static let categoryId = "ONEDAY_LIVE"
    static let doneActionId = "ONEDAY_DONE"

    var onDoneAction: (() -> Void)?

    override init() {
        super.init()
        UNUserNotificationCenter.current().delegate = self
    }

    func requestAuthorization() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
        let done = UNNotificationAction(identifier: Self.doneActionId, title: "完成 🚩",
                                        options: [.foreground])
        let category = UNNotificationCategory(identifier: Self.categoryId, actions: [done],
                                              intentIdentifiers: [], options: [])
        UNUserNotificationCenter.current().setNotificationCategories([category])
    }

    func updateLive(liveStart: Int64, categoryName: String?) {
        let center = UNUserNotificationCenter.current()
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else { return }
            let content = UNMutableNotificationContent()
            content.title = "OneDay · 记录中"
            content.body = "\(formatElapsed(Int64(Date().timeIntervalSince1970 * 1000) - liveStart))" +
                (categoryName.map { " · \($0)" } ?? "")
            content.categoryIdentifier = Self.categoryId
            content.sound = nil
            // Refresh every minute so the elapsed time advances while the app is backgrounded.
            let trigger = UNTimeIntervalNotificationTrigger(timeInterval: 60, repeats: true)
            let req = UNNotificationRequest(identifier: "oneday-live", content: content, trigger: trigger)
            center.add(req, withCompletionHandler: nil)
        }
    }

    func cancelLive() {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["oneday-live"])
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["oneday-live"])
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter,
                                            didReceive response: UNNotificationResponse,
                                            withCompletionHandler completionHandler: @escaping () -> Void) {
        if response.actionIdentifier == Self.doneActionId {
            Task { @MainActor in self.onDoneAction?() }
        }
        completionHandler()
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter,
                                            willPresent notification: UNNotification,
                                            withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([])
    }
}
