# @anuradev/capacitor-background-mode

Capacitor plugin to enable background mode

This plugin replace to [capacitor-plugin-background-mode](https://github.com/angeloraso/capacitor-plugin-background-mode)

## Install

```bash
npm install @anuradev/capacitor-background-mode
npx cap sync
```

### Background microphone access

Background microphone access is disabled by default. To enable it, declare the
required permissions in the consuming application's `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
```

### Automatic Android lifecycle mode

`autoStartOnBackground` defaults to `false`: `enable()` starts the service
immediately when the activity is resumed. A legacy enable made in the background
is deferred until the next resume. With `true`, call `enable()` while the activity
is **visible**, preferably resumed (interactive). It arms the mode without keeping a
foreground service or its notification running while the app is in the foreground.

Request permissions from your application while it is resumed, before arming the
mode. The plugin never opens permission dialogs from lifecycle callbacks.
`FOREGROUND_SERVICE_MICROPHONE` is a manifest permission; the runtime request asks
for `RECORD_AUDIO`. Notification permission is required by this plugin, including
when microphone access is disabled.

```typescript
import { BackgroundMode } from '@anuradev/capacitor-background-mode';

// Supply your application's lifecycle gate. It must wait for native resume after
// permission UI; do not implement it with a fixed delay or a Home listener.
async function enableForSession(
  waitUntilActivityResumed: () => Promise<void>,
): Promise<boolean> {
  await waitUntilActivityResumed();
  const { notifications } = await BackgroundMode.requestNotificationsPermission();
  if (notifications !== 'granted') return false;

  await waitUntilActivityResumed();
  const { microphone } = await BackgroundMode.requestMicrophonePermission();
  if (microphone !== 'granted') return false;

  await waitUntilActivityResumed();
  await BackgroundMode.enable({
    autoStartOnBackground: true,
    allowMicrophoneInBackground: true,
    title: 'Anura',
    text: 'Available for calls',
    hidden: false,
  });
  return true;
}

// Login: await enableForSession(yourActivityResumeGate).
// Handle rejected promises and keep background-dependent features off on failure.
// Home / screen lock: native onPause requests the service; no JS listener is needed.
// Return to app: native onResume stops it, retaining settings and the armed mode.

// Updates the current notification, or stores the text for the next native start.
await BackgroundMode.updateNotification({ text: 'Waiting for calls' });

// Logout: cancels pending starts, stops the service and clears settings.
await BackgroundMode.disable();
```

`enable()` rejects missing permissions/manifest requirements and rejects automatic
arming outside a visible activity. Check the returned permission states; do not
assume a completed permission request means the user granted it. If Android blocks
a later service start or permissions are revoked between checks, the plugin catches
the failure, releases service resources and logs a warning (`BackgroundMode` or
`BackgroundModeService`) instead of propagating the exception. The mode remains
armed; it may retry on the next pause after returning to the app and restoring
permissions. It never retries an automatic start from `onStop()` or a delayed JS call.
A successful `enable()` means armed/enabled, not guaranteed background execution.

| API | Contract |
| --- | --- |
| `isEnabled()` | `{ enabled: true }` while the mode is enabled/armed, even with no service. |
| `isActive()` | `{ activated: true }` only after successful foreground promotion, until stopped. A pending start is not active. |
| `disable()` | Disarms, invalidates pending native starts, stops the service and resets settings, even if no service was running. |
| `updateNotification()` | Merges notification settings while active, pending or armed. Does not start a service. Select lifecycle mode through `enable()`. Microphone type changes apply on the next service start. |

The automatic request runs synchronously from Capacitor's `handleOnPause()`, before
`onStop()`. Pause means loss of interaction and can happen while the activity is
still visible (a translucent activity, some system UI, or multi-window). Therefore a
service/notification can appear briefly in those cases. Merely losing window focus
without a pause does not start it. Waiting until the activity is fully invisible
would be too late for microphone foreground-service eligibility. Resume cancels
pending automatic requests as well as stopping an already active service, retaining
the notification settings for the next pause.

Events keep their existing lifecycle meaning: `appInBackground` is emitted on
`onStop()` (no longer visible), and `appInForeground` on `onResume()`. They are
lifecycle notifications, not service-success events. Both window events and plugin
listeners are gated until the WebView has finished loading; early/loading events
are dropped, not replayed. Register listeners after the bridge is ready. Consumers
must not use these JS events to start a microphone service on Home.

Removing the task from Recents or using the notification Close action disarms the
mode and stops the service. Activity destruction also disarms and stops it, cancels
delayed WebView work and releases resources; this includes activity recreation.
Call `enable()` again in the new activity after it resumes. The service uses
`START_NOT_STICKY`; configuration and arming are in memory and are not restored
after process death. Back behavior depends on Android/the host activity: if it
backgrounds the task, automatic mode can run; if it finishes/destroys the activity,
the plugin shuts down. There is no headless execution guarantee.

Android can still reject a start, kill the process, revoke a permission or restrict
microphone access. The plugin does not capture audio itself or grant WebView media
permission. Keep the app's audio/WebRTC permission flow and platform requirements.
Battery optimization exemptions do not grant microphone permission or guarantee
that JavaScript continues running. This option is Android-only; it adds no iOS/web
background-service implementation.

Android references: [foreground service start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start),
[foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types),
and [activity lifecycle](https://developer.android.com/guide/components/activities/activity-lifecycle).

### Device validation required

Validate on physical devices, particularly Android 12+, Android 14+ with microphone permissions, and supported
OEM variants. Inspect Logcat, service state, notification, audio and JS events.

| Scenario | Expected checks |
| --- | --- |
| Arm while resumed | Enabled true, active false, no persistent service notification. Omitted/false option retains immediate legacy start. |
| Home | Request from native pause; active after promotion; background event on stop; microphone remains usable. |
| Back | Check both task backgrounding and activity finishing; destruction leaves no service or armed state. |
| Screen lock | Verify pause/start, background notification and microphone continuity; check unlock/resume stops service. |
| Return to app | Active false, enabled true; settings retained; a second Home uses the updated notification text. |
| Permissions denied/revoked | Enable rejects unmet requirements; a later failure logs and leaves no active service; no lifecycle dialogs or app crash. Regrant visibly before retrying. |
| Rapid Home/resume/disable | No duplicate service; stale intents cannot reactivate after disable or resume. Include disable while a start is pending and re-enable immediately. |
| Pause without stop | Multi-window/translucent UI may start the service while still visible; no background event until stop; resume stops it. |
| Notification updates | Update while active, while start is pending and while armed; latest text appears on next start without changing automatic mode. |
| Recents / Close / destroy | Disarmed, no remaining notification/wake lock; no automatic restart. Include rotation/recreation and process death. |
| Cold start / WebView reload | No event delivery before page readiness; later transitions deliver through window events and plugin listeners. |

## API

<docgen-index>

* [`enable(...)`](#enable)
* [`disable()`](#disable)
* [`updateNotification(...)`](#updatenotification)
* [`checkNotificationsPermission()`](#checknotificationspermission)
* [`requestNotificationsPermission()`](#requestnotificationspermission)
* [`checkMicrophonePermission()`](#checkmicrophonepermission)
* [`requestMicrophonePermission()`](#requestmicrophonepermission)
* [`checkBatteryOptimizations()`](#checkbatteryoptimizations)
* [`requestDisableBatteryOptimizations()`](#requestdisablebatteryoptimizations)
* [`enableWebViewOptimizations()`](#enablewebviewoptimizations)
* [`disableWebViewOptimizations()`](#disablewebviewoptimizations)
* [`moveToBackground()`](#movetobackground)
* [`moveToForeground()`](#movetoforeground)
* [`isScreenOff()`](#isscreenoff)
* [`isEnabled()`](#isenabled)
* [`isActive()`](#isactive)
* [`wakeUp()`](#wakeup)
* [`unlock()`](#unlock)
* [`addListener('appInBackground', ...)`](#addlistenerappinbackground-)
* [`addListener('appInForeground', ...)`](#addlistenerappinforeground-)
* [`removeAllListeners()`](#removealllisteners)
* [Interfaces](#interfaces)
* [Type Aliases](#type-aliases)

</docgen-index>

<docgen-api>
<!--Update the source file JSDoc comments and rerun docgen to update the docs below-->

### enable(...)

```typescript
enable(settings: Partial<ISettings>) => Promise<void>
```

Enable/arm the mode. Android rejects missing requirements; automatic mode requires a visible activity.

| Param          | Type                                                                                  |
| -------------- | ------------------------------------------------------------------------------------- |
| **`settings`** | <code><a href="#partial">Partial</a>&lt;<a href="#isettings">ISettings</a>&gt;</code> |

--------------------


### disable()

```typescript
disable() => Promise<void>
```

Disarm, cancel pending starts and stop the service.

--------------------


### updateNotification(...)

```typescript
updateNotification(settings: Partial<ISettings>) => Promise<void>
```

Update/store notification settings. Configure lifecycle mode with enable(); microphone type changes apply on the next service start.

| Param          | Type                                                                                  |
| -------------- | ------------------------------------------------------------------------------------- |
| **`settings`** | <code><a href="#partial">Partial</a>&lt;<a href="#isettings">ISettings</a>&gt;</code> |

--------------------


### checkNotificationsPermission()

```typescript
checkNotificationsPermission() => Promise<NotificationPermissionStatus>
```

**Returns:** <code>Promise&lt;<a href="#notificationpermissionstatus">NotificationPermissionStatus</a>&gt;</code>

--------------------


### requestNotificationsPermission()

```typescript
requestNotificationsPermission() => Promise<NotificationPermissionStatus>
```

**Returns:** <code>Promise&lt;<a href="#notificationpermissionstatus">NotificationPermissionStatus</a>&gt;</code>

--------------------


### checkMicrophonePermission()

```typescript
checkMicrophonePermission() => Promise<MicrophonePermissionStatus>
```

**Returns:** <code>Promise&lt;<a href="#microphonepermissionstatus">MicrophonePermissionStatus</a>&gt;</code>

--------------------


### requestMicrophonePermission()

```typescript
requestMicrophonePermission() => Promise<MicrophonePermissionStatus>
```

**Returns:** <code>Promise&lt;<a href="#microphonepermissionstatus">MicrophonePermissionStatus</a>&gt;</code>

--------------------


### checkBatteryOptimizations()

```typescript
checkBatteryOptimizations() => Promise<{ enabled: boolean; }>
```

**Returns:** <code>Promise&lt;{ enabled: boolean; }&gt;</code>

--------------------


### requestDisableBatteryOptimizations()

```typescript
requestDisableBatteryOptimizations() => Promise<{ enabled: boolean; }>
```

**Returns:** <code>Promise&lt;{ enabled: boolean; }&gt;</code>

--------------------


### enableWebViewOptimizations()

```typescript
enableWebViewOptimizations() => Promise<void>
```

--------------------


### disableWebViewOptimizations()

```typescript
disableWebViewOptimizations() => Promise<void>
```

--------------------


### moveToBackground()

```typescript
moveToBackground() => Promise<void>
```

--------------------


### moveToForeground()

```typescript
moveToForeground() => Promise<void>
```

--------------------


### isScreenOff()

```typescript
isScreenOff() => Promise<{ isScreenOff: boolean; }>
```

**Returns:** <code>Promise&lt;{ isScreenOff: boolean; }&gt;</code>

--------------------


### isEnabled()

```typescript
isEnabled() => Promise<{ enabled: boolean; }>
```

Whether the mode is enabled/armed, independently of service execution.

**Returns:** <code>Promise&lt;{ enabled: boolean; }&gt;</code>

--------------------


### isActive()

```typescript
isActive() => Promise<{ activated: boolean; }>
```

Whether the foreground service has successfully started and is still running.

**Returns:** <code>Promise&lt;{ activated: boolean; }&gt;</code>

--------------------


### wakeUp()

```typescript
wakeUp() => Promise<void>
```

--------------------


### unlock()

```typescript
unlock() => Promise<void>
```

--------------------


### addListener('appInBackground', ...)

```typescript
addListener(eventName: 'appInBackground', listenerFunc: () => void) => Promise<PluginListenerHandle>
```

| Param              | Type                           |
| ------------------ | ------------------------------ |
| **`eventName`**    | <code>'appInBackground'</code> |
| **`listenerFunc`** | <code>() =&gt; void</code>     |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### addListener('appInForeground', ...)

```typescript
addListener(eventName: 'appInForeground', listenerFunc: () => void) => Promise<PluginListenerHandle>
```

| Param              | Type                           |
| ------------------ | ------------------------------ |
| **`eventName`**    | <code>'appInForeground'</code> |
| **`listenerFunc`** | <code>() =&gt; void</code>     |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

--------------------


### removeAllListeners()

```typescript
removeAllListeners() => Promise<void>
```

--------------------


### Interfaces


#### ISettings

| Prop                              | Type                                           | Description                                                                                                                                                                       | Default            |
| --------------------------------- | ---------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------ |
| **`title`**                       | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`text`**                        | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`subText`**                     | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`bigText`**                     | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`resume`**                      | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`silent`**                      | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`hidden`**                      | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`color`**                       | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`icon`**                        | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`channelName`**                 | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`channelDescription`**          | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`allowClose`**                  | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`closeIcon`**                   | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`closeTitle`**                  | <code>string</code>                            |                                                                                                                                                                                   |                    |
| **`showWhen`**                    | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`disableWebViewOptimization`**  | <code>boolean</code>                           |                                                                                                                                                                                   |                    |
| **`allowMicrophoneInBackground`** | <code>boolean</code>                           | Allows the foreground service to use the microphone while the app is in the background.                                                                                           | <code>false</code> |
| **`autoStartOnBackground`**       | <code>boolean</code>                           | Android: arm while the activity is visible, start on native onPause, stop on onResume. Request notification/microphone permissions before enabling. Does not request permissions. | <code>false</code> |
| **`visibility`**                  | <code>'public' \| 'private' \| 'secret'</code> |                                                                                                                                                                                   |                    |


#### NotificationPermissionStatus

| Prop                | Type                                                        |
| ------------------- | ----------------------------------------------------------- |
| **`notifications`** | <code><a href="#permissionstate">PermissionState</a></code> |


#### MicrophonePermissionStatus

| Prop             | Type                                                        |
| ---------------- | ----------------------------------------------------------- |
| **`microphone`** | <code><a href="#permissionstate">PermissionState</a></code> |


#### PluginListenerHandle

| Prop         | Type                                      |
| ------------ | ----------------------------------------- |
| **`remove`** | <code>() =&gt; Promise&lt;void&gt;</code> |


### Type Aliases


#### Partial

Make all properties in T optional

<code>{ [P in keyof T]?: T[P]; }</code>


#### PermissionState

<code>'prompt' | 'prompt-with-rationale' | 'granted' | 'denied'</code>

</docgen-api>
