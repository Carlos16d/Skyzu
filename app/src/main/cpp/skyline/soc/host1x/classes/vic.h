// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <common.h>
#include <functional>

namespace skyline::soc::host1x {

    class VicClass {
      public:
        VicClass(std::function<void()> opDoneCallback);
        ~VicClass();
        void CallMethod(u32 method, u32 argument);

      private:
        std::function<void()> opDoneCallback;
    };

} // namespace skyline::soc::host1x