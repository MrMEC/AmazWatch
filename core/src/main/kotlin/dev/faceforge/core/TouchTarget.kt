package dev.faceforge.core

/** An invisible area of the face that opens an app of the watch. */
data class TouchTarget(val id: String, val box: Box, val app: WatchApp) {
    companion object { const val MIN_SIZE = 40 }
}

/**
 * Apps a face can open. Zepp documents opening the app that belongs to a value ([dataType]). The others go by the
 * name of their screen, which Zepp doesn't document but many faces use. A watch without the app does nothing.
 */
enum class WatchApp(val label: String, val dataType: String?, val permission: String?, val screen: String?) {
    ACTIVITY("Activity", "STEP", "data:user.hd.step", null),
    HEART_RATE("Heart rate", "HEART", "data:user.hd.heart_rate", null),
    WORKOUT("Workout", "SportListScreen"),
    WORKOUT_HISTORY("Workout history", "SportRecordListScreen"),
    WEATHER("Weather", "WEATHER_CURRENT", "data:os.weather", null),
    SLEEP("Sleep", "SLEEP", "data:user.hd.sleep", null),
    STRESS("Stress", "STRESS", "data:user.hd.stress", null),
    BLOOD_OXYGEN("Blood oxygen", "spo_HomeScreen"),
    ONE_TAP("One-tap measuring", "oneKeyAppScreen"),
    BREATHING("Breathing", "RespirationwidgetScreen"),
    ALARM("Alarm", "ALARM_CLOCK", null, null),
    TIMER("Timer", "CountdownAppScreen"),
    STOPWATCH("Stopwatch", "StopWatchScreen"),
    WORLD_CLOCK("World clock", "WorldClockScreen"),
    CALENDAR("Calendar", "ScheduleCalScreen"),
    TO_DO("To-do list", "todoListScreen"),
    MUSIC("Music", "PhoneMusicCtrlScreen"),
    PHONE("Phone", "DialCallScreen"),
    CONTACTS("Contacts", "PhoneContactsScreen"),
    FIND_PHONE("Find phone", "FindPhoneScreen"),
    CAMERA("Camera remote", "HidcameraScreen"),
    FLASHLIGHT("Flashlight", "FlashLightScreen"),
    COMPASS("Compass", "CompassScreen"),
    SUN("Sunrise and sunset", "TideScreen"),
    CARDS("Membership cards", "ClubCardsScreen"),
    BATTERY("Battery", "Settings_batteryManagerScreen"),
    BRIGHTNESS("Brightness", "Settings_lightAdjustScreen"),
    DO_NOT_DISTURB("Do not disturb", "Settings_dndScreen"),
    SETTINGS("Settings", "Settings_homeScreen");

    constructor(label: String, screen: String) : this(label, null, null, screen)
}
