import type { PluginListenerHandle, PermissionState } from "@capacitor/core";
export interface NotificationPermissionStatus {
    notifications: PermissionState;
}
export interface MicrophonePermissionStatus {
    microphone: PermissionState;
}
export interface ISettings {
    title: string;
    text: string;
    subText: string;
    bigText: boolean;
    resume: boolean;
    silent: boolean;
    hidden: boolean;
    color: string;
    icon: string;
    channelName: string;
    channelDescription: string;
    allowClose: boolean;
    closeIcon: string;
    closeTitle: string;
    showWhen: boolean;
    disableWebViewOptimization: boolean;
    /**
     * Allows the foreground service to use the microphone while the app is in the background.
     * @default false
     */
    allowMicrophoneInBackground: boolean;
    /**
     * Android: arm while the activity is visible, start on native onPause, stop on onResume.
     * Request notification/microphone permissions before enabling. Does not request permissions.
     * @default false
     */
    autoStartOnBackground?: boolean;
    visibility: 'public' | 'private' | 'secret';
}
export interface BackgroundModePlugin {
    /** Enable/arm the mode. Android rejects missing requirements; automatic mode requires a visible activity. */
    enable(settings: Partial<ISettings>): Promise<void>;
    /** Disarm, cancel pending starts and stop the service. */
    disable(): Promise<void>;
    /** Update/store notification settings. Configure lifecycle mode with enable(); microphone type changes apply on the next service start. */
    updateNotification(settings: Partial<ISettings>): Promise<void>;
    checkNotificationsPermission(): Promise<NotificationPermissionStatus>;
    requestNotificationsPermission(): Promise<NotificationPermissionStatus>;
    checkMicrophonePermission(): Promise<MicrophonePermissionStatus>;
    requestMicrophonePermission(): Promise<MicrophonePermissionStatus>;
    checkBatteryOptimizations(): Promise<{
        enabled: boolean;
    }>;
    requestDisableBatteryOptimizations(): Promise<{
        enabled: boolean;
    }>;
    enableWebViewOptimizations(): Promise<void>;
    disableWebViewOptimizations(): Promise<void>;
    moveToBackground(): Promise<void>;
    moveToForeground(): Promise<void>;
    isScreenOff(): Promise<{
        isScreenOff: boolean;
    }>;
    /** Whether the mode is enabled/armed, independently of service execution. */
    isEnabled(): Promise<{
        enabled: boolean;
    }>;
    /** Whether the foreground service has successfully started and is still running. */
    isActive(): Promise<{
        activated: boolean;
    }>;
    wakeUp(): Promise<void>;
    unlock(): Promise<void>;
    addListener(eventName: 'appInBackground', listenerFunc: () => void): Promise<PluginListenerHandle>;
    addListener(eventName: 'appInForeground', listenerFunc: () => void): Promise<PluginListenerHandle>;
    removeAllListeners(): Promise<void>;
}
