// Native macOS bridge for Lucense Desktop (liblucense-macos.dylib).
//
// Exposes genuine Apple framework integrations over a flat C ABI for JNA:
//   - MediaPlayer.framework:     MPNowPlayingInfoCenter + MPRemoteCommandCenter
//   - CoreAudio.framework:       AudioObjectAddPropertyListenerBlock hotplug events
//   - IOKit + AppKit:            IOPMAssertion sleep prevention + NSWorkspace sleep/wake
//   - Carbon.framework:          RegisterEventHotKey global shortcut without accessibility prompt
//   - UserNotifications:         Now Playing notifications with artwork attachment
//   - Security.framework:        macOS Keychain generic-password credential storage
//   - Foundation / sysctl:       macOS version, Rosetta detection, system dark appearance
//
// Build on macOS:
//   clang++ -std=c++17 -fobjc-arc -ObjC++ -dynamiclib -O2 -Wall -Wextra \
//     -mmacosx-version-min=11.0 \
//     -framework Foundation -framework AppKit -framework MediaPlayer \
//     -framework CoreAudio -framework IOKit -framework Carbon \
//     -framework Security -framework UserNotifications \
//     -o liblucense-macos.dylib desktop/native/lucense_macos.mm

#import <Foundation/Foundation.h>
#import <AppKit/AppKit.h>
#import <MediaPlayer/MediaPlayer.h>
#import <CoreAudio/CoreAudio.h>
#import <IOKit/pwr_mgt/IOPMLib.h>
#import <Carbon/Carbon.h>
#import <Security/Security.h>
#import <UserNotifications/UserNotifications.h>

#include <sys/sysctl.h>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>

#define LUCENSE_EXPORT __attribute__((visibility("default")))

extern "C" {
    // Media action codes match WindowsSmtc:
    // 1=Play, 2=Pause, 3=Next, 4=Previous, 5=Stop, 6=Seek(positionMs), 7=TogglePlayPause
    typedef void (*LucenseMacMediaCallback)(int action, int64_t value);
    // defaultChanged: 1 if default output device changed, 0 if device topology changed
    typedef void (*LucenseMacAudioCallback)(int defaultChanged);
    // event: 1=WillSleep, 2=DidWake
    typedef void (*LucenseMacPowerCallback)(int event);
    // Fired when the registered Carbon global hotkey is pressed
    typedef void (*LucenseMacHotkeyCallback)(void);
}

namespace {

constexpr int ACTION_PLAY = 1;
constexpr int ACTION_PAUSE = 2;
constexpr int ACTION_NEXT = 3;
constexpr int ACTION_PREVIOUS = 4;
constexpr int ACTION_STOP = 5;
constexpr int ACTION_SEEK = 6;
constexpr int ACTION_TOGGLE_PLAY_PAUSE = 7;

constexpr int POWER_WILL_SLEEP = 1;
constexpr int POWER_DID_WAKE = 2;

static inline void runOnMainAsync(dispatch_block_t block) {
    if ([NSThread isMainThread]) {
        block();
    } else {
        dispatch_async(dispatch_get_main_queue(), block);
    }
}

static inline bool runOnMainSyncIfAppRunning(dispatch_block_t block) {
    if ([NSThread isMainThread]) {
        block();
        return true;
    }
    if (NSApp == nil || ![NSApp isRunning]) {
        return false;
    }
    dispatch_sync(dispatch_get_main_queue(), block);
    return true;
}

constexpr AudioObjectPropertyElement kMainAudioElement = 0;

static int copyUtf8ToBuffer(NSString* str, char* outBuf, int outBufLen) {
    if (!str || !outBuf || outBufLen <= 0) return -1;
    const char* utf8 = [str UTF8String];
    if (!utf8) return -1;
    size_t len = std::strlen(utf8);
    size_t copyLen = len < static_cast<size_t>(outBufLen - 1) ? len : static_cast<size_t>(outBufLen - 1);
    std::memcpy(outBuf, utf8, copyLen);
    outBuf[copyLen] = '\0';
    return static_cast<int>(copyLen);
}

// ---- MediaPlayer (Now Playing + Remote Command Center) ---------------------

std::recursive_mutex g_mediaMutex;
LucenseMacMediaCallback g_mediaCallback = nullptr;
bool g_mediaRunning = false;
id g_playTarget = nil;
id g_pauseTarget = nil;
id g_toggleTarget = nil;
id g_nextTarget = nil;
id g_prevTarget = nil;
id g_stopTarget = nil;
id g_seekTarget = nil;
std::string g_cachedArtworkPath;
MPMediaItemArtwork* g_cachedArtwork = nil;

static void dispatchMediaAction(int action, int64_t value = 0) {
    LucenseMacMediaCallback cb = nullptr;
    {
        std::lock_guard<std::recursive_mutex> lock(g_mediaMutex);
        cb = g_mediaCallback;
    }
    if (cb) {
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INTERACTIVE, 0), ^{
            cb(action, value);
        });
    }
}

// ---- CoreAudio Hotplug Monitor ---------------------------------------------

std::mutex g_audioMutex;
LucenseMacAudioCallback g_audioCallback = nullptr;
bool g_audioMonitorActive = false;
dispatch_queue_t g_audioQueue = nil;
AudioObjectPropertyListenerBlock g_defaultDeviceBlock = nil;
AudioObjectPropertyListenerBlock g_devicesListBlock = nil;

// ---- Power Management (IOPMAssertion + NSWorkspace Sleep/Wake) -------------

std::recursive_mutex g_powerMutex;
LucenseMacPowerCallback g_powerCallback = nullptr;
bool g_powerRunning = false;
id g_sleepObserver = nil;
id g_wakeObserver = nil;
IOPMAssertionID g_powerAssertionId = 0;
bool g_powerAssertionHeld = false;

// ---- Carbon Global Hotkey --------------------------------------------------

std::recursive_mutex g_hotkeyMutex;
LucenseMacHotkeyCallback g_hotkeyCallback = nullptr;
EventHandlerRef g_hotkeyHandler = nullptr;
EventHotKeyRef g_hotkeyRef = nullptr;
constexpr OSType LUCENSE_HOTKEY_SIG = 'LCNS';
constexpr UInt32 LUCENSE_HOTKEY_ID = 1;

static OSStatus carbonHotkeyHandler(EventHandlerCallRef /*nextHandler*/, EventRef event, void* /*userData*/) {
    EventHotKeyID hkId{};
    OSStatus err = GetEventParameter(
        event,
        kEventParamDirectObject,
        typeEventHotKeyID,
        nullptr,
        sizeof(EventHotKeyID),
        nullptr,
        &hkId
    );
    if (err == noErr && hkId.signature == LUCENSE_HOTKEY_SIG && hkId.id == LUCENSE_HOTKEY_ID) {
        LucenseMacHotkeyCallback cb = nullptr;
        {
            std::lock_guard<std::recursive_mutex> lock(g_hotkeyMutex);
            cb = g_hotkeyCallback;
        }
        if (cb) {
            dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INTERACTIVE, 0), ^{
                cb();
            });
        }
    }
    return noErr;
}

// ---- Notifications ---------------------------------------------------------

std::atomic<bool> g_notifyAuthRequested{false};

}  // namespace

extern "C" {

// ---- Media Controls --------------------------------------------------------

LUCENSE_EXPORT int lucense_mac_media_init(LucenseMacMediaCallback callback) {
    @autoreleasepool {
        std::lock_guard<std::recursive_mutex> lock(g_mediaMutex);
        g_mediaCallback = callback;
        if (g_mediaRunning) return 1;
        g_mediaRunning = true;

        runOnMainAsync(^{
            std::lock_guard<std::recursive_mutex> innerLock(g_mediaMutex);
            if (!g_mediaRunning) return;
            MPRemoteCommandCenter* center = [MPRemoteCommandCenter sharedCommandCenter];

            center.playCommand.enabled = YES;
            g_playTarget = [center.playCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* /*event*/) {
                dispatchMediaAction(ACTION_PLAY, 0);
                return MPRemoteCommandHandlerStatusSuccess;
            }];

            center.pauseCommand.enabled = YES;
            g_pauseTarget = [center.pauseCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* /*event*/) {
                dispatchMediaAction(ACTION_PAUSE, 0);
                return MPRemoteCommandHandlerStatusSuccess;
            }];

            center.togglePlayPauseCommand.enabled = YES;
            g_toggleTarget = [center.togglePlayPauseCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* /*event*/) {
                dispatchMediaAction(ACTION_TOGGLE_PLAY_PAUSE, 0);
                return MPRemoteCommandHandlerStatusSuccess;
            }];

            center.nextTrackCommand.enabled = YES;
            g_nextTarget = [center.nextTrackCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* /*event*/) {
                dispatchMediaAction(ACTION_NEXT, 0);
                return MPRemoteCommandHandlerStatusSuccess;
            }];

            center.previousTrackCommand.enabled = YES;
            g_prevTarget = [center.previousTrackCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* /*event*/) {
                dispatchMediaAction(ACTION_PREVIOUS, 0);
                return MPRemoteCommandHandlerStatusSuccess;
            }];

            center.stopCommand.enabled = YES;
            g_stopTarget = [center.stopCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* /*event*/) {
                dispatchMediaAction(ACTION_STOP, 0);
                return MPRemoteCommandHandlerStatusSuccess;
            }];

            center.changePlaybackPositionCommand.enabled = YES;
            g_seekTarget = [center.changePlaybackPositionCommand addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent* event) {
                if ([event isKindOfClass:[MPChangePlaybackPositionCommandEvent class]]) {
                    MPChangePlaybackPositionCommandEvent* posEvent = (MPChangePlaybackPositionCommandEvent*)event;
                    int64_t ms = static_cast<int64_t>(posEvent.positionTime * 1000.0);
                    if (ms < 0) ms = 0;
                    dispatchMediaAction(ACTION_SEEK, ms);
                }
                return MPRemoteCommandHandlerStatusSuccess;
            }];
        });

        return 1;
    }
}

LUCENSE_EXPORT void lucense_mac_media_update(
    int playing,
    int hasTrack,
    int canPrevious,
    int canNext,
    const char* titleUtf8,
    const char* artistUtf8,
    const char* albumUtf8,
    const char* coverPathUtf8,
    int64_t positionMs,
    int64_t durationMs
) {
    @autoreleasepool {
        std::string title = titleUtf8 ? titleUtf8 : "";
        std::string artist = artistUtf8 ? artistUtf8 : "";
        std::string album = albumUtf8 ? albumUtf8 : "";
        std::string coverPath = coverPathUtf8 ? coverPathUtf8 : "";

        runOnMainAsync(^{
            std::lock_guard<std::recursive_mutex> lock(g_mediaMutex);
            if (!g_mediaRunning) return;

            MPNowPlayingInfoCenter* infoCenter = [MPNowPlayingInfoCenter defaultCenter];
            MPRemoteCommandCenter* commandCenter = [MPRemoteCommandCenter sharedCommandCenter];

            commandCenter.previousTrackCommand.enabled = (hasTrack != 0 && canPrevious != 0);
            commandCenter.nextTrackCommand.enabled = (hasTrack != 0 && canNext != 0);
            commandCenter.changePlaybackPositionCommand.enabled = (hasTrack != 0 && durationMs > 0);

            if (hasTrack == 0) {
                infoCenter.nowPlayingInfo = nil;
                infoCenter.playbackState = MPNowPlayingPlaybackStateStopped;
                g_cachedArtworkPath.clear();
                g_cachedArtwork = nil;
                return;
            }

            NSMutableDictionary<NSString*, id>* info = [NSMutableDictionary dictionary];
            if (!title.empty()) {
                info[MPMediaItemPropertyTitle] = [NSString stringWithUTF8String:title.c_str()];
            }
            if (!artist.empty()) {
                info[MPMediaItemPropertyArtist] = [NSString stringWithUTF8String:artist.c_str()];
            }
            if (!album.empty()) {
                info[MPMediaItemPropertyAlbumTitle] = [NSString stringWithUTF8String:album.c_str()];
            }
            if (durationMs > 0) {
                info[MPMediaItemPropertyPlaybackDuration] = @(static_cast<double>(durationMs) / 1000.0);
            }
            double elapsed = positionMs > 0 ? static_cast<double>(positionMs) / 1000.0 : 0.0;
            info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = @(elapsed);
            info[MPNowPlayingInfoPropertyPlaybackRate] = @(playing != 0 ? 1.0 : 0.0);
            info[MPNowPlayingInfoPropertyDefaultPlaybackRate] = @(1.0);

            if (coverPath != g_cachedArtworkPath) {
                g_cachedArtworkPath = coverPath;
                g_cachedArtwork = nil;
                if (!coverPath.empty()) {
                    NSString* nsPath = [NSString stringWithUTF8String:coverPath.c_str()];
                    NSImage* img = [[NSImage alloc] initWithContentsOfFile:nsPath];
                    if (img && img.size.width > 0 && img.size.height > 0) {
                        g_cachedArtwork = [[MPMediaItemArtwork alloc] initWithBoundsSize:img.size
                                                                          requestHandler:^NSImage* _Nonnull(CGSize /*size*/) {
                            return img;
                        }];
                    }
                }
            }
            if (g_cachedArtwork != nil) {
                info[MPMediaItemPropertyArtwork] = g_cachedArtwork;
            }

            infoCenter.nowPlayingInfo = info;
            infoCenter.playbackState = (playing != 0)
                ? MPNowPlayingPlaybackStatePlaying
                : MPNowPlayingPlaybackStatePaused;
        });
    }
}

LUCENSE_EXPORT void lucense_mac_media_shutdown(void) {
    @autoreleasepool {
        std::lock_guard<std::recursive_mutex> lock(g_mediaMutex);
        g_mediaCallback = nullptr;
        if (!g_mediaRunning) return;
        g_mediaRunning = false;

        runOnMainAsync(^{
            std::lock_guard<std::recursive_mutex> innerLock(g_mediaMutex);
            MPRemoteCommandCenter* center = [MPRemoteCommandCenter sharedCommandCenter];
            if (g_playTarget) { [center.playCommand removeTarget:g_playTarget]; g_playTarget = nil; }
            if (g_pauseTarget) { [center.pauseCommand removeTarget:g_pauseTarget]; g_pauseTarget = nil; }
            if (g_toggleTarget) { [center.togglePlayPauseCommand removeTarget:g_toggleTarget]; g_toggleTarget = nil; }
            if (g_nextTarget) { [center.nextTrackCommand removeTarget:g_nextTarget]; g_nextTarget = nil; }
            if (g_prevTarget) { [center.previousTrackCommand removeTarget:g_prevTarget]; g_prevTarget = nil; }
            if (g_stopTarget) { [center.stopCommand removeTarget:g_stopTarget]; g_stopTarget = nil; }
            if (g_seekTarget) { [center.changePlaybackPositionCommand removeTarget:g_seekTarget]; g_seekTarget = nil; }

            MPNowPlayingInfoCenter* infoCenter = [MPNowPlayingInfoCenter defaultCenter];
            infoCenter.nowPlayingInfo = nil;
            infoCenter.playbackState = MPNowPlayingPlaybackStateStopped;
            g_cachedArtworkPath.clear();
            g_cachedArtwork = nil;
        });
    }
}

// ---- CoreAudio Hotplug Monitor ---------------------------------------------

LUCENSE_EXPORT int lucense_mac_audio_monitor_start(LucenseMacAudioCallback callback) {
    @autoreleasepool {
        std::lock_guard<std::mutex> lock(g_audioMutex);
        g_audioCallback = callback;
        if (g_audioMonitorActive) return 1;

        g_audioQueue = dispatch_queue_create("com.exo.musicplayer.lucense.coreaudio", DISPATCH_QUEUE_SERIAL);

        AudioObjectPropertyAddress defaultAddr = {
            kAudioHardwarePropertyDefaultOutputDevice,
            kAudioObjectPropertyScopeGlobal,
            kMainAudioElement
        };
        AudioObjectPropertyAddress devicesAddr = {
            kAudioHardwarePropertyDevices,
            kAudioObjectPropertyScopeGlobal,
            kMainAudioElement
        };

        g_defaultDeviceBlock = ^(UInt32 /*inNumberAddresses*/, const AudioObjectPropertyAddress* /*inAddresses*/) {
            LucenseMacAudioCallback cb = nullptr;
            {
                std::lock_guard<std::mutex> l(g_audioMutex);
                cb = g_audioCallback;
            }
            if (cb) cb(1);
        };

        g_devicesListBlock = ^(UInt32 /*inNumberAddresses*/, const AudioObjectPropertyAddress* /*inAddresses*/) {
            LucenseMacAudioCallback cb = nullptr;
            {
                std::lock_guard<std::mutex> l(g_audioMutex);
                cb = g_audioCallback;
            }
            if (cb) cb(0);
        };

        OSStatus s1 = AudioObjectAddPropertyListenerBlock(
            kAudioObjectSystemObject, &defaultAddr, g_audioQueue, g_defaultDeviceBlock
        );
        OSStatus s2 = AudioObjectAddPropertyListenerBlock(
            kAudioObjectSystemObject, &devicesAddr, g_audioQueue, g_devicesListBlock
        );
        if (s1 != noErr && s2 != noErr) {
            g_defaultDeviceBlock = nil;
            g_devicesListBlock = nil;
            g_audioQueue = nil;
            return 0;
        }
        g_audioMonitorActive = true;
        return 1;
    }
}

LUCENSE_EXPORT void lucense_mac_audio_monitor_stop(void) {
    @autoreleasepool {
        std::lock_guard<std::mutex> lock(g_audioMutex);
        g_audioCallback = nullptr;
        if (!g_audioMonitorActive) return;
        g_audioMonitorActive = false;

        AudioObjectPropertyAddress defaultAddr = {
            kAudioHardwarePropertyDefaultOutputDevice,
            kAudioObjectPropertyScopeGlobal,
            kMainAudioElement
        };
        AudioObjectPropertyAddress devicesAddr = {
            kAudioHardwarePropertyDevices,
            kAudioObjectPropertyScopeGlobal,
            kMainAudioElement
        };
        if (g_defaultDeviceBlock && g_audioQueue) {
            AudioObjectRemovePropertyListenerBlock(kAudioObjectSystemObject, &defaultAddr, g_audioQueue, g_defaultDeviceBlock);
        }
        if (g_devicesListBlock && g_audioQueue) {
            AudioObjectRemovePropertyListenerBlock(kAudioObjectSystemObject, &devicesAddr, g_audioQueue, g_devicesListBlock);
        }
        g_defaultDeviceBlock = nil;
        g_devicesListBlock = nil;
        g_audioQueue = nil;
    }
}

// ---- Power Management & Sleep/Wake -----------------------------------------

LUCENSE_EXPORT int lucense_mac_power_init(LucenseMacPowerCallback callback) {
    @autoreleasepool {
        std::lock_guard<std::recursive_mutex> lock(g_powerMutex);
        g_powerCallback = callback;
        if (g_powerRunning) return 1;
        g_powerRunning = true;

        runOnMainAsync(^{
            std::lock_guard<std::recursive_mutex> innerLock(g_powerMutex);
            if (!g_powerRunning) return;
            NSNotificationCenter* nc = [[NSWorkspace sharedWorkspace] notificationCenter];
            g_sleepObserver = [nc addObserverForName:NSWorkspaceWillSleepNotification
                                              object:nil
                                               queue:nil
                                          usingBlock:^(NSNotification* /*note*/) {
                LucenseMacPowerCallback cb = nullptr;
                {
                    std::lock_guard<std::recursive_mutex> l(g_powerMutex);
                    cb = g_powerCallback;
                }
                if (cb) {
                    dispatch_async(dispatch_get_global_queue(QOS_CLASS_DEFAULT, 0), ^{
                        cb(POWER_WILL_SLEEP);
                    });
                }
            }];
            g_wakeObserver = [nc addObserverForName:NSWorkspaceDidWakeNotification
                                             object:nil
                                              queue:nil
                                         usingBlock:^(NSNotification* /*note*/) {
                LucenseMacPowerCallback cb = nullptr;
                {
                    std::lock_guard<std::recursive_mutex> l(g_powerMutex);
                    cb = g_powerCallback;
                }
                if (cb) {
                    dispatch_async(dispatch_get_global_queue(QOS_CLASS_DEFAULT, 0), ^{
                        cb(POWER_DID_WAKE);
                    });
                }
            }];
        });

        return 1;
    }
}

LUCENSE_EXPORT void lucense_mac_power_set_prevent_sleep(int prevent, const char* reasonUtf8) {
    @autoreleasepool {
        std::lock_guard<std::recursive_mutex> lock(g_powerMutex);
        if (prevent != 0) {
            if (g_powerAssertionHeld) return;
            NSString* reason = (reasonUtf8 && reasonUtf8[0])
                ? [NSString stringWithUTF8String:reasonUtf8]
                : @"Lucense audio playback";
            IOReturn rc = IOPMAssertionCreateWithName(
                kIOPMAssertionTypePreventUserIdleSystemSleep,
                kIOPMAssertionLevelOn,
                (__bridge CFStringRef)reason,
                &g_powerAssertionId
            );
            if (rc == kIOReturnSuccess) {
                g_powerAssertionHeld = true;
            }
        } else {
            if (!g_powerAssertionHeld) return;
            IOPMAssertionRelease(g_powerAssertionId);
            g_powerAssertionId = 0;
            g_powerAssertionHeld = false;
        }
    }
}

LUCENSE_EXPORT void lucense_mac_power_shutdown(void) {
    @autoreleasepool {
        std::lock_guard<std::recursive_mutex> lock(g_powerMutex);
        g_powerCallback = nullptr;
        if (g_powerAssertionHeld) {
            IOPMAssertionRelease(g_powerAssertionId);
            g_powerAssertionId = 0;
            g_powerAssertionHeld = false;
        }
        if (!g_powerRunning) return;
        g_powerRunning = false;

        runOnMainAsync(^{
            std::lock_guard<std::recursive_mutex> innerLock(g_powerMutex);
            NSNotificationCenter* nc = [[NSWorkspace sharedWorkspace] notificationCenter];
            if (g_sleepObserver) { [nc removeObserver:g_sleepObserver]; g_sleepObserver = nil; }
            if (g_wakeObserver) { [nc removeObserver:g_wakeObserver]; g_wakeObserver = nil; }
        });
    }
}

// ---- Carbon Global Hotkey --------------------------------------------------

LUCENSE_EXPORT int lucense_mac_hotkey_bind(uint32_t macKeyCode, uint32_t carbonModifiers, LucenseMacHotkeyCallback callback) {
    @autoreleasepool {
        __block int result = 0;
        bool ran = runOnMainSyncIfAppRunning(^{
            std::lock_guard<std::recursive_mutex> lock(g_hotkeyMutex);
            if (g_hotkeyRef != nullptr) {
                UnregisterEventHotKey(g_hotkeyRef);
                g_hotkeyRef = nullptr;
            }
            g_hotkeyCallback = callback;

            if (g_hotkeyHandler == nullptr) {
                EventTypeSpec spec;
                spec.eventClass = kEventClassKeyboard;
                spec.eventKind = kEventHotKeyPressed;
                OSStatus installErr = InstallApplicationEventHandler(
                    carbonHotkeyHandler, 1, &spec, nullptr, &g_hotkeyHandler
                );
                if (installErr != noErr) {
                    result = 0;
                    return;
                }
            }

            EventHotKeyID hkId;
            hkId.signature = LUCENSE_HOTKEY_SIG;
            hkId.id = LUCENSE_HOTKEY_ID;
            OSStatus regErr = RegisterEventHotKey(
                macKeyCode,
                carbonModifiers,
                hkId,
                GetApplicationEventTarget(),
                0,
                &g_hotkeyRef
            );
            result = (regErr == noErr && g_hotkeyRef != nullptr) ? 1 : 0;
        });
        return ran ? result : 0;
    }
}

LUCENSE_EXPORT void lucense_mac_hotkey_unbind(void) {
    @autoreleasepool {
        runOnMainAsync(^{
            std::lock_guard<std::recursive_mutex> lock(g_hotkeyMutex);
            g_hotkeyCallback = nullptr;
            if (g_hotkeyRef != nullptr) {
                UnregisterEventHotKey(g_hotkeyRef);
                g_hotkeyRef = nullptr;
            }
        });
    }
}

// ---- Native Notifications (UserNotifications) ------------------------------

LUCENSE_EXPORT int lucense_mac_notify_show(const char* titleUtf8, const char* bodyUtf8, const char* imagePathUtf8) {
    @autoreleasepool {
        // UNUserNotificationCenter raises an exception if the process has no bundle identifier.
        if ([[NSBundle mainBundle] bundleIdentifier] == nil) {
            return 0;
        }
        NSString* title = (titleUtf8 && titleUtf8[0]) ? [NSString stringWithUTF8String:titleUtf8] : @"Lucense";
        NSString* body = (bodyUtf8 && bodyUtf8[0]) ? [NSString stringWithUTF8String:bodyUtf8] : @"";
        NSString* imagePath = (imagePathUtf8 && imagePathUtf8[0]) ? [NSString stringWithUTF8String:imagePathUtf8] : nil;

        UNUserNotificationCenter* center = [UNUserNotificationCenter currentNotificationCenter];
        if (!g_notifyAuthRequested.exchange(true)) {
            [center requestAuthorizationWithOptions:(UNAuthorizationOptionAlert)
                                  completionHandler:^(BOOL /*granted*/, NSError* /*error*/) {}];
        }

        UNMutableNotificationContent* content = [[UNMutableNotificationContent alloc] init];
        content.title = title;
        content.body = body;
        content.sound = nil;  // Silent banner; music is already playing.

        if (imagePath != nil && [[NSFileManager defaultManager] fileExistsAtPath:imagePath]) {
            NSString* ext = [imagePath pathExtension];
            if (ext.length == 0) ext = @"jpg";
            NSString* tmpName = [NSString stringWithFormat:@"lucense-notify-%@.%@", [[NSUUID UUID] UUIDString], ext];
            NSURL* tmpUrl = [NSURL fileURLWithPath:[NSTemporaryDirectory() stringByAppendingPathComponent:tmpName]];
            NSError* copyErr = nil;
            if ([[NSFileManager defaultManager] copyItemAtURL:[NSURL fileURLWithPath:imagePath] toURL:tmpUrl error:&copyErr]) {
                NSError* attErr = nil;
                UNNotificationAttachment* attachment = [UNNotificationAttachment attachmentWithIdentifier:@"cover"
                                                                                                      URL:tmpUrl
                                                                                                  options:nil
                                                                                                    error:&attErr];
                if (attachment != nil) {
                    content.attachments = @[attachment];
                } else {
                    [[NSFileManager defaultManager] removeItemAtURL:tmpUrl error:nil];
                }
            }
        }

        UNNotificationRequest* request = [UNNotificationRequest requestWithIdentifier:@"com.exo.musicplayer.lucense.nowplaying"
                                                                              content:content
                                                                              trigger:nil];
        [center addNotificationRequest:request withCompletionHandler:^(NSError* /*error*/) {}];
        return 1;
    }
}

// ---- Keychain (Security.framework) -----------------------------------------

LUCENSE_EXPORT int lucense_mac_keychain_set(const char* serviceUtf8, const char* accountUtf8, const char* secretUtf8) {
    @autoreleasepool {
        if (!serviceUtf8 || !accountUtf8 || !secretUtf8) return 0;
        NSString* service = [NSString stringWithUTF8String:serviceUtf8];
        NSString* account = [NSString stringWithUTF8String:accountUtf8];
        NSData* data = [[NSString stringWithUTF8String:secretUtf8] dataUsingEncoding:NSUTF8StringEncoding];
        if (!service || !account || !data) return 0;

        NSDictionary* query = @{
            (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
            (__bridge id)kSecAttrService: service,
            (__bridge id)kSecAttrAccount: account,
        };
        SecItemDelete((__bridge CFDictionaryRef)query);

        NSDictionary* addQuery = @{
            (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
            (__bridge id)kSecAttrService: service,
            (__bridge id)kSecAttrAccount: account,
            (__bridge id)kSecValueData: data,
            (__bridge id)kSecAttrAccessible: (__bridge id)kSecAttrAccessibleAfterFirstUnlock,
        };
        OSStatus status = SecItemAdd((__bridge CFDictionaryRef)addQuery, nullptr);
        return status == errSecSuccess ? 1 : 0;
    }
}

LUCENSE_EXPORT int lucense_mac_keychain_get(const char* serviceUtf8, const char* accountUtf8, char* outBuf, int outBufLen) {
    @autoreleasepool {
        if (!serviceUtf8 || !accountUtf8 || !outBuf || outBufLen <= 0) return -1;
        NSString* service = [NSString stringWithUTF8String:serviceUtf8];
        NSString* account = [NSString stringWithUTF8String:accountUtf8];
        if (!service || !account) return -1;

        NSDictionary* query = @{
            (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
            (__bridge id)kSecAttrService: service,
            (__bridge id)kSecAttrAccount: account,
            (__bridge id)kSecReturnData: @YES,
            (__bridge id)kSecMatchLimit: (__bridge id)kSecMatchLimitOne,
        };
        CFTypeRef result = nullptr;
        OSStatus status = SecItemCopyMatching((__bridge CFDictionaryRef)query, &result);
        if (status != errSecSuccess || result == nullptr) return -1;

        NSData* data = (__bridge_transfer NSData*)result;
        NSString* secret = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
        return copyUtf8ToBuffer(secret, outBuf, outBufLen);
    }
}

LUCENSE_EXPORT int lucense_mac_keychain_delete(const char* serviceUtf8, const char* accountUtf8) {
    @autoreleasepool {
        if (!serviceUtf8 || !accountUtf8) return 0;
        NSString* service = [NSString stringWithUTF8String:serviceUtf8];
        NSString* account = [NSString stringWithUTF8String:accountUtf8];
        if (!service || !account) return 0;

        NSDictionary* query = @{
            (__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
            (__bridge id)kSecAttrService: service,
            (__bridge id)kSecAttrAccount: account,
        };
        OSStatus status = SecItemDelete((__bridge CFDictionaryRef)query);
        return (status == errSecSuccess || status == errSecItemNotFound) ? 1 : 0;
    }
}

// ---- System Info & Appearance ----------------------------------------------

LUCENSE_EXPORT int lucense_mac_os_version(char* outBuf, int outBufLen) {
    @autoreleasepool {
        NSString* ver = [[NSProcessInfo processInfo] operatingSystemVersionString];
        return copyUtf8ToBuffer(ver, outBuf, outBufLen);
    }
}

LUCENSE_EXPORT int lucense_mac_is_rosetta(void) {
    int translated = 0;
    size_t size = sizeof(translated);
    if (sysctlbyname("sysctl.proc_translated", &translated, &size, nullptr, 0) == 0) {
        return translated == 1 ? 1 : 0;
    }
    return 0;
}

LUCENSE_EXPORT int lucense_mac_prefers_dark(void) {
    @autoreleasepool {
        NSString* style = [[NSUserDefaults standardUserDefaults] stringForKey:@"AppleInterfaceStyle"];
        if (style != nil && [style caseInsensitiveCompare:@"Dark"] == NSOrderedSame) {
            return 1;
        }
        return 0;
    }
}

}  // extern "C"
