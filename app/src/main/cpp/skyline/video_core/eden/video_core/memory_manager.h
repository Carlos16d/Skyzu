// SPDX-License-Identifier: GPL-2.0-or-later
// Adapter: MemoryManager do Eden com os métodos que o GuestMemory template
// chama. GetSpan() sempre retorna nullptr → força data copy via ScratchBuffer,
// e no destrutor o GuestMemoryScoped escreve de volta com WriteBlock()
// (que roteia pelo SMMU do Skyline).
#pragma once

#include <cstddef>
#include <cstdint>

#include "common/common_types.h"
#include "common/typed_address.h"

namespace Tegra {

using GPUVAddr = Common::TypedAddress<true, u8>;
using VAddr    = Common::TypedAddress<false, u8>;

class MemoryManager {
public:
    static constexpr bool HAS_FLUSH_INVALIDATION = false;

    MemoryManager() = default;
    ~MemoryManager() = default;

    // Se retornar nullptr, o template usa m_data_copy (ScratchBuffer) e escreve
    // de volta no destrutor. Exatamente o comportamento que queremos.
    u8* GetSpan(u64 /*addr*/, std::size_t /*size*/) const { return nullptr; }

    void ReadBlock(u64 addr, void* dst, std::size_t size) const;
    void ReadBlockUnsafe(u64 addr, void* dst, std::size_t size) const {
        ReadBlock(addr, dst, size);
    }

    void WriteBlock(u64 addr, const void* src, std::size_t size) const;
    void WriteBlockUnsafe(u64 addr, const void* src, std::size_t size) const {
        WriteBlock(addr, src, size);
    }
    void WriteBlockCached(u64 addr, const void* src, std::size_t size) const {
        WriteBlock(addr, src, size);
    }

    void FlushRegion(u64 /*addr*/, std::size_t /*size*/) const {}
    void InvalidateRegion(u64 /*addr*/, std::size_t /*size*/) const {}
};

// Alias — o "device memory manager" do Eden é o mesmo SMMU aqui.
using MaxwellDeviceMemoryManager = MemoryManager;

} // namespace Tegra
