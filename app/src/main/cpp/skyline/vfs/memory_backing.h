// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#pragma once

#include <vector>
#include "backing.h"

namespace skyline::vfs {
    /**
     * @brief The MemoryBacking class provides a Backing implementation backed by an in-memory buffer
     * @note This is used by the RomFS builder to expose generated metadata (headers, hash tables, entry tables) as a Backing
     */
    class MemoryBacking : public Backing {
      private:
        std::vector<u8> data;

      protected:
        size_t ReadImpl(span<u8> output, size_t offset) override;

      public:
        /**
         * @param pData The buffer to back this object with, ownership is taken
         */
        explicit MemoryBacking(std::vector<u8> pData);
    };
}
