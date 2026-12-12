// SPDX-License-Identifier: GPL-2.0-or-later
#include "common/assert.h"
#include <cstdlib>

void AssertFailSoftImpl() {
    // Soft assert: só loga (já foi logado no ASSERT_MSG) e continua
}

[[noreturn]] void AssertFatalImpl() {
    std::abort();
}
