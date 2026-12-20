#define NOMINMAX
#define WIN32_LEAN_AND_MEAN

#include <windows.h>
#include <audioclient.h>
#include <avrt.h>
#include <mmdeviceapi.h>
#include <mmsystem.h>
#include <propsys.h>
#include <wrl/client.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstring>
#include <future>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#pragma comment(lib, "ole32.lib")
#pragma comment(lib, "avrt.lib")
#pragma comment(lib, "winmm.lib")

using Microsoft::WRL::ComPtr;

namespace {

// PKEY_Device_FriendlyName = {a45c254e-df1c-4efd-8020-67d146a850e0}, pid 14.
// Defined locally so we have zero dependency on propsys/uuid static GUID linkage.
constexpr PROPERTYKEY kPkeyDeviceFriendlyName = {
    {0xa45c254e, 0xdf1c, 0x4efd, {0x80, 0x20, 0x67, 0xd1, 0x46, 0xa8, 0x50, 0xe0}},
    14
};

constexpr DWORD kPowerThrottlingIgnoreTimerResolution = 0x4;
constexpr REFERENCE_TIME kHwBufferDuration100Ns = 1000000;  // 100 ms

void disableEcoQos() {
    PROCESS_POWER_THROTTLING_STATE fullState{};
    fullState.Version = PROCESS_POWER_THROTTLING_CURRENT_VERSION;
    fullState.ControlMask = PROCESS_POWER_THROTTLING_EXECUTION_SPEED | kPowerThrottlingIgnoreTimerResolution;
    fullState.StateMask = 0;
    if (::SetProcessInformation(::GetCurrentProcess(), ProcessPowerThrottling, &fullState, sizeof(fullState))) {
        return;
    }
    PROCESS_POWER_THROTTLING_STATE speedOnly{};
    speedOnly.Version = PROCESS_POWER_THROTTLING_CURRENT_VERSION;
    speedOnly.ControlMask = PROCESS_POWER_THROTTLING_EXECUTION_SPEED;
    speedOnly.StateMask = 0;
    ::SetProcessInformation(::GetCurrentProcess(), ProcessPowerThrottling, &speedOnly, sizeof(speedOnly));
}

bool isInvalidatedHresult(HRESULT hr) {
    return hr == AUDCLNT_E_DEVICE_INVALIDATED ||
        hr == AUDCLNT_E_SERVICE_NOT_RUNNING ||
        hr == AUDCLNT_E_RESOURCES_INVALIDATED ||
        hr == AUDCLNT_E_ENDPOINT_CREATE_FAILED;
}

template <typename Fn>
auto runOnMtaThread(Fn&& fn) -> decltype(fn()) {
    using ResultT = decltype(fn());
    std::promise<ResultT> promise;
    auto future = promise.get_future();
    std::thread worker([&promise, fn = std::forward<Fn>(fn)]() mutable {
        HRESULT hr = ::CoInitializeEx(nullptr, COINIT_MULTITHREADED);
        bool comInit = SUCCEEDED(hr);
        try {
            promise.set_value(fn());
        } catch (...) {
            try {
                promise.set_exception(std::current_exception());
            } catch (...) {}
        }
        if (comInit) ::CoUninitialize();
    });
    worker.join();
    return future.get();
}

std::wstring readFriendlyName(IMMDevice* device) {
    if (!device) return L"";
    ComPtr<IPropertyStore> store;
    if (FAILED(device->OpenPropertyStore(STGM_READ, &store)) || !store) return L"";
    PROPVARIANT var;
    ::PropVariantInit(&var);
    std::wstring result;
    if (SUCCEEDED(store->GetValue(kPkeyDeviceFriendlyName, &var)) && var.vt == VT_LPWSTR && var.pwszVal) {
        result = var.pwszVal;
    }
    ::PropVariantClear(&var);
    return result;
}

bool resolveTargetDevice(IMMDeviceEnumerator* enumerator, const wchar_t* deviceIdOrName, ComPtr<IMMDevice>& outDevice) {
    if (!enumerator) return false;
    if (!deviceIdOrName || deviceIdOrName[0] == L'\0') {
        return SUCCEEDED(enumerator->GetDefaultAudioEndpoint(eRender, eConsole, &outDevice)) && outDevice != nullptr;
    }

    if (SUCCEEDED(enumerator->GetDevice(deviceIdOrName, &outDevice)) && outDevice != nullptr) {
        DWORD state = 0;
        if (SUCCEEDED(outDevice->GetState(&state)) && state == DEVICE_STATE_ACTIVE) {
            return true;
        }
        outDevice.Reset();
    }

    ComPtr<IMMDeviceCollection> collection;
    if (FAILED(enumerator->EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE, &collection)) || !collection) {
        return false;
    }
    UINT count = 0;
    if (FAILED(collection->GetCount(&count))) return false;
    std::wstring wanted(deviceIdOrName);
    for (UINT i = 0; i < count; ++i) {
        ComPtr<IMMDevice> candidate;
        if (FAILED(collection->Item(i, &candidate)) || !candidate) continue;
        if (readFriendlyName(candidate.Get()) == wanted) {
            outDevice = candidate;
            return true;
        }
    }
    return false;
}

struct WasapiStream {
    int sampleRate = 48000;
    int channels = 2;
    int blockAlign = 4;
    int ringCapBytes = 0;

    std::vector<uint8_t> ring;
    size_t ringHead = 0;  // write offset
    size_t ringTail = 0;  // read offset
    size_t ringUsed = 0;
    std::mutex ringMutex;

    std::atomic<bool> stopReq{false};
    std::atomic<bool> paused{false};
    std::atomic<bool> flushReq{false};
    std::atomic<bool> invalidated{false};
    std::atomic<int64_t> framesPlayed{0};
    std::atomic<int> lastHwPadding{0};

    std::mutex flushMutex;
    std::condition_variable flushCv;

    HANDLE hControlEvent = nullptr;
    std::thread worker;

    ~WasapiStream() {
        if (hControlEvent) {
            ::CloseHandle(hControlEvent);
            hControlEvent = nullptr;
        }
    }

    void signalControl() {
        if (hControlEvent) ::SetEvent(hControlEvent);
    }

    size_t readFromRing(uint8_t* dst, size_t maxBytes) {
        std::lock_guard<std::mutex> lock(ringMutex);
        size_t toCopy = std::min(maxBytes, ringUsed);
        if (toCopy == 0) return 0;
        size_t first = std::min(toCopy, ringCapBytes - ringTail);
        std::memcpy(dst, ring.data() + ringTail, first);
        size_t second = toCopy - first;
        if (second > 0) {
            std::memcpy(dst + first, ring.data(), second);
        }
        ringTail = (ringTail + toCopy) % ringCapBytes;
        ringUsed -= toCopy;
        return toCopy;
    }

    size_t writeToRing(const uint8_t* src, size_t maxBytes) {
        std::lock_guard<std::mutex> lock(ringMutex);
        size_t freeBytes = static_cast<size_t>(ringCapBytes) - ringUsed;
        size_t aligned = std::min(maxBytes, freeBytes);
        aligned -= (aligned % static_cast<size_t>(blockAlign));
        if (aligned == 0) return 0;
        size_t first = std::min(aligned, static_cast<size_t>(ringCapBytes) - ringHead);
        std::memcpy(ring.data() + ringHead, src, first);
        size_t second = aligned - first;
        if (second > 0) {
            std::memcpy(ring.data(), src + first, second);
        }
        ringHead = (ringHead + aligned) % static_cast<size_t>(ringCapBytes);
        ringUsed += aligned;
        return aligned;
    }

    void clearRing() {
        std::lock_guard<std::mutex> lock(ringMutex);
        ringHead = 0;
        ringTail = 0;
        ringUsed = 0;
    }

    int bufferedBytes() {
        std::lock_guard<std::mutex> lock(ringMutex);
        return static_cast<int>(ringUsed);
    }

    int freeBytes() {
        std::lock_guard<std::mutex> lock(ringMutex);
        return ringCapBytes - static_cast<int>(ringUsed);
    }
};

void renderWorkerMain(
    WasapiStream* stream,
    std::wstring deviceId,
    std::promise<bool>* initPromise
) {
    bool comInit = false;
    bool mmTimerOn = false;
    HANDLE mmcssHandle = nullptr;
    HANDLE hAudioEvent = nullptr;
    bool promised = false;

    auto failInit = [&]() {
        stream->invalidated.store(true, std::memory_order_release);
        if (!promised) {
            promised = true;
            try { initPromise->set_value(false); } catch (...) {}
        }
    };

    try {
        HRESULT hr = ::CoInitializeEx(nullptr, COINIT_MULTITHREADED);
        comInit = SUCCEEDED(hr);

        DWORD taskIndex = 0;
        mmcssHandle = ::AvSetMmThreadCharacteristicsW(L"Pro Audio", &taskIndex);
        ::SetThreadPriority(::GetCurrentThread(), THREAD_PRIORITY_TIME_CRITICAL);
        mmTimerOn = (::timeBeginPeriod(1) == TIMERR_NOERROR);

        ComPtr<IMMDeviceEnumerator> enumerator;
        hr = ::CoCreateInstance(
            __uuidof(MMDeviceEnumerator),
            nullptr,
            CLSCTX_ALL,
            IID_PPV_ARGS(&enumerator)
        );
        if (FAILED(hr) || !enumerator) {
            failInit();
            goto cleanup;
        }

        ComPtr<IMMDevice> device;
        if (!resolveTargetDevice(enumerator.Get(), deviceId.c_str(), device)) {
            failInit();
            goto cleanup;
        }

        ComPtr<IAudioClient> audioClient;
        hr = device->Activate(__uuidof(IAudioClient), CLSCTX_ALL, nullptr, reinterpret_cast<void**>(audioClient.GetAddressOf()));
        if (FAILED(hr) || !audioClient) {
            failInit();
            goto cleanup;
        }

        WAVEFORMATEX wfx{};
        wfx.wFormatTag = WAVE_FORMAT_PCM;
        wfx.nChannels = static_cast<WORD>(stream->channels);
        wfx.nSamplesPerSec = static_cast<DWORD>(stream->sampleRate);
        wfx.wBitsPerSample = 16;
        wfx.nBlockAlign = static_cast<WORD>(stream->blockAlign);
        wfx.nAvgBytesPerSec = static_cast<DWORD>(stream->sampleRate * stream->blockAlign);
        wfx.cbSize = 0;

        DWORD streamFlags = AUDCLNT_STREAMFLAGS_EVENTCALLBACK |
            AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM |
            AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;

        hr = audioClient->Initialize(
            AUDCLNT_SHAREMODE_SHARED,
            streamFlags,
            kHwBufferDuration100Ns,
            0,
            &wfx,
            nullptr
        );
        if (FAILED(hr)) {
            failInit();
            goto cleanup;
        }

        UINT32 hwBufferFrames = 0;
        hr = audioClient->GetBufferSize(&hwBufferFrames);
        if (FAILED(hr) || hwBufferFrames == 0) {
            failInit();
            goto cleanup;
        }

        hAudioEvent = ::CreateEventW(nullptr, FALSE, FALSE, nullptr);
        if (!hAudioEvent) {
            failInit();
            goto cleanup;
        }
        hr = audioClient->SetEventHandle(hAudioEvent);
        if (FAILED(hr)) {
            failInit();
            goto cleanup;
        }

        ComPtr<IAudioRenderClient> renderClient;
        hr = audioClient->GetService(IID_PPV_ARGS(&renderClient));
        if (FAILED(hr) || !renderClient) {
            failInit();
            goto cleanup;
        }

        // Pre-fill initial hardware buffer with clean silence before starting the render clock.
        BYTE* initBuf = nullptr;
        hr = renderClient->GetBuffer(hwBufferFrames, &initBuf);
        if (FAILED(hr)) {
            failInit();
            goto cleanup;
        }
        std::memset(initBuf, 0, static_cast<size_t>(hwBufferFrames) * static_cast<size_t>(stream->blockAlign));
        hr = renderClient->ReleaseBuffer(hwBufferFrames, 0);
        if (FAILED(hr)) {
            failInit();
            goto cleanup;
        }
        stream->lastHwPadding.store(static_cast<int>(hwBufferFrames), std::memory_order_relaxed);

        hr = audioClient->Start();
        if (FAILED(hr)) {
            failInit();
            goto cleanup;
        }

        bool hwRunning = true;
        promised = true;
        initPromise->set_value(true);

        HANDLE waitHandles[2] = { stream->hControlEvent, hAudioEvent };
        while (!stream->stopReq.load(std::memory_order_acquire)) {
            if (stream->flushReq.load(std::memory_order_acquire)) {
                if (hwRunning) {
                    audioClient->Stop();
                    hwRunning = false;
                }
                audioClient->Reset();
                stream->clearRing();
                stream->lastHwPadding.store(0, std::memory_order_relaxed);
                bool shouldPause = stream->paused.load(std::memory_order_acquire);
                if (!shouldPause) {
                    hr = audioClient->Start();
                    if (FAILED(hr)) {
                        if (isInvalidatedHresult(hr)) {
                            stream->invalidated.store(true, std::memory_order_release);
                        }
                        {
                            std::lock_guard<std::mutex> lock(stream->flushMutex);
                            stream->flushReq.store(false, std::memory_order_release);
                        }
                        stream->flushCv.notify_all();
                        break;
                    }
                    hwRunning = true;
                }
                {
                    std::lock_guard<std::mutex> lock(stream->flushMutex);
                    stream->flushReq.store(false, std::memory_order_release);
                }
                stream->flushCv.notify_all();
                continue;
            }

            bool wantPaused = stream->paused.load(std::memory_order_acquire);
            if (wantPaused && hwRunning) {
                audioClient->Stop();
                hwRunning = false;
            } else if (!wantPaused && !hwRunning) {
                hr = audioClient->Start();
                if (FAILED(hr)) {
                    if (isInvalidatedHresult(hr)) {
                        stream->invalidated.store(true, std::memory_order_release);
                    }
                    break;
                }
                hwRunning = true;
            }

            if (!hwRunning) {
                ::WaitForSingleObject(stream->hControlEvent, INFINITE);
                continue;
            }

            DWORD waitRes = ::WaitForMultipleObjects(2, waitHandles, FALSE, 100);
            if (stream->stopReq.load(std::memory_order_acquire)) break;
            if (stream->flushReq.load(std::memory_order_acquire)) continue;
            if (stream->paused.load(std::memory_order_acquire)) continue;
            if (waitRes == WAIT_FAILED) {
                stream->invalidated.store(true, std::memory_order_release);
                break;
            }

            UINT32 padding = 0;
            hr = audioClient->GetCurrentPadding(&padding);
            if (FAILED(hr)) {
                if (isInvalidatedHresult(hr)) {
                    stream->invalidated.store(true, std::memory_order_release);
                }
                break;
            }
            if (padding >= hwBufferFrames) {
                stream->lastHwPadding.store(static_cast<int>(padding), std::memory_order_relaxed);
                continue;
            }

            UINT32 framesToWrite = hwBufferFrames - padding;
            BYTE* hwData = nullptr;
            hr = renderClient->GetBuffer(framesToWrite, &hwData);
            if (hr == AUDCLNT_E_BUFFER_TOO_LARGE) {
                continue;
            }
            if (FAILED(hr) || !hwData) {
                if (isInvalidatedHresult(hr)) {
                    stream->invalidated.store(true, std::memory_order_release);
                }
                break;
            }

            size_t neededBytes = static_cast<size_t>(framesToWrite) * static_cast<size_t>(stream->blockAlign);
            size_t copied = stream->readFromRing(hwData, neededBytes);
            if (copied < neededBytes) {
                std::memset(hwData + copied, 0, neededBytes - copied);
            }

            hr = renderClient->ReleaseBuffer(framesToWrite, 0);
            if (FAILED(hr)) {
                if (isInvalidatedHresult(hr)) {
                    stream->invalidated.store(true, std::memory_order_release);
                }
                break;
            }
            stream->framesPlayed.fetch_add(static_cast<int64_t>(framesToWrite), std::memory_order_relaxed);
            stream->lastHwPadding.store(static_cast<int>(padding + framesToWrite), std::memory_order_relaxed);
        }

        if (hwRunning) {
            audioClient->Stop();
        }
        // Any exit before stopReq means the WASAPI stream died or was rejected
        // (e.g. after long idle/pause/sleep). Always mark invalidated so PlaybackEngine
        // reopens a clean stream on the next pass instead of silently advancing the timer.
        if (!stream->stopReq.load(std::memory_order_acquire)) {
            stream->invalidated.store(true, std::memory_order_release);
        }
        // Wake any caller waiting on flush before exiting.
        if (stream->flushReq.load(std::memory_order_acquire)) {
            std::lock_guard<std::mutex> lock(stream->flushMutex);
            stream->flushReq.store(false, std::memory_order_release);
            stream->flushCv.notify_all();
        }
    } catch (...) {
        failInit();
    }

cleanup:
    if (hAudioEvent) ::CloseHandle(hAudioEvent);
    if (mmTimerOn) ::timeEndPeriod(1);
    if (mmcssHandle) ::AvRevertMmThreadCharacteristics(mmcssHandle);
    if (comInit) ::CoUninitialize();
}

}  // namespace

extern "C" {

__declspec(dllexport) int __stdcall lucense_wasapi_init() {
    try {
        disableEcoQos();
        return runOnMtaThread([]() -> int {
            ComPtr<IMMDeviceEnumerator> enumerator;
            HRESULT hr = ::CoCreateInstance(
                __uuidof(MMDeviceEnumerator),
                nullptr,
                CLSCTX_ALL,
                IID_PPV_ARGS(&enumerator)
            );
            return (SUCCEEDED(hr) && enumerator) ? 1 : -1;
        });
    } catch (...) {
        return -99;
    }
}

__declspec(dllexport) int __stdcall lucense_wasapi_list_devices(wchar_t* buf, int bufChars) {
    if (!buf || bufChars <= 1) return -1;
    try {
        return runOnMtaThread([buf, bufChars]() -> int {
            ComPtr<IMMDeviceEnumerator> enumerator;
            HRESULT hr = ::CoCreateInstance(
                __uuidof(MMDeviceEnumerator),
                nullptr,
                CLSCTX_ALL,
                IID_PPV_ARGS(&enumerator)
            );
            if (FAILED(hr) || !enumerator) return -1;

            ComPtr<IMMDeviceCollection> collection;
            hr = enumerator->EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE, &collection);
            if (FAILED(hr) || !collection) return -2;

            UINT count = 0;
            if (FAILED(collection->GetCount(&count))) return -3;

            std::wstring out;
            for (UINT i = 0; i < count; ++i) {
                ComPtr<IMMDevice> device;
                if (FAILED(collection->Item(i, &device)) || !device) continue;

                LPWSTR rawId = nullptr;
                if (FAILED(device->GetId(&rawId)) || !rawId) continue;
                std::wstring id(rawId);
                ::CoTaskMemFree(rawId);

                std::wstring name = readFriendlyName(device.Get());
                if (name.empty()) continue;

                // Strip control chars so id\tname\n framing stays unambiguous.
                std::replace(id.begin(), id.end(), L'\t', L' ');
                std::replace(id.begin(), id.end(), L'\n', L' ');
                std::replace(name.begin(), name.end(), L'\t', L' ');
                std::replace(name.begin(), name.end(), L'\n', L' ');

                out.append(id);
                out.push_back(L'\t');
                out.append(name);
                out.push_back(L'\n');
            }

            int copyChars = static_cast<int>(std::min<size_t>(out.size(), static_cast<size_t>(bufChars - 1)));
            if (copyChars > 0) {
                std::wmemcpy(buf, out.data(), static_cast<size_t>(copyChars));
            }
            buf[copyChars] = L'\0';
            return copyChars;
        });
    } catch (...) {
        buf[0] = L'\0';
        return -99;
    }
}

__declspec(dllexport) int __stdcall lucense_wasapi_default_rate() {
    try {
        return runOnMtaThread([]() -> int {
            ComPtr<IMMDeviceEnumerator> enumerator;
            if (FAILED(::CoCreateInstance(
                    __uuidof(MMDeviceEnumerator),
                    nullptr,
                    CLSCTX_ALL,
                    IID_PPV_ARGS(&enumerator)
                )) || !enumerator) {
                return 0;
            }
            ComPtr<IMMDevice> device;
            if (FAILED(enumerator->GetDefaultAudioEndpoint(eRender, eConsole, &device)) || !device) {
                return 0;
            }
            ComPtr<IAudioClient> client;
            if (FAILED(device->Activate(__uuidof(IAudioClient), CLSCTX_ALL, nullptr, reinterpret_cast<void**>(client.GetAddressOf()))) || !client) {
                return 0;
            }
            WAVEFORMATEX* mixFmt = nullptr;
            if (FAILED(client->GetMixFormat(&mixFmt)) || !mixFmt) {
                return 0;
            }
            int rate = static_cast<int>(mixFmt->nSamplesPerSec);
            ::CoTaskMemFree(mixFmt);
            return rate;
        });
    } catch (...) {
        return 0;
    }
}

__declspec(dllexport) int64_t __stdcall lucense_wasapi_open(
    const wchar_t* deviceId,
    int sampleRate,
    int channels,
    int bufferMs
) {
    if (sampleRate <= 0 || channels <= 0) return 0;
    try {
        auto stream = std::make_unique<WasapiStream>();
        stream->sampleRate = sampleRate;
        stream->channels = channels;
        stream->blockAlign = channels * 2;
        int clampedMs = std::max(100, std::min(1000, bufferMs));
        int frames = (sampleRate * clampedMs) / 1000;
        stream->ringCapBytes = std::max(stream->blockAlign * 1024, frames * stream->blockAlign);
        stream->ring.resize(static_cast<size_t>(stream->ringCapBytes), 0);
        stream->hControlEvent = ::CreateEventW(nullptr, FALSE, FALSE, nullptr);
        if (!stream->hControlEvent) return 0;

        std::wstring devStr = deviceId ? deviceId : L"";
        std::promise<bool> initPromise;
        auto initFuture = initPromise.get_future();
        stream->worker = std::thread(renderWorkerMain, stream.get(), std::move(devStr), &initPromise);

        if (!initFuture.get()) {
            stream->stopReq.store(true, std::memory_order_release);
            stream->signalControl();
            if (stream->worker.joinable()) stream->worker.join();
            return 0;
        }
        return reinterpret_cast<int64_t>(stream.release());
    } catch (...) {
        return 0;
    }
}

__declspec(dllexport) int __stdcall lucense_wasapi_write(int64_t handle, const uint8_t* data, int length) {
    if (handle == 0 || !data || length <= 0) return handle == 0 ? -1 : 0;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    if (stream->stopReq.load(std::memory_order_acquire) || stream->invalidated.load(std::memory_order_acquire)) {
        return -1;
    }
    return static_cast<int>(stream->writeToRing(data, static_cast<size_t>(length)));
}

__declspec(dllexport) int __stdcall lucense_wasapi_available(int64_t handle) {
    if (handle == 0) return -1;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    if (stream->stopReq.load(std::memory_order_acquire) || stream->invalidated.load(std::memory_order_acquire)) {
        return -1;
    }
    return stream->freeBytes();
}

__declspec(dllexport) int __stdcall lucense_wasapi_buffer_size(int64_t handle) {
    if (handle == 0) return 0;
    return reinterpret_cast<WasapiStream*>(handle)->ringCapBytes;
}

__declspec(dllexport) int64_t __stdcall lucense_wasapi_frame_position(int64_t handle) {
    if (handle == 0) return 0;
    return reinterpret_cast<WasapiStream*>(handle)->framesPlayed.load(std::memory_order_relaxed);
}

__declspec(dllexport) int __stdcall lucense_wasapi_queued_frames(int64_t handle) {
    if (handle == 0) return 0;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    int ringFrames = stream->bufferedBytes() / std::max(1, stream->blockAlign);
    int hwFrames = stream->lastHwPadding.load(std::memory_order_relaxed);
    return ringFrames + hwFrames;
}

__declspec(dllexport) int __stdcall lucense_wasapi_is_invalidated(int64_t handle) {
    if (handle == 0) return 1;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    return (stream->invalidated.load(std::memory_order_acquire) || stream->stopReq.load(std::memory_order_acquire)) ? 1 : 0;
}

__declspec(dllexport) void __stdcall lucense_wasapi_pause(int64_t handle) {
    if (handle == 0) return;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    stream->paused.store(true, std::memory_order_release);
    stream->signalControl();
}

__declspec(dllexport) void __stdcall lucense_wasapi_resume(int64_t handle) {
    if (handle == 0) return;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    stream->paused.store(false, std::memory_order_release);
    stream->signalControl();
}

__declspec(dllexport) void __stdcall lucense_wasapi_flush(int64_t handle) {
    if (handle == 0) return;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    if (stream->stopReq.load(std::memory_order_acquire) || stream->invalidated.load(std::memory_order_acquire)) {
        stream->clearRing();
        return;
    }
    {
        std::lock_guard<std::mutex> lock(stream->flushMutex);
        stream->flushReq.store(true, std::memory_order_release);
    }
    stream->signalControl();
    std::unique_lock<std::mutex> lock(stream->flushMutex);
    stream->flushCv.wait_for(lock, std::chrono::milliseconds(100), [stream] {
        return !stream->flushReq.load(std::memory_order_acquire) ||
            stream->stopReq.load(std::memory_order_acquire) ||
            stream->invalidated.load(std::memory_order_acquire);
    });
}

__declspec(dllexport) void __stdcall lucense_wasapi_drain(int64_t handle) {
    if (handle == 0) return;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(1500);
    while (std::chrono::steady_clock::now() < deadline) {
        if (stream->stopReq.load(std::memory_order_acquire) ||
            stream->invalidated.load(std::memory_order_acquire) ||
            stream->paused.load(std::memory_order_acquire)) {
            break;
        }
        int ringFrames = stream->bufferedBytes() / std::max(1, stream->blockAlign);
        int hwFrames = stream->lastHwPadding.load(std::memory_order_relaxed);
        if (ringFrames == 0 && hwFrames <= stream->sampleRate / 100) break;
        ::Sleep(10);
    }
}

__declspec(dllexport) void __stdcall lucense_wasapi_close(int64_t handle) {
    if (handle == 0) return;
    auto* stream = reinterpret_cast<WasapiStream*>(handle);
    stream->stopReq.store(true, std::memory_order_release);
    stream->signalControl();
    if (stream->worker.joinable()) {
        stream->worker.join();
    }
    delete stream;
}

}  // extern "C"
