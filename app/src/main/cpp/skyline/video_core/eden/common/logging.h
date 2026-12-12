// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <android/log.h>
#include <cstdio>
#include <string>
#include <utility>

#include <fmt/format.h>

#include "common/common_types.h"

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wformat-security"
#pragma clang diagnostic ignored "-Wformat-nonliteral"

namespace Common::Log {

enum class Class : u8 {
#define SUB(A, B) A##_##B,
#define CLS(A) A,
#include "log_classes.inc"
#undef SUB
#undef CLS
    Count,
};

template <typename... Args>
inline std::string Format(fmt::format_string<Args...> fmt_str, Args&&... args) {
    return fmt::format(fmt_str, std::forward<Args>(args)...);
}

inline void PrintMessage(Class cls, const char* level, const std::string& msg) {
    (void)cls;
    __android_log_print(ANDROID_LOG_INFO, "Eden", "[%s] %s", level, msg.c_str());
    // DIAG: tambem escreve em arquivo acessivel
    FILE* dbg_f = fopen("/storage/emulated/0/Android/data/org.stratoemu.strato/files/logs/eden.log", "a");
    if (dbg_f) { fprintf(dbg_f, "[%s] %s\n", level, msg.c_str()); fclose(dbg_f); }
}

} // namespace Common::Log

#pragma clang diagnostic pop

#define LOG_TRACE(cls, ...)    Common::Log::PrintMessage(Common::Log::Class::cls, "T", Common::Log::Format(__VA_ARGS__))
#define LOG_DEBUG(cls, ...)    Common::Log::PrintMessage(Common::Log::Class::cls, "D", Common::Log::Format(__VA_ARGS__))
#define LOG_INFO(cls, ...)     Common::Log::PrintMessage(Common::Log::Class::cls, "I", Common::Log::Format(__VA_ARGS__))
#define LOG_WARNING(cls, ...)  Common::Log::PrintMessage(Common::Log::Class::cls, "W", Common::Log::Format(__VA_ARGS__))
#define LOG_ERROR(cls, ...)    Common::Log::PrintMessage(Common::Log::Class::cls, "E", Common::Log::Format(__VA_ARGS__))
#define LOG_CRITICAL(cls, ...) Common::Log::PrintMessage(Common::Log::Class::cls, "C", Common::Log::Format(__VA_ARGS__))
