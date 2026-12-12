// SPDX-License-Identifier: GPL-3.0-or-later
#include "nvdec.h"
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <mutex>
#include <thread>
#include <algorithm>
#include <array>
#include <vector>
#include <services/nvdrv/core/nvmap.h>
#include <video_core/host1x/host1x.h>
#include <video_core/host1x/nvdec.h>

namespace skyline::gpu { class GPU; }

namespace skyline::soc::host1x {

    static service::nvdrv::core::NvMap *g_globalNvMap{nullptr};
    soc::SMMU *g_globalSmmu{nullptr};
    ::skyline::gpu::GPU *g_globalGpu{nullptr};
    void SetGlobalNvMap(service::nvdrv::core::NvMap *nvMap) { g_globalNvMap = nvMap; }
    void SetGlobalSmmu(soc::SMMU *smmu)                      { g_globalSmmu = smmu; }
    soc::SMMU *GetGlobalSmmu()                               { return g_globalSmmu; }
    void SetGlobalGpu(::skyline::gpu::GPU *gpu)              { g_globalGpu = gpu; }
    ::skyline::gpu::GPU *GetGlobalGpu()                      { return g_globalGpu; }

    NvDecClass::NvDecClass(std::function<void()> opDoneCallback)
        : opDoneCallback(std::move(opDoneCallback)) {}

    NvDecClass::~NvDecClass() = default;

    void NvDecClass::Enqueue(std::function<void()> cmd) { if (cmd) cmd(); }
    void NvDecClass::WorkerLoop() {}

    bool NvDecClass::ReadMemory(u64 addr, void* dst, size_t size) {
        if (addr == 0 || size == 0 || size > 4 * 1024 * 1024) return false;
        if (addr > 0xFFFFFFFFull) return false;
        const u32 id = static_cast<u32>(addr);
        if (!g_globalSmmu) return false;
        auto ranges = g_globalSmmu->TranslateRange(id, static_cast<u32>(size));
        if (ranges.empty()) return false;
        size_t total = 0;
        for (const auto& r : ranges) total += r.size();
        if (total < size) return false;
        size_t written = 0;
        for (size_t i = 0; i < ranges.size() && written < size; i++) {
            const size_t toCopy = std::min(ranges[i].size(), size - written);
            std::memcpy(static_cast<u8*>(dst) + written, ranges[i].data(), toCopy);
            written += toCopy;
        }
        return true;
    }

    bool NvDecClass::WriteMemory(u64 addr, const void* src, size_t size) {
        if (addr == 0 || size == 0 || size > 4 * 1024 * 1024) return false;
        if (addr > 0xFFFFFFFFull) return false;
        const u32 id = static_cast<u32>(addr);
        if (!g_globalSmmu) return false;
        auto ranges = g_globalSmmu->TranslateRange(id, static_cast<u32>(size));
        if (ranges.empty()) return false;
        size_t total = 0;
        for (const auto& r : ranges) total += r.size();
        if (total < size) return false;
        size_t written = 0;
        for (size_t i = 0; i < ranges.size() && written < size; i++) {
            const size_t toCopy = std::min(ranges[i].size(), size - written);
            std::memcpy(ranges[i].data(), static_cast<const u8*>(src) + written, toCopy);
            written += toCopy;
        }
        return true;
    }

    void NvDecClass::HexDump(const char*, const uint8_t*, size_t) {}
    void NvDecClass::InitFFmpegOnce() {}

    void NvDecClass::CallMethod(u32 method, u32 argument) {
        static std::unique_ptr<Tegra::Host1x::Nvdec> s_eden_nvdec;
        static std::once_flag s_once;

        std::call_once(s_once, [&]() {
            auto& host = Tegra::Host1x::GetGlobalHost1x();
            s_eden_nvdec = std::make_unique<Tegra::Host1x::Nvdec>(host, 0, 0x28);
        });

        s_eden_nvdec->ProcessMethod(method, argument);

        // FIX: dispara o opDoneCallback do THI pra drenar a fila de syncpoints
        // (OpDone), liberando o guest APENAS depois que o decode terminou.
        // Antes o host1x_channel.cpp fazia um hack que incrementava antes.
        if (method == 0xC0 && opDoneCallback) opDoneCallback();
    }

} // namespace skyline::soc::host1x
