// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <algorithm>
#include <cstring>
#include "romfs_backing.h"

namespace skyline::vfs {
    RomFsBacking::RomFsBacking(std::vector<std::pair<u64, std::shared_ptr<Backing>>> pSegments, u64 pTotalSize)
        : Backing({true, false, false}, static_cast<size_t>(pTotalSize)) {
        segments.reserve(pSegments.size());
        for (auto &[offset, backing] : pSegments)
            segments.push_back(Segment{offset, std::move(backing)});

        std::sort(segments.begin(), segments.end(),
                  [](const Segment &a, const Segment &b) { return a.offset < b.offset; });
    }

    size_t RomFsBacking::ReadImpl(span<u8> output, size_t offset) {
        if (segments.empty() || offset >= size || output.empty())
            return 0;

        size_t totalRead{};
        size_t remaining{output.size()};
        u64 currentOffset{offset};

        while (remaining > 0 && currentOffset < size) {
            // Find the first segment whose offset is strictly greater than currentOffset
            auto it{std::upper_bound(segments.begin(), segments.end(), currentOffset,
                [](u64 val, const Segment &seg) { return val < seg.offset; })};

            // Is currentOffset covered by the previous segment?
            bool covered{false};
            if (it != segments.begin()) {
                auto prev{std::prev(it)};
                auto segOffset{currentOffset - prev->offset};
                if (segOffset < prev->backing->size) {
                    auto segRemaining{prev->backing->size - segOffset};
                    auto toRead{std::min<u64>(remaining, segRemaining)};
                    prev->backing->ReadUnchecked(output.subspan(totalRead, toRead), segOffset);
                    totalRead += toRead;
                    remaining -= toRead;
                    currentOffset += toRead;
                    covered = true;
                }
            }

            if (covered)
                continue;

            // Not covered — we're in a gap, zero-fill until the next segment (or end of image)
            u64 gapEnd{size};
            if (it != segments.end())
                gapEnd = it->offset;

            auto gap{std::min<u64>(remaining, gapEnd - currentOffset)};
            std::memset(output.data() + totalRead, 0, gap);
            totalRead += gap;
            remaining -= gap;
            currentOffset += gap;
        }

        return totalRead;
    }
}
