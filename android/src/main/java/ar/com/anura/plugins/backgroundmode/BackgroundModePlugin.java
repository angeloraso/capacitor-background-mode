package ar.com.anura.plugins.backgroundmode;

import android.Manifest;
import android.content.Context;
import android.os.Build;
import android.view.View;
import android.webkit.WebView;
import android.webkit.RenderProcessGoneDetail;
import androidx.appcompat.app.AppCompatActivity;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.WebViewListener;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

@CapacitorPlugin(
    name = "BackgroundMode",
    permissions = {
        @Permission(
            alias = BackgroundModePlugin.BACKGROUND_MODE_NOTIFICATIONS_PERMISSION,
            strings = { Manifest.permission.POST_NOTIFICATIONS }
        ),
        @Permission(
            alias = BackgroundModePlugin.BACKGROUND_MODE_MICROPHONE_PERMISSION,
            strings = { Manifest.permission.RECORD_AUDIO }
        )
    }
)
public class BackgroundModePlugin extends Plugin {

    private BackgroundMode backgroundMode;
    private boolean webViewReady;
    private boolean destroyed;
    private final WebViewListener webViewListener = new WebViewListener() {
        @Override
        public void onPageStarted(WebView webView) { webViewReady = false; }
        @Override
        public void onPageLoaded(WebView webView) { webViewReady = true; }
        @Override
        public boolean onRenderProcessGone(WebView webView, RenderProcessGoneDetail detail) {
            webViewReady = false;
            return false;
        }
    };

    // Capacitor invokes plugin methods on its worker thread; lifecycle and service use main.
    private void runOnMain(PluginCall call, Runnable action) {
        getActivity().runOnUiThread(() -> {
            if (destroyed) {
                call.reject("Activity has been destroyed");
                return;
            }
            try {
                action.run();
            } catch (RuntimeException e) {
                call.reject(e.getMessage(), e);
            }
        });
    }

    private boolean requireResumedActivity(PluginCall call) {
        if (backgroundMode.isActivityResumed()) return true;
        call.reject("Request permissions while the activity is resumed");
        return false;
    }

    static final String BACKGROUND_MODE_NOTIFICATIONS_PERMISSION = "notifications";
    static final String BACKGROUND_MODE_MICROPHONE_PERMISSION = "microphone";

    public void load() {
        AppCompatActivity activity = getActivity();
        Context context = getContext();
        View webView = bridge.getWebView();
        backgroundMode = new BackgroundMode(activity, context, webView);
        bridge.addWebViewListener(webViewListener);
        backgroundMode.setBackgroundModeEventListener(this::onBackgroundModeEvent);
    }

    void onBackgroundModeEvent(String event) {
        // Initial resume can precede injection of window.Capacitor. Drop early events.
        if (destroyed || !webViewReady || bridge == null || bridge.getWebView() == null) return;
        JSObject jsObject = new JSObject();
        switch (event) {
            case BackgroundMode.EVENT_APP_IN_BACKGROUND:
            case BackgroundMode.EVENT_APP_IN_FOREGROUND:
                bridge.triggerWindowJSEvent(event);
                notifyListeners(event, jsObject);
                break;
        }
    }

    @PluginMethod
    public void enable(PluginCall call) {
        if (getActivity().isFinishing()) {
            String appFinishingMsg = getActivity().getString(R.string.app_finishing);
            call.reject(appFinishingMsg);
            return;
        }

        BackgroundModeSettings settings = getBackgroundModeSettings(call);

        runOnMain(call, () -> {
            backgroundMode.enable(settings);
            call.resolve();
        });
    }

    @Override
    public void handleOnPause() {
        if (backgroundMode != null) backgroundMode.onPause();
    }

    /**
     * Called when the activity is no longer visible to the user.
     */
    @Override
    public void handleOnStop() {
        if (backgroundMode != null) backgroundMode.onStop();
    }

    /**
     * Called when the activity will start interacting with the user.
     */
    @Override
    public void handleOnResume() {
        if (backgroundMode != null) backgroundMode.onResume();
    }

    /**
     * Called when the activity will be destroyed.
     */
    @Override
    public void handleOnDestroy() {
        destroyed = true;
        webViewReady = false;
        if (bridge != null) bridge.removeWebViewListener(webViewListener);
        if (backgroundMode != null) backgroundMode.onDestroy();
    }

    @PluginMethod
    public void disable(PluginCall call) {
        // Logout/cleanup must be allowed even when the activity is finishing.
        runOnMain(call, () -> {
            backgroundMode.disable();
            call.resolve();
        });
    }

    private BackgroundModeSettings getBackgroundModeSettings(PluginCall call) {
        String title = call.getString("title");
        String text = call.getString("text");
        String subText = call.getString("subText");
        Boolean bigText = call.getBoolean("bigText");
        Boolean resume = call.getBoolean("resume");
        Boolean silent = call.getBoolean("silent");
        Boolean hidden = call.getBoolean("hidden");
        String color = call.getString("color");
        String icon = call.getString("icon");
        String channelName = call.getString("channelName");
        String channelDescription = call.getString("channelDescription");
        Boolean allowClose = call.getBoolean("allowClose");
        String closeIcon = call.getString("closeIcon");
        String closeTitle = call.getString("closeTitle");
        Boolean showWhen = call.getBoolean("showWhen");
        String visibility = call.getString("visibility");
        Boolean disableWebViewOptimization = call.getBoolean("disableWebViewOptimization");
        Boolean allowMicrophoneInBackground = call.getBoolean("allowMicrophoneInBackground");
        Boolean autoStartOnBackground = call.getBoolean("autoStartOnBackground");

        return new BackgroundModeSettings.Builder()
            .title(title)
            .text(text)
            .subText(subText)
            .bigText(bigText)
            .resume(resume)
            .silent(silent)
            .hidden(hidden)
            .color(color)
            .icon(icon)
            .channelName(channelName)
            .channelDescription(channelDescription)
            .allowClose(allowClose)
            .closeIcon(closeIcon)
            .closeTitle(closeTitle)
            .showWhen(showWhen)
            .visibility(Visibility.valueOfLabel(visibility))
            .disableWebViewOptimization(disableWebViewOptimization)
            .allowMicrophoneInBackground(allowMicrophoneInBackground)
            .autoStartOnBackground(autoStartOnBackground)
            .buildRaw();
    }

    @PluginMethod
    public void updateNotification(PluginCall call) {
        if (getActivity().isFinishing()) {
            String appFinishingMsg = getActivity().getString(R.string.app_finishing);
            call.reject(appFinishingMsg);
            return;
        }

        BackgroundModeSettings settings = getBackgroundModeSettings(call);

        runOnMain(call, () -> {
            backgroundMode.updateNotification(settings);
            call.resolve();
        });
    }

    @PluginMethod
    public void moveToBackground(PluginCall call) {
        backgroundMode.moveToBackground();
        call.resolve();
    }

    @PluginMethod
    public void moveToForeground(PluginCall call) {
        backgroundMode.moveToForeground();
        call.resolve();
    }

    @PluginMethod
    public void isScreenOff(PluginCall call) {
        boolean isScreenOff = backgroundMode.isScreenOff();
        JSObject res = new JSObject();
        res.put("isScreenOff", isScreenOff);
        call.resolve(res);
    }

    @PluginMethod
    public void isEnabled(PluginCall call) {
        boolean isEnabled = backgroundMode.isEnabled();
        JSObject res = new JSObject();
        res.put("enabled", isEnabled);
        call.resolve(res);
    }

    @PluginMethod
    public void isActive(PluginCall call) {
        boolean isActive = backgroundMode.isActive();
        JSObject res = new JSObject();
        res.put("activated", isActive);
        call.resolve(res);
    }

    @PluginMethod
    public void wakeUp(PluginCall call) {
        backgroundMode.wakeUp();
        call.resolve();
    }

    @PluginMethod
    public void unlock(PluginCall call) {
        backgroundMode.unlock();
        call.resolve();
    }

    @PluginMethod
    public void checkBatteryOptimizations(PluginCall call) {
        boolean isIgnoring = backgroundMode.isIgnoringBatteryOptimizations();
        JSObject res = new JSObject();
        res.put("enabled", !isIgnoring);
        call.resolve(res);
    }

    @PluginMethod
    public void requestDisableBatteryOptimizations(PluginCall call) {
        runOnMain(call, () -> {
            if (!requireResumedActivity(call)) return;
            backgroundMode.requestDisableBatteryOptimizations((boolean isIgnoring) -> {
                JSObject res = new JSObject();
                res.put("enabled", !isIgnoring);
                call.resolve(res);
            });
        });
    }

    @PluginMethod
    public void enableWebViewOptimizations(PluginCall call) {
        runOnMain(call, () -> {
            backgroundMode.enableWebViewOptimizations();
            call.resolve();
        });
    }

    @PluginMethod
    public void disableWebViewOptimizations(PluginCall call) {
        runOnMain(call, () -> {
            backgroundMode.disableWebViewOptimizations();
            call.resolve();
        });
    }

    @PluginMethod
    public void checkNotificationsPermission(PluginCall call) {
        notificationPermissionCallback(call);
    }

    @PluginMethod
    public void requestNotificationsPermission(PluginCall call) {
        runOnMain(call, () -> {
            if (!requireResumedActivity(call)) return;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || getPermissionState(BACKGROUND_MODE_NOTIFICATIONS_PERMISSION) == PermissionState.GRANTED) {
                notificationPermissionCallback(call);
            } else {
                requestPermissionForAlias(BACKGROUND_MODE_NOTIFICATIONS_PERMISSION, call, "notificationPermissionCallback");
            }
        });
    }

    @PermissionCallback
    private void notificationPermissionCallback(PluginCall call) {
        JSObject permissionsResultJSON = new JSObject();
        permissionsResultJSON.put(BACKGROUND_MODE_NOTIFICATIONS_PERMISSION, getPermissionText(backgroundMode.areNotificationsEnabled()));
        call.resolve(permissionsResultJSON);
    }

    @PluginMethod
    public void checkMicrophonePermission(PluginCall call) {
        microphonePermissionCallback(call);
    }

    @PluginMethod
    public void requestMicrophonePermission(PluginCall call) {
        runOnMain(call, () -> {
            if (!requireResumedActivity(call)) return;
            if (getPermissionState(BACKGROUND_MODE_MICROPHONE_PERMISSION) == PermissionState.GRANTED) {
                microphonePermissionCallback(call);
            } else {
                requestPermissionForAlias(BACKGROUND_MODE_MICROPHONE_PERMISSION, call, "microphonePermissionCallback");
            }
        });
    }

    @PermissionCallback
    private void microphonePermissionCallback(PluginCall call) {
        JSObject permissionResultJSON = new JSObject();
        permissionResultJSON.put(BACKGROUND_MODE_MICROPHONE_PERMISSION, getPermissionText(backgroundMode.isMicrophoneEnabled()));
        call.resolve(permissionResultJSON);
    }

    private String getPermissionText(boolean enabled) {
        if (enabled) {
            return "granted";
        } else {
            return "denied";
        }
    }
}
