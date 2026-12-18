// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <charconv>
#include <vfs/os_filesystem.h>
#include "key_store.h"

namespace skyline::crypto {
    KeyStore::KeyStore(const std::string &rootPath) {
        vfs::OsFileSystem root(rootPath);
        if (root.FileExists("title.keys"))
            ReadPairs(root.OpenFile("title.keys"), &KeyStore::PopulateTitleKeys);
        if (root.FileExists("prod.keys"))
            ReadPairs(root.OpenFile("prod.keys"), &KeyStore::PopulateKeys);
    }

    namespace {
        /**
         * @return The text without the spaces, tabs and carriage returns around it
         */
        std::string_view Trim(std::string_view text) {
            constexpr std::string_view whitespace{" \t\r"};
            auto start{text.find_first_not_of(whitespace)};
            if (start == std::string_view::npos)
                return {};
            return text.substr(start, text.find_last_not_of(whitespace) - start + 1);
        }
    }

    void KeyStore::ReadPairs(const std::shared_ptr<vfs::Backing> &backing, ReadPairsCallback callback) {
        std::vector<char> fileContent(backing->size);
        backing->Read(span(fileContent));

        std::string_view content(fileContent.data(), fileContent.size());
        size_t lineStart{};
        while (lineStart < content.size()) {
            // The last line is read even if the file doesn't end with a new line
            size_t lineEnd{content.find('\n', lineStart)};
            if (lineEnd == std::string_view::npos)
                lineEnd = content.size();

            std::string_view line{content.substr(lineStart, lineEnd - lineStart)};
            lineStart = lineEnd + 1;

            // A line that isn't a key (a comment, an empty line) or a key that can't be read doesn't stop the other keys from being read
            auto separator{line.find('=')};
            if (separator == std::string_view::npos)
                continue;

            std::string_view key{Trim(line.substr(0, separator))};
            std::string_view value{Trim(line.substr(separator + 1))};
            try {
                (this->*callback)(key, value);
            } catch (const std::exception &e) {
                LOGW("Skipping the key '{}' that couldn't be read: {}", key, e.what());
            }
        }
    }

    void KeyStore::PopulateTitleKeys(std::string_view keyName, std::string_view value) {
        Key128 key{util::HexStringToArray<16>(keyName)};
        Key128 valueArray{util::HexStringToArray<16>(value)};
        titleKeys.emplace(key, valueArray);
    }

    void KeyStore::PopulateTitleKey(Key128 keyName, Key128 value) {
        if (!titleKeys.contains(keyName))
            titleKeys.emplace(keyName, value);
    }

    void KeyStore::PopulateKeys(std::string_view keyName, std::string_view value) {
        {
            auto it{key256Names.find(keyName)};
            if (it != key256Names.end()) {
                it->second = headerKey = util::HexStringToArray<32>(value);
                return;
            }
        }

        if (keyName.size() > 2) {
            auto it{indexedKey128Names.find(keyName.substr(0, keyName.size() - 2))};
            if (it != indexedKey128Names.end()) {
                // The key generation is the hexadecimal number at the end of the name, it can't be used to index the array before it is checked
                auto generation{keyName.substr(it->first.size())};
                size_t index{};
                auto [end, error]{std::from_chars(generation.data(), generation.data() + generation.size(), index, 16)};
                if (error != std::errc{} || end != generation.data() + generation.size())
                    return;

                if (index >= it->second.size()) {
                    LOGW("Skipping the key '{}' since it is for a key generation that isn't supported yet", keyName);
                    return;
                }

                it->second[index] = util::HexStringToArray<16>(value);
            }
        }
    }
}
