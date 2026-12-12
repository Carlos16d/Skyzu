// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <common.h>
#include <functional>
#include <memory>
#include <cstddef>
#include <span>
#include <vector>
#include <array>
#include <queue>
#include <mutex>
#include <condition_variable>
#include <thread>
#include <atomic>
#include <soc/smmu.h>

namespace skyline::service::nvdrv::core { class NvMap; }
namespace skyline::gpu { class GPU; }

namespace skyline::soc::host1x {
    void SetGlobalNvMap(service::nvdrv::core::NvMap *nvMap);
    void SetGlobalSmmu(soc::SMMU *smmu);
    soc::SMMU *GetGlobalSmmu();
    void SetGlobalGpu(skyline::gpu::GPU *gpu);
    skyline::gpu::GPU *GetGlobalGpu();

    class NvDecClass {
      private:
        std::function<void()> opDoneCallback;

        void WorkerLoop();
        void Enqueue(std::function<void()> cmd);
        void InitFFmpegOnce();
        static void HexDump(const char* label, const uint8_t* data, size_t size);

      public:
        NvDecClass(std::function<void()> opDoneCallback);
        ~NvDecClass();
        void CallMethod(u32 method, u32 argument);

        bool ReadMemory(u64 addr, void* dst, size_t size);
        bool WriteMemory(u64 addr, const void* src, size_t size);
    };
}