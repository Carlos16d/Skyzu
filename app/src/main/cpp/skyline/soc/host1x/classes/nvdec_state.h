// SPDX-License-Identifier: MPL-2.0
#pragma once

#include <cstdint>
#include <cstddef>
#include <array>

namespace skyline::soc::host1x {

    enum class NvDecCodec : uint32_t {
        Unknown = 0, H264 = 3, VP8 = 5, H265 = 7, VP9 = 9,
    };

    struct NvDecState {
        uint32_t applicationId{0};   // 0x0080 (codec_id)
        uint32_t codecHint{0};       // 0x0100

        // Offsets NVDEC (todos precisam << 8 ao usar)
        uint32_t picture_info_offset{0};      // 0x0101
        uint32_t frame_bitstream_offset{0};   // 0x0102
        uint32_t frame_stats_offset{0};       // 0x0109

        std::array<uint32_t, 4> surface_luma_offsets{0, 0, 0, 0};    // 0x010C..0x010F
        std::array<uint32_t, 4> surface_chroma_offsets{0, 0, 0, 0};  // 0x011D..0x0120

        uint32_t vp9_prob_tab_offset{0};      // 0x0170
        uint32_t vp9_ctx_counter_offset{0};   // 0x0171
        uint32_t vp9_segment_read_offset{0};  // 0x0172
        uint32_t vp9_segment_write_offset{0}; // 0x0173
        uint32_t vp9_col_mvwrite_offset{0};   // 0x0175
        uint32_t vp9_col_mvread_offset{0};    // 0x0176

        uint32_t execFlags{0};       // 0x00C0
        uint64_t frameCount{0};
    };

} // namespace skyline::soc::host1x