// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>
#include <vector>
#include <deque>
#include <unordered_map>
#include <mutex>
#include <memory>
#include <algorithm>

namespace skyline::soc::host1x {

    struct VideoFrame {
        std::vector<uint8_t> yuv;
        uint32_t width{0};
        uint32_t height{0};
        uint32_t strideY{0};
        uint32_t strideUV{0};
        int64_t  pts{0};
    };

    class SkyFrameQueue {
      public:
        struct FrameDevice {
            std::deque<std::pair<uint64_t, std::shared_ptr<VideoFrame>>> presentation_order;
            std::unordered_map<uint64_t, std::shared_ptr<VideoFrame>> decode_order;
        };

        static constexpr size_t MAX_PRESENT_QUEUE = 100;
        static constexpr size_t MAX_DECODE_MAP    = 200;

        void Open(int32_t fd) {
            std::scoped_lock l(mutex_);
            devices_.insert_or_assign(fd, FrameDevice{});
        }

        void Close(int32_t fd) {
            std::scoped_lock l(mutex_);
            devices_.erase(fd);
        }

        int32_t FindFdFromOffset(uint64_t search_offset) {
            std::scoped_lock l(mutex_);
            for (auto const& [fd, dev] : devices_) {
                for (auto const& [offset, frame] : dev.presentation_order)
                    if (offset == search_offset) return fd;
                for (auto const& [offset, frame] : dev.decode_order)
                    if (offset == search_offset) return fd;
            }
            return -1;
        }

        void PushPresentOrder(int32_t fd, uint64_t offset, std::shared_ptr<VideoFrame> frame) {
            std::scoped_lock l(mutex_);
            if (auto it = devices_.find(fd); it != devices_.end()) {
                if (it->second.presentation_order.size() >= MAX_PRESENT_QUEUE)
                    it->second.presentation_order.pop_front();
                it->second.presentation_order.emplace_back(offset, std::move(frame));
            }
        }

        void PushDecodeOrder(int32_t fd, uint64_t offset, std::shared_ptr<VideoFrame> frame) {
            std::scoped_lock l(mutex_);
            if (auto it = devices_.find(fd); it != devices_.end()) {
                it->second.decode_order.insert_or_assign(offset, std::move(frame));
                if (it->second.decode_order.size() > MAX_DECODE_MAP) {
                    auto it2 = it->second.decode_order.begin();
                    std::advance(it2, it->second.decode_order.size() - MAX_DECODE_MAP);
                    it->second.decode_order.erase(it->second.decode_order.begin(), it2);
                }
            }
        }

        // Volta ao Eden: pega o front() (ordem de chegada). Foi o que dava 90%.
        std::shared_ptr<VideoFrame> GetFrame(int32_t fd, uint64_t offset) {
            if (fd != -1) {
                std::scoped_lock l(mutex_);
                if (auto it = devices_.find(fd); it != devices_.end()) {
                    if (!it->second.presentation_order.empty())
                        return GetPresentOrderLocked(fd);
                    if (!it->second.decode_order.empty())
                        return GetDecodeOrderLocked(fd, offset);
                }
            }
            return {};
        }

        size_t Size() const {
            std::scoped_lock l(mutex_);
            size_t total = 0;
            for (auto const& [fd, dev] : devices_) {
                total += dev.presentation_order.size();
                total += dev.decode_order.size();
            }
            return total;
        }

      private:
        std::shared_ptr<VideoFrame> GetPresentOrderLocked(int32_t fd) {
            if (auto it = devices_.find(fd); it != devices_.end()) {
                if (it->second.presentation_order.empty()) return {};
                auto frame = std::move(it->second.presentation_order.front().second);
                it->second.presentation_order.pop_front();
                return frame;
            }
            return {};
        }

        std::shared_ptr<VideoFrame> GetDecodeOrderLocked(int32_t fd, uint64_t offset) {
            if (auto it = devices_.find(fd); it != devices_.end()) {
                if (auto it2 = it->second.decode_order.find(offset);
                    it2 != it->second.decode_order.end()) {
                    auto frame = std::move(it2->second);
                    it->second.decode_order.erase(it2);
                    return frame;
                }
            }
            return {};
        }

        mutable std::mutex mutex_;
        std::unordered_map<int32_t, FrameDevice> devices_;
    };

    inline SkyFrameQueue& GetGlobalFrameQueue() {
        static SkyFrameQueue q;
        return q;
    }

    static constexpr int32_t kGlobalVideoFd = 0;

} // namespace skyline::soc::host1x