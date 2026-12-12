// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <cstring>
#include <algorithm>
#include "memory_backing.h"

namespace skyline::vfs {
    MemoryBacking::MemoryBacking(std::vector<u8> pData) : Backing({true, false, false}, pData.size()), data(std::move(pData)) {}

    size_t MemoryBacking::ReadImpl(span<u8> output, size_t offset) {
        if (offset >= data.size())
            return 0;

        auto available{data.size() - offset};
        auto toRead{std::min(output.size(), available)};

        std::memcpy(output.data(), data.data() + offset, toRead);

        return toRead;
    }
}
