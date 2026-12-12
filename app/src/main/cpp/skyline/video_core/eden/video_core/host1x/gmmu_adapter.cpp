// SPDX-License-Identifier: GPL-2.0-or-later
// Adapter do MemoryManager do Eden pro SMMU do Skyline.
// Chama TranslateRange SEM callback (o callback roda dentro do lock do SMMU,
// e SignalExternalWrite pode reentrar em locks que conflitam). Em vez disso,
// resolvemos os spans primeiro e sinalizamos o BufferManager depois, fora do lock.
#include "host1x.h"
#include "video_core/memory_manager.h"

#include <cstring>
#include <soc/smmu.h>
#include <soc/host1x/classes/nvdec.h>
#include <gpu.h>

namespace Tegra {

namespace {
    constexpr u64 kMaxAddr = 1ull << 32;
    constexpr u64 kMaxSize = 1ull << 22;

    inline void SignalAccess(const skyline::span<u8>& block, bool isWrite) {
        if (auto* gpu = skyline::soc::host1x::GetGlobalGpu())
            gpu->buffer.SignalExternalAccess(block, isWrite);
    }
}

void MemoryManager::ReadBlock(u64 addr, void* dst, std::size_t size) const {
    if (addr >= kMaxAddr || size >= kMaxSize || (addr + size) > kMaxAddr) return;
    auto* smmu = skyline::soc::host1x::GetGlobalSmmu();
    if (!smmu) return;

    // Resolve sem callback (callback rodaria com o lock do SMMU segurado).
    auto ranges = smmu->TranslateRange(static_cast<u32>(addr), static_cast<u32>(size));

    std::size_t total = 0;
    for (const auto& r : ranges) total += r.size();
    if (total < size) return;

    // Sinaliza fora do lock do SMMU
    for (const auto& r : ranges) SignalAccess(r, false);

    std::size_t written = 0;
    for (const auto& r : ranges) {
        if (written >= size) break;
        const std::size_t n = std::min<std::size_t>(r.size(), size - written);
        std::memcpy(static_cast<u8*>(dst) + written, r.data(), n);
        written += n;
    }
}

void MemoryManager::WriteBlock(u64 addr, const void* src, std::size_t size) const {
    if (addr >= kMaxAddr || size >= kMaxSize || (addr + size) > kMaxAddr) return;
    auto* smmu = skyline::soc::host1x::GetGlobalSmmu();
    if (!smmu) return;

    auto ranges = smmu->TranslateRange(static_cast<u32>(addr), static_cast<u32>(size));

    std::size_t total = 0;
    for (const auto& r : ranges) total += r.size();
    if (total < size) return;

    // ANTES de escrever: se a GPU tinha escrito, sincroniza backing→mirror;
    // depois marca CpuDirty pra que o próximo uso da GPU faça SynchronizeHost.
    for (const auto& r : ranges) SignalAccess(r, true);

    std::size_t written = 0;
    for (const auto& r : ranges) {
        if (written >= size) break;
        const std::size_t n = std::min<std::size_t>(r.size(), size - written);
        std::memcpy(r.data(), static_cast<const u8*>(src) + written, n);
        written += n;
    }
}

namespace Host1x {
Host1x& GetGlobalHost1x() {
    static Host1x instance;
    return instance;
}
} // namespace Host1x

} // namespace Tegra
