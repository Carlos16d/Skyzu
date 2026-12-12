// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <array>
#include <cstdint>
#include <cstddef>

using u8  = std::uint8_t;
using u16 = std::uint16_t;
using u32 = std::uint32_t;
using u64 = std::uint64_t;
using s8  = std::int8_t;
using s16 = std::int16_t;
using s32 = std::int32_t;
using s64 = std::int64_t;
using f32 = float;
using f64 = double;

namespace Tegra {
    using u8  = ::u8;
    using u16 = ::u16;
    using u32 = ::u32;
    using u64 = ::u64;
    using s8  = ::s8;
    using s16 = ::s16;
    using s32 = ::s32;
    using s64 = ::s64;
    using f32 = ::f32;
    using f64 = ::f64;
}

// ─── Tipos Yuzu/Eden que faltavam (adicionado no port) ───

using VAddr    = u64;
using PAddr    = u64;
using DAddr    = u64;
using GPUVAddr = u64;

// u128: mesmo tipo usado pelo shader_compiler (typedef identico nao conflita). O Eden real usa std::array<u64,2>,
// mas os codecs nao usam u128, so a declaracao de WriteExclusive128 em core/memory.h.
using u128 = __uint128_t;