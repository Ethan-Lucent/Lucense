#define NOMINMAX
#define WIN32_LEAN_AND_MEAN

#include <windows.h>
#include <roapi.h>
#include <winstring.h>
#include <wrl.h>
#include <wrl/event.h>
#include <wrl/wrappers/corewrappers.h>
#include <systemmediatransportcontrolsinterop.h>
#include <windows.media.h>
#include <windows.storage.h>
#include <windows.storage.streams.h>
#include <windows.foundation.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdlib>
#include <future>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

#pragma comment(lib, "ole32.lib")
#pragma comment(lib, "runtimeobject.lib")
#pragma comment(lib, "user32.lib")

using namespace Microsoft::WRL;
using namespace Microsoft::WRL::Wrappers;
namespace Media = ABI::Windows::Media;
namespace Storage = ABI::Windows::Storage;
namespace Streams = ABI::Windows::Storage::Streams;
namespace Foundation = ABI::Windows::Foundation;

extern "C" {
    // action: 1=Play, 2=Pause, 3=Next, 4=Previous, 5=Stop, 6=Seek(positionMs)
    typedef void(__stdcall* LucenseSmtcCallback)(int action, int64_t value);
}

namespace {

constexpr int ACTION_PLAY = 1;
constexpr int ACTION_PAUSE = 2;
constexpr int ACTION_NEXT = 3;
constexpr int ACTION_PREVIOUS = 4;
constexpr int ACTION_STOP = 5;
constexpr int ACTION_SEEK = 6;

struct DesiredState {
    bool dirty = false;
    bool playing = false;
    bool hasTrack = false;
    bool canNext = true;
    bool canPrevious = true;
    std::wstring title;
    std::wstring artist;
    std::wstring album;
    std::wstring coverPath;
    int64_t positionMs = 0;
    int64_t durationMs = 0;
};

std::mutex g_mutex;
std::condition_variable g_cv;
std::thread g_worker;
bool g_running = false;
LucenseSmtcCallback g_callback = nullptr;
DesiredState g_desired;
std::atomic<uint64_t> g_coverGen{0};

// Accessed exclusively on the worker thread.
std::wstring g_lastCoverPath;
std::wstring g_lastTitle;
std::wstring g_lastArtist;
std::wstring g_lastAlbum;
bool g_lastPlaying = false;
int64_t g_lastTimelinePosMs = -1;
int64_t g_lastTimelineDurMs = -1;
std::chrono::steady_clock::time_point g_lastTimelineAt{};

ComPtr<Media::ISystemMediaTransportControls> g_smtc;
ComPtr<Media::ISystemMediaTransportControls2> g_smtc2;
EventRegistrationToken g_buttonToken{};
EventRegistrationToken g_seekToken{};
bool g_hasButtonToken = false;
bool g_hasSeekToken = false;

void dispatchCallback(int action, int64_t value = 0) {
    LucenseSmtcCallback cb = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        cb = g_callback;
    }
    if (cb) {
        cb(action, value);
    }
}

template <typename TInterface>
void setHStringProperty(
    const ComPtr<TInterface>& props,
    HRESULT(STDMETHODCALLTYPE TInterface::*setter)(HSTRING),
    const std::wstring& value
) {
    HString str;
    if (SUCCEEDED(str.Set(value.c_str(), static_cast<unsigned int>(value.size())))) {
        (props.Get()->*setter)(str.Get());
    }
}

void applyThumbnailAsync(const std::wstring& path, uint64_t gen) {
    if (path.empty()) return;

    ComPtr<Storage::IStorageFileStatics> fileStatics;
    HRESULT hr = ::RoGetActivationFactory(
        HStringReference(RuntimeClass_Windows_Storage_StorageFile).Get(),
        IID_PPV_ARGS(&fileStatics)
    );
    if (FAILED(hr) || !fileStatics) return;

    HString hPath;
    if (FAILED(hPath.Set(path.c_str(), static_cast<unsigned int>(path.size())))) return;

    ComPtr<Foundation::IAsyncOperation<Storage::StorageFile*>> op;
    hr = fileStatics->GetFileFromPathAsync(hPath.Get(), &op);
    if (FAILED(hr) || !op) return;

    auto handler = Callback<Foundation::IAsyncOperationCompletedHandler<Storage::StorageFile*>>(
        [gen](Foundation::IAsyncOperation<Storage::StorageFile*>* asyncOp, AsyncStatus status) -> HRESULT {
            if (status != AsyncStatus::Completed) return S_OK;
            if (g_coverGen.load(std::memory_order_acquire) != gen) return S_OK;

            ComPtr<Storage::IStorageFile> file;
            if (FAILED(asyncOp->GetResults(&file)) || !file) return S_OK;

            ComPtr<Streams::IRandomAccessStreamReferenceStatics> streamStatics;
            if (FAILED(::RoGetActivationFactory(
                HStringReference(RuntimeClass_Windows_Storage_Streams_RandomAccessStreamReference).Get(),
                IID_PPV_ARGS(&streamStatics)
            )) || !streamStatics) {
                return S_OK;
            }

            ComPtr<Streams::IRandomAccessStreamReference> streamRef;
            if (FAILED(streamStatics->CreateFromFile(file.Get(), &streamRef)) || !streamRef) {
                return S_OK;
            }

            // Copy COM pointer under lock and release mutex before calling WinRT COM to avoid re-entrancy deadlocks.
            ComPtr<Media::ISystemMediaTransportControls> smtc;
            {
                std::lock_guard<std::mutex> lock(g_mutex);
                if (!g_running || !g_smtc || g_coverGen.load(std::memory_order_acquire) != gen) {
                    return S_OK;
                }
                smtc = g_smtc;
            }
            ComPtr<Media::ISystemMediaTransportControlsDisplayUpdater> updater;
            if (SUCCEEDED(smtc->get_DisplayUpdater(&updater)) && updater) {
                updater->put_Thumbnail(streamRef.Get());
                updater->Update();
            }
            return S_OK;
        }
    );
    if (handler) {
        op->put_Completed(handler.Get());
    }
}

bool initSmtcOnWorker(HWND hwnd) {
    ComPtr<ISystemMediaTransportControlsInterop> interop;
    HRESULT hr = ::RoGetActivationFactory(
        HStringReference(RuntimeClass_Windows_Media_SystemMediaTransportControls).Get(),
        IID_PPV_ARGS(&interop)
    );
    if (FAILED(hr) || !interop) return false;

    ComPtr<Media::ISystemMediaTransportControls> smtc;
    hr = interop->GetForWindow(hwnd, IID_PPV_ARGS(&smtc));
    if (FAILED(hr) || !smtc) return false;

    smtc->put_IsEnabled(TRUE);
    smtc->put_IsPlayEnabled(TRUE);
    smtc->put_IsPauseEnabled(TRUE);
    smtc->put_IsPreviousEnabled(TRUE);
    smtc->put_IsNextEnabled(TRUE);
    smtc->put_IsStopEnabled(TRUE);
    smtc->put_PlaybackStatus(Media::MediaPlaybackStatus_Stopped);

    auto btnHandler = Callback<Foundation::ITypedEventHandler<
        Media::SystemMediaTransportControls*,
        Media::SystemMediaTransportControlsButtonPressedEventArgs*
    >>(
        [](Media::ISystemMediaTransportControls*, Media::ISystemMediaTransportControlsButtonPressedEventArgs* args) -> HRESULT {
            if (!args) return S_OK;
            Media::SystemMediaTransportControlsButton btn;
            if (FAILED(args->get_Button(&btn))) return S_OK;
            switch (btn) {
                case Media::SystemMediaTransportControlsButton_Play: dispatchCallback(ACTION_PLAY); break;
                case Media::SystemMediaTransportControlsButton_Pause: dispatchCallback(ACTION_PAUSE); break;
                case Media::SystemMediaTransportControlsButton_Next: dispatchCallback(ACTION_NEXT); break;
                case Media::SystemMediaTransportControlsButton_Previous: dispatchCallback(ACTION_PREVIOUS); break;
                case Media::SystemMediaTransportControlsButton_Stop: dispatchCallback(ACTION_STOP); break;
                default: break;
            }
            return S_OK;
        }
    );
    if (btnHandler && SUCCEEDED(smtc->add_ButtonPressed(btnHandler.Get(), &g_buttonToken))) {
        g_hasButtonToken = true;
    }

    ComPtr<Media::ISystemMediaTransportControls2> smtc2;
    if (SUCCEEDED(smtc.As(&smtc2)) && smtc2) {
        auto seekHandler = Callback<Foundation::ITypedEventHandler<
            Media::SystemMediaTransportControls*,
            Media::PlaybackPositionChangeRequestedEventArgs*
        >>(
            [](Media::ISystemMediaTransportControls*, Media::IPlaybackPositionChangeRequestedEventArgs* args) -> HRESULT {
                if (!args) return S_OK;
                Foundation::TimeSpan ts{};
                if (SUCCEEDED(args->get_RequestedPlaybackPosition(&ts))) {
                    int64_t ms = ts.Duration / 10000LL;
                    if (ms < 0) ms = 0;
                    dispatchCallback(ACTION_SEEK, ms);
                }
                return S_OK;
            }
        );
        if (seekHandler && SUCCEEDED(smtc2->add_PlaybackPositionChangeRequested(seekHandler.Get(), &g_seekToken))) {
            g_hasSeekToken = true;
        }
    }

    std::lock_guard<std::mutex> lock(g_mutex);
    g_smtc = smtc;
    g_smtc2 = smtc2;
    return true;
}

void resetWorkerCache() {
    g_lastCoverPath.clear();
    g_lastTitle.clear();
    g_lastArtist.clear();
    g_lastAlbum.clear();
    g_lastPlaying = false;
    g_lastTimelinePosMs = -1;
    g_lastTimelineDurMs = -1;
}

void cleanupSmtc() {
    ComPtr<Media::ISystemMediaTransportControls> smtc;
    ComPtr<Media::ISystemMediaTransportControls2> smtc2;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        smtc = g_smtc;
        smtc2 = g_smtc2;
        g_smtc.Reset();
        g_smtc2.Reset();
    }
    resetWorkerCache();
    if (smtc2 && g_hasSeekToken) {
        smtc2->remove_PlaybackPositionChangeRequested(g_seekToken);
        g_hasSeekToken = false;
    }
    if (smtc) {
        if (g_hasButtonToken) {
            smtc->remove_ButtonPressed(g_buttonToken);
            g_hasButtonToken = false;
        }
        ComPtr<Media::ISystemMediaTransportControlsDisplayUpdater> updater;
        if (SUCCEEDED(smtc->get_DisplayUpdater(&updater)) && updater) {
            updater->ClearAll();
            updater->Update();
        }
        smtc->put_IsEnabled(FALSE);
    }
}

void applyState(const DesiredState& state) {
    ComPtr<Media::ISystemMediaTransportControls> smtc;
    ComPtr<Media::ISystemMediaTransportControls2> smtc2;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        smtc = g_smtc;
        smtc2 = g_smtc2;
    }
    if (!smtc) return;

    smtc->put_IsPreviousEnabled(state.hasTrack && state.canPrevious ? TRUE : FALSE);
    smtc->put_IsNextEnabled(state.hasTrack && state.canNext ? TRUE : FALSE);

    if (!state.hasTrack) {
        smtc->put_PlaybackStatus(Media::MediaPlaybackStatus_Stopped);
        ComPtr<Media::ISystemMediaTransportControlsDisplayUpdater> updater;
        if (SUCCEEDED(smtc->get_DisplayUpdater(&updater)) && updater) {
            updater->ClearAll();
            updater->Update();
        }
        resetWorkerCache();
        return;
    }

    bool playStateChanged = (state.playing != g_lastPlaying);
    smtc->put_PlaybackStatus(
        state.playing ? Media::MediaPlaybackStatus_Playing : Media::MediaPlaybackStatus_Paused
    );
    g_lastPlaying = state.playing;

    bool metaChanged = state.title != g_lastTitle ||
        state.artist != g_lastArtist ||
        state.album != g_lastAlbum ||
        state.coverPath != g_lastCoverPath;

    if (metaChanged) {
        ComPtr<Media::ISystemMediaTransportControlsDisplayUpdater> updater;
        if (SUCCEEDED(smtc->get_DisplayUpdater(&updater)) && updater) {
            updater->put_Type(Media::MediaPlaybackType_Music);
            if (state.coverPath.empty() && !g_lastCoverPath.empty()) {
                updater->put_Thumbnail(nullptr);
            }
            ComPtr<Media::IMusicDisplayProperties> music;
            if (SUCCEEDED(updater->get_MusicProperties(&music)) && music) {
                setHStringProperty(music, &Media::IMusicDisplayProperties::put_Title, state.title);
                setHStringProperty(music, &Media::IMusicDisplayProperties::put_Artist, state.artist);
                ComPtr<Media::IMusicDisplayProperties2> music2;
                if (SUCCEEDED(music.As(&music2)) && music2) {
                    setHStringProperty(music2, &Media::IMusicDisplayProperties2::put_AlbumTitle, state.album);
                }
            }
            updater->Update();
        }
        g_lastTitle = state.title;
        g_lastArtist = state.artist;
        g_lastAlbum = state.album;

        if (state.coverPath != g_lastCoverPath) {
            g_lastCoverPath = state.coverPath;
            uint64_t gen = g_coverGen.fetch_add(1, std::memory_order_acq_rel) + 1;
            if (!state.coverPath.empty()) {
                applyThumbnailAsync(state.coverPath, gen);
            }
        }
    }

    // Throttle SMTC timeline updates: Windows extrapolates playback position automatically,
    // so only push when track/duration/play-state changes, on seek jumps (>1.5s drift), or every 5s.
    if (smtc2 && state.durationMs > 0) {
        auto now = std::chrono::steady_clock::now();
        int64_t elapsedMs = g_lastTimelinePosMs >= 0
            ? std::chrono::duration_cast<std::chrono::milliseconds>(now - g_lastTimelineAt).count()
            : 10000;
        int64_t expectedPos = g_lastPlaying && g_lastTimelinePosMs >= 0
            ? g_lastTimelinePosMs + elapsedMs
            : g_lastTimelinePosMs;
        int64_t drift = std::abs(state.positionMs - expectedPos);
        bool shouldPushTimeline = metaChanged ||
            playStateChanged ||
            state.durationMs != g_lastTimelineDurMs ||
            g_lastTimelinePosMs < 0 ||
            drift > 1500 ||
            elapsedMs >= 5000;

        if (shouldPushTimeline) {
            ComPtr<IInspectable> insp;
            if (SUCCEEDED(::RoActivateInstance(
                HStringReference(RuntimeClass_Windows_Media_SystemMediaTransportControlsTimelineProperties).Get(),
                &insp
            )) && insp) {
                ComPtr<Media::ISystemMediaTransportControlsTimelineProperties> tl;
                if (SUCCEEDED(insp.As(&tl)) && tl) {
                    int64_t dur = state.durationMs * 10000LL;
                    int64_t pos = state.positionMs < 0 ? 0 : state.positionMs;
                    if (pos > state.durationMs) pos = state.durationMs;
                    int64_t posTicks = pos * 10000LL;

                    tl->put_StartTime(Foundation::TimeSpan{0});
                    tl->put_MinSeekTime(Foundation::TimeSpan{0});
                    tl->put_Position(Foundation::TimeSpan{posTicks});
                    tl->put_MaxSeekTime(Foundation::TimeSpan{dur});
                    tl->put_EndTime(Foundation::TimeSpan{dur});
                    smtc2->UpdateTimelineProperties(tl.Get());
                    g_lastTimelinePosMs = pos;
                    g_lastTimelineDurMs = state.durationMs;
                    g_lastTimelineAt = now;
                }
            }
        }
    }
}

void workerMain(HWND hwnd, std::promise<bool>* initPromise) {
    bool roOk = false;
    bool promised = false;
    try {
        HRESULT roHr = ::RoInitialize(RO_INIT_MULTITHREADED);
        roOk = SUCCEEDED(roHr);
        if (roHr == RPC_E_CHANGED_MODE) {
            roOk = SUCCEEDED(::RoInitialize(RO_INIT_SINGLETHREADED));
        }

        bool ok = initSmtcOnWorker(hwnd);
        initPromise->set_value(ok);
        promised = true;
        if (!ok) {
            if (roOk) ::RoUninitialize();
            return;
        }

        while (true) {
            DesiredState snapshot;
            {
                std::unique_lock<std::mutex> lock(g_mutex);
                g_cv.wait(lock, [] { return !g_running || g_desired.dirty; });
                if (!g_running) break;
                snapshot = g_desired;
                g_desired.dirty = false;
            }
            applyState(snapshot);
        }

        cleanupSmtc();
        if (roOk) ::RoUninitialize();
    } catch (...) {
        if (!promised) {
            try { initPromise->set_value(false); } catch (...) {}
        }
        try { cleanupSmtc(); } catch (...) {}
        if (roOk) ::RoUninitialize();
    }
}

}  // namespace

extern "C" {

__declspec(dllexport) int __stdcall lucense_smtc_init(HWND hwnd, LucenseSmtcCallback callback) {
    try {
        if (!hwnd || !IsWindow(hwnd)) return -1;

        {
            std::lock_guard<std::mutex> lock(g_mutex);
            if (g_running) {
                g_running = false;
                g_cv.notify_all();
            }
        }
        if (g_worker.joinable()) {
            g_worker.join();
        }

        {
            std::lock_guard<std::mutex> lock(g_mutex);
            g_callback = callback;
            g_desired = DesiredState{};
            g_running = true;
        }

        auto promise = std::make_unique<std::promise<bool>>();
        auto future = promise->get_future();
        g_worker = std::thread(workerMain, hwnd, promise.get());
        bool ok = future.get();
        if (!ok) {
            {
                std::lock_guard<std::mutex> lock(g_mutex);
                g_running = false;
                g_cv.notify_all();
            }
            if (g_worker.joinable()) g_worker.join();
            return -2;
        }
        return 1;
    } catch (...) {
        return -99;
    }
}

__declspec(dllexport) void __stdcall lucense_smtc_update(
    int playing,
    int hasTrack,
    int canPrevious,
    int canNext,
    const wchar_t* title,
    const wchar_t* artist,
    const wchar_t* album,
    const wchar_t* coverPath,
    int64_t positionMs,
    int64_t durationMs
) {
    try {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_running) return;
        g_desired.playing = playing != 0;
        g_desired.hasTrack = hasTrack != 0;
        g_desired.canPrevious = canPrevious != 0;
        g_desired.canNext = canNext != 0;
        g_desired.title = title ? title : L"";
        g_desired.artist = artist ? artist : L"";
        g_desired.album = album ? album : L"";
        g_desired.coverPath = coverPath ? coverPath : L"";
        g_desired.positionMs = positionMs;
        g_desired.durationMs = durationMs;
        g_desired.dirty = true;
        g_cv.notify_all();
    } catch (...) {
    }
}

__declspec(dllexport) void __stdcall lucense_smtc_shutdown() {
    try {
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            if (!g_running) return;
            g_running = false;
            g_callback = nullptr;
            g_cv.notify_all();
        }
        if (g_worker.joinable()) {
            g_worker.join();
        }
    } catch (...) {
    }
}

}  // extern "C"
