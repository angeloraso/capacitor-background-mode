package ar.com.anura.plugins.backgroundmode;

import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
import static android.os.PowerManager.PARTIAL_WAKE_LOCK;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import java.lang.ref.WeakReference;

/**
 * Puts the service in a foreground state, where the system considers it to be
 * something the user is actively aware of and thus not a candidate for killing
 * when low on memory.
 */
public class BackgroundModeService extends Service {

    private final String TAG = "BackgroundModeService";

    // Fixed ID for the 'foreground' notification
    public static final int NOTIFICATION_ID = -574543954;

    private static final String CHANNEL_ID = "anuradev-capacitor-background-mode-id-v3";
    private static final String SILENT_CHANNEL_ID = CHANNEL_ID + "-silent";
    private static volatile WeakReference<BackgroundModeService> runningService = new WeakReference<>(null);

    // All request mutations run on the main thread, including plugin calls and lifecycle callbacks.
    private static long requestGeneration;
    private static BackgroundModeSettings requestedSettings;
    private static boolean startPending;
    private static WeakReference<BackgroundMode> owner = new WeakReference<>(null);

    static void setOwner(BackgroundMode mode) { owner = new WeakReference<>(mode); }
    static void clearOwner(BackgroundMode mode) {
        if (owner.get() == mode) owner.clear();
    }

    static long prepareStart(BackgroundModeSettings settings) {
        requestedSettings = settings;
        startPending = true;
        return ++requestGeneration;
    }

    static boolean isStartPending() { return startPending; }

    static void cancelStart() {
        ++requestGeneration;
        requestedSettings = null;
        startPending = false;
        BackgroundModeService service = runningService.get();
        if (service != null) {
            runningService.clear();
            service.sleepWell();
        }
    }

    static void disableMode(Context context) {
        BackgroundMode mode = owner.get();
        if (mode != null) {
            mode.disable();
        } else {
            cancelStart();
            context.stopService(new Intent(context, BackgroundModeService.class));
        }
    }

    static int getServiceTypes(BackgroundModeSettings settings) {
        int types = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            types |= FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && settings.isAllowMicrophoneInBackground()) {
            types |= FOREGROUND_SERVICE_TYPE_MICROPHONE;
        }
        return types;
    }

    // Pure checks: never open a permission dialog from service/lifecycle callbacks.
    static String getRequirementsError(Context context, BackgroundModeSettings settings) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return "Notification permission is required";
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.FOREGROUND_SERVICE) != PackageManager.PERMISSION_GRANTED) {
            return "Declare FOREGROUND_SERVICE in AndroidManifest.xml";
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WAKE_LOCK) != PackageManager.PERMISSION_GRANTED) {
            return "Declare WAKE_LOCK in AndroidManifest.xml";
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE) != PackageManager.PERMISSION_GRANTED) {
            return "Declare FOREGROUND_SERVICE_SPECIAL_USE in AndroidManifest.xml";
        }
        if (settings.isAllowMicrophoneInBackground()) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return "Microphone permission is required";
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.FOREGROUND_SERVICE_MICROPHONE) != PackageManager.PERMISSION_GRANTED) {
                return "Declare FOREGROUND_SERVICE_MICROPHONE in AndroidManifest.xml";
            }
        }
        try {
            ServiceInfo info = context.getPackageManager().getServiceInfo(new ComponentName(context, BackgroundModeService.class), 0);
            if (!info.enabled) return "BackgroundModeService is disabled";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                int types = getServiceTypes(settings);
                if ((info.getForegroundServiceType() & types) != types) return "Missing foreground service types in AndroidManifest.xml";
            }
        } catch (PackageManager.NameNotFoundException e) {
            return "Declare BackgroundModeService in AndroidManifest.xml";
        }
        return null;
    }

    // Partial wake lock to prevent the app from going to sleep when locked
    private PowerManager.WakeLock mWakeLock;

    public BackgroundModeService() {}

    /**
     * Allow clients to call on to the service.
     */
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * No need to run headless on destroy.
     */
    @Override
    public void onDestroy() {
        sleepWell();
        if (runningService.get() == this) runningService.clear();
        super.onDestroy();
    }

    /**
     * Do not recreate the service after Android kills its process. Background mode
     * must be enabled again when the application starts a new process.
     */
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        long generation = intent == null ? -1 : intent.getLongExtra("requestId", -1);
        if (generation != requestGeneration || requestedSettings == null) {
            // disable()/resume may have canceled this intent before Android delivered it.
            if (requestedSettings == null) stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        BackgroundModeSettings settings = requestedSettings;
        startPending = false;
        try {
            String error = getRequirementsError(this, settings);
            if (error != null) throw new SecurityException(error);
            keepAwake(settings);
            // Active means startForeground succeeded, not merely that onCreate ran.
            runningService = new WeakReference<>(this);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to promote background service to foreground", e);
            cancelStart();
            sleepWell();
            stopSelfResult(startId);
        }

        return START_NOT_STICKY;
    }

    /**
     * Stop background mode when the user removes the app task from Recents.
     */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        disableMode(this);
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    /**
     * Put the service in a foreground state to prevent app from being killed
     * by the OS.
     */
    @SuppressLint("WakelockTimeout")
    private void keepAwake(final BackgroundModeSettings settings) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, createNotification(settings), getServiceTypes(settings));
        } else {
            startForeground(NOTIFICATION_ID, createNotification(settings));
        }

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (mWakeLock == null || !mWakeLock.isHeld()) {
            mWakeLock = pm.newWakeLock(PARTIAL_WAKE_LOCK, TAG + ":wakelock");
            mWakeLock.setReferenceCounted(false);
            mWakeLock.acquire();
        }
    }

    /**
     * Stop background mode.
     */
    private void sleepWell() {
        stopForeground(true);
        getNotificationManager().cancel(NOTIFICATION_ID);

        if (mWakeLock != null && mWakeLock.isHeld()) {
            mWakeLock.release();
        }
        mWakeLock = null;
    }

    /**
     * Create a notification as the visible part to be able to put the service
     * in a foreground state.
     *
     * @param settings The config settings
     */
    private Notification createNotification(BackgroundModeSettings settings) {
        // use channelId for Oreo and higher
        String OLD_CHANNEL_ID = "anuradev-capacitor-background-mode-id";
        String channelId = settings.getSilent() ? SILENT_CHANNEL_ID : CHANNEL_ID;
        // The user-visible name of the channel.
        NotificationChannel mChannel = getNotificationChannel(settings, channelId);

        NotificationManager notificationManager = getNotificationManager();
        notificationManager.deleteNotificationChannel(OLD_CHANNEL_ID);
        notificationManager.createNotificationChannel(mChannel);
        String title = settings.getTitle();
        String text = settings.getText();
        boolean bigText = settings.getBigText();
        String subText = settings.getSubText();
        boolean showWhen = settings.getShowWhen();
        Visibility visibility = settings.getVisibility();

        Context context = getApplicationContext();
        String pkgName = context.getPackageName();
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(pkgName);

        String iconName = settings.getIcon();
        int smallIcon = getIconResId(iconName);
        if (smallIcon == 0) {
            // If no icon at all was found, fall back to the app's icon
            smallIcon = context.getApplicationInfo().icon;
        }

        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, channelId)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSmallIcon(smallIcon)
            .setShowWhen(showWhen)
            .setSilent(settings.getSilent());

        if (!subText.isEmpty()) {
            notification.setSubText(subText);
        }

        boolean allowClose = settings.getAllowClose();
        if (allowClose) {
            final Intent closeAppIntent = new Intent(context, BackgroundModeCloseReceiver.class);
            final PendingIntent closeIntent = PendingIntent.getBroadcast(context, 1337, closeAppIntent, PendingIntent.FLAG_IMMUTABLE);
            final String closeIconName = settings.getCloseIcon();
            final String closeTitle = settings.getCloseTitle();
            NotificationCompat.Action.Builder closeAction = new NotificationCompat.Action.Builder(
                getIconResId(closeIconName),
                closeTitle,
                closeIntent
            );
            notification.addAction(closeAction.build());
        }

        boolean hidden = settings.getHidden();
        if (hidden) {
            notification.setPriority(NotificationCompat.PRIORITY_MIN);
        }

        if (bigText || text.contains("\n")) {
            notification.setStyle(new NotificationCompat.BigTextStyle().bigText(text));
        }

        notification.setVisibility(getVisibility(visibility));

        String hexColor = settings.getColor();
        setColor(notification, hexColor);

        boolean resume = settings.getResume();
        if (intent != null && resume) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent contentIntent = PendingIntent.getActivity(context, NOTIFICATION_ID, intent, PendingIntent.FLAG_IMMUTABLE);

            notification.setContentIntent(contentIntent);
        }

        // Android 12
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            notification.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }

        return notification.build();
    }

    @NonNull
    private static NotificationChannel getNotificationChannel(BackgroundModeSettings settings, String CHANNEL_ID) {
        CharSequence name = settings.getChannelName();
        // The user-visible description of the channel.
        String description = settings.getChannelDescription();

        int importance = NotificationManager.IMPORTANCE_LOW;

        NotificationChannel mChannel = null;
        mChannel = new NotificationChannel(CHANNEL_ID, name, importance);

        // Configure the notification channel.
        mChannel.setDescription(description);
        mChannel.setShowBadge(false);
        if (settings.getSilent()) {
            mChannel.setSound(null, null);
            mChannel.enableVibration(false);
        }
        return mChannel;
    }

    /**
     * Update the notification.
     *
     * @param settings The config settings
     */
    private void updateNotification(BackgroundModeSettings settings) {
        getNotificationManager().notify(NOTIFICATION_ID, createNotification(settings));
    }

    static boolean isRunning() {
        return runningService.get() != null;
    }

    static boolean updateRunningNotification(BackgroundModeSettings settings) {
        // Also replace settings for an intent that has not reached onStartCommand yet.
        if (requestedSettings != null) requestedSettings = settings;
        BackgroundModeService service = runningService.get();
        if (service == null) return false;
        try {
            service.updateNotification(settings);
            return true;
        } catch (RuntimeException e) {
            Log.w(service.TAG, "Unable to update background notification", e);
            return false;
        }
    }

    /**
     * Retrieves the resource ID of the sent icon name
     *
     * @param name Name of the resource to return
     */
    private int getIconResId(String name) {
        int resId = getIconResId(name, "mipmap");

        if (resId == 0) {
            resId = getIconResId(name, "drawable");
        }

        if (resId == 0) {
            resId = getIconResId("icon", "mipmap");
        }

        if (resId == 0) {
            resId = getIconResId("icon", "drawable");
        }

        return resId;
    }

    /**
     * Retrieve resource id of the specified icon.
     *
     * @param icon The name of the icon.
     * @param type The resource type where to look for.
     *
     * @return The resource id or 0 if not found.
     */
    private int getIconResId(String icon, String type) {
        Resources res = getResources();
        String pkgName = getPackageName();

        return res.getIdentifier(icon, type, pkgName);
    }

    /**
     * Get the visibility constant from a string.
     *
     * @param visibility one of 'public', 'private', 'secret'
     *
     * @return The visibility constant if a match is found, 'private' otherwise
     */
    private int getVisibility(Visibility visibility) {
        if (visibility == Visibility.PUBLIC) {
            return Notification.VISIBILITY_PUBLIC;
        } else if (visibility == Visibility.SECRET) {
            return Notification.VISIBILITY_SECRET;
        } else {
            return Notification.VISIBILITY_PRIVATE;
        }
    }

    /**
     * Set notification color if its supported by the SDK.
     *
     * @param notification A Notification.Builder instance
     * @param color An hex color (red: FF0000)
     */
    private void setColor(NotificationCompat.Builder notification, String color) {
        if (color == null) {
            return;
        }

        try {
            int aRGB = Integer.parseInt(color, 16) + 0xFF000000;
            notification.setColor(aRGB);
        } catch (Exception e) {
            Log.d(TAG, "setColor error" + e.getMessage());
        }
    }

    /**
     * Returns the shared notification service manager.
     */
    private NotificationManager getNotificationManager() {
        return (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    }
}
