// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#pragma once

#include <utility>
#include <vector>
#include "backing.h"

namespace skyline::vfs {
    /**
     * @brief A Backing that stitches together multiple fragments at specified offsets into a single virtual file image
     * @note Used by the RomFS builder to compose a rebuilt RomFS out of in-memory generated metadata
     *       (header, hash tables, entry tables) and file data taken either from mods or from the base RomFS
     */
    class RomFsBacking : public Backing {
      private:
        struct Segment {
            u64 offset; //!< The offset of this segment within the virtual image
            std::shared_ptr<Backing> backing; //!< The fragment that supplies bytes [offset, offset + backing->size)
        };

        std::vector<Segment> segments; //!< Segments sorted by offset, must cover [0, size) without gaps

      protected:
        size_t ReadImpl(span<u8> output, size_t offset) override;

      public:
        /**
         * @param pSegments A list of (offset, backing) pairs. Order does not matter, but they must cover [0, pTotalSize) without gaps
         * @param pTotalSize The total size of the virtual image (in bytes)
         */
        RomFsBacking(std::vector<std::pair<u64, std::shared_ptr<Backing>>> pSegments, u64 pTotalSize);
    };
}
