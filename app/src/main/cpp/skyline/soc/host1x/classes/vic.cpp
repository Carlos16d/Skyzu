// SPDX-License-Identifier: GPL-3.0-or-later
#include "vic.h"
#include <video_core/host1x/vic.h>
#include <video_core/host1x/host1x.h>

namespace skyline::soc::host1x {

    VicClass::VicClass(std::function<void()> opDoneCallback)
        : opDoneCallback(std::move(opDoneCallback)) {}

    VicClass::~VicClass() = default;

    void VicClass::CallMethod(u32 method, u32 argument) {
        static std::unique_ptr<Tegra::Host1x::Vic> s_eden_vic;
        static std::once_flag s_once;

        std::call_once(s_once, [&]() {
            auto& host = Tegra::Host1x::GetGlobalHost1x();
            s_eden_vic = std::make_unique<Tegra::Host1x::Vic>(host, 0, 0);
        });

        s_eden_vic->ProcessMethod(method, argument);

        if (method == 0xC0 && opDoneCallback) opDoneCallback();
    }

} // namespace skyline::soc::host1x
