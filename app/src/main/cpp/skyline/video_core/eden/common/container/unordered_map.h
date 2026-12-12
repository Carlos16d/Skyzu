// SPDX-License-Identifier: GPL-2.0-or-later
// Shim: substitui boost::unordered_flat_map por std::unordered_map
#pragma once

#include <unordered_map>
#include <functional>

namespace Common {

template <class Key, class T, class Hash = std::hash<Key>, class KeyEqual = std::equal_to<Key>>
using unordered_map = std::unordered_map<Key, T, Hash, KeyEqual>;

} // namespace Common
