// SPDX-License-Identifier: MPL-2.0

#include <algorithm>
#include <cstring>
#include "bktr_backing.h"

namespace skyline::vfs {
    constexpr size_t NodeSize{0x4000}; //!< The size of every node of a bucket tree
    constexpr size_t NodeHeaderSize{0x10}; //!< The size of the header at the start of every node: {s32 index, s32 count, s64 end offset}
    constexpr size_t RelocationEntrySize{0x14}; //!< {u64 virtual offset, u64 physical offset, s32 storage index}
    constexpr size_t SubsectionEntrySize{0x10}; //!< {u64 offset, s32 reserved, s32 generation}
    constexpr size_t CtrBlockSize{0x10};

    void BktrBacking::ReadTable(Backing &storage, const TableInfo &info, size_t entrySize, std::vector<u8> &entries, u64 &endOffset) {
        entries.clear();
        endOffset = 0;

        if (info.entryCount <= 0)
            return;

        size_t entriesPerSet{(NodeSize - NodeHeaderSize) / entrySize};
        size_t setCount{(static_cast<size_t>(info.entryCount) + entriesPerSet - 1) / entriesPerSet};
        size_t offsetsPerNode{(NodeSize - NodeHeaderSize) / sizeof(u64)};
        size_t l2NodeCount{setCount <= offsetsPerNode ? 0 : (setCount + offsetsPerNode - 1) / offsetsPerNode};
        size_t nodeStorageSize{(1 + l2NodeCount) * NodeSize}; //!< The L1 node and the L2 nodes come first and are only used to speed up searches
        size_t entryStorageSize{setCount * NodeSize}; //!< The entry sets come after them

        if (info.size < nodeStorageSize + entryStorageSize)
            throw exception("BKTR table is too small: 0x{:X} < 0x{:X}", info.size, nodeStorageSize + entryStorageSize);

        // The entry sets are right after the nodes, but also try the end of the table in case it is laid out differently
        std::array<u64, 2> candidates{info.offset + nodeStorageSize, info.offset + info.size - entryStorageSize};
        std::vector<u8> node(NodeSize);

        for (u64 start : candidates) {
            entries.clear();
            bool valid{true};

            for (size_t set{}; set < setCount; set++) {
                u64 nodeOffset{start + set * NodeSize};
                if (nodeOffset + NodeSize > storage.size || storage.ReadUnchecked(node, nodeOffset) != NodeSize) {
                    valid = false;
                    break;
                }

                i32 count;
                i64 end;
                std::memcpy(&count, node.data() + 4, sizeof(count));
                std::memcpy(&end, node.data() + 8, sizeof(end));

                if (count < 0 || static_cast<size_t>(count) > entriesPerSet) {
                    valid = false;
                    break;
                }

                entries.insert(entries.end(), node.begin() + NodeHeaderSize, node.begin() + NodeHeaderSize + static_cast<size_t>(count) * entrySize);
                endOffset = static_cast<u64>(end);
            }

            if (valid && entries.size() == static_cast<size_t>(info.entryCount) * entrySize)
                return;
        }

        throw exception("Failed to read a BKTR table (entries: {}, size: 0x{:X})", info.entryCount, info.size);
    }

    BktrBacking::BktrBacking(std::shared_ptr<Backing> baseSection, std::shared_ptr<Backing> rawSection, const std::shared_ptr<Backing> &tableSection, bool encrypted, crypto::KeyStore::Key128 key, u32 secureValue, size_t sectionOffset, const TableInfo &relocation, const TableInfo &subsection)
        : Backing({true, false, false}, 0),
          baseSection(std::move(baseSection)),
          rawSection(std::move(rawSection)),
          encrypted(encrypted),
          cipher(key, MBEDTLS_CIPHER_AES_128_CTR),
          secureValue(secureValue),
          sectionOffset(sectionOffset) {
        std::vector<u8> bytes;
        u64 end;

        ReadTable(*tableSection, relocation, RelocationEntrySize, bytes, end);
        relocations.reserve(bytes.size() / RelocationEntrySize);
        for (size_t i{}; i + RelocationEntrySize <= bytes.size(); i += RelocationEntrySize) {
            RelocationEntry entry;
            std::memcpy(&entry.virtualOffset, bytes.data() + i, sizeof(u64));
            std::memcpy(&entry.physicalOffset, bytes.data() + i + 8, sizeof(u64));
            std::memcpy(&entry.storageIndex, bytes.data() + i + 16, sizeof(i32));
            relocations.push_back(entry);
        }

        if (relocations.empty() || relocations.front().virtualOffset != 0)
            throw exception("Invalid BKTR relocation table");
        for (size_t i{1}; i < relocations.size(); i++)
            if (relocations[i].virtualOffset < relocations[i - 1].virtualOffset)
                throw exception("Unsorted BKTR relocation table");

        size = std::max<u64>(end, relocations.back().virtualOffset);

        ReadTable(*tableSection, subsection, SubsectionEntrySize, bytes, subsectionsEnd);
        subsections.reserve(bytes.size() / SubsectionEntrySize);
        for (size_t i{}; i + SubsectionEntrySize <= bytes.size(); i += SubsectionEntrySize) {
            SubsectionEntry entry;
            std::memcpy(&entry.offset, bytes.data() + i, sizeof(u64));
            std::memcpy(&entry.generation, bytes.data() + i + 12, sizeof(u32));
            subsections.push_back(entry);
        }

        for (size_t i{1}; i < subsections.size(); i++)
            if (subsections[i].offset < subsections[i - 1].offset)
                throw exception("Unsorted BKTR subsection table");

        LOGI("BKTR: {} relocation entries, {} subsection entries, patched section size: 0x{:X}", relocations.size(), subsections.size(), size);
    }

    bool BktrBacking::ReadPatchRange(span<u8> output, size_t offset, u32 generation) {
        if (!encrypted)
            return rawSection->ReadUnchecked(output, offset) == output.size();

        // The cipher works on whole 16 byte blocks so read from the start of the block that contains the first byte
        size_t lead{offset % CtrBlockSize};
        size_t alignedOffset{offset - lead};
        size_t alignedSize{util::AlignUp(lead + output.size(), CtrBlockSize)};

        if (alignedOffset >= rawSection->size)
            return false;

        std::vector<u8> buffer(alignedSize);
        size_t toRead{std::min(alignedSize, static_cast<size_t>(rawSection->size) - alignedOffset)};
        if (rawSection->ReadUnchecked(span<u8>(buffer.data(), toRead), alignedOffset) != toRead)
            return false;

        // The counter is: secure value (4 bytes), generation (4 bytes), both big endian, followed by the block index in the NCA (8 bytes) big endian
        std::array<u8, 0x10> ctr{};
        u32 secureValueBe{util::SwapEndianness(secureValue)};
        u32 generationBe{util::SwapEndianness(generation)};
        u64 blockBe{util::SwapEndianness(static_cast<u64>((sectionOffset + alignedOffset) >> 4))};
        std::memcpy(ctr.data(), &secureValueBe, sizeof(u32));
        std::memcpy(ctr.data() + 4, &generationBe, sizeof(u32));
        std::memcpy(ctr.data() + 8, &blockBe, sizeof(u64));

        {
            std::scoped_lock guard{mutex};
            cipher.SetIV(ctr);
            cipher.Decrypt(span<u8>(buffer.data(), buffer.size()));
        }

        std::memcpy(output.data(), buffer.data() + lead, output.size());
        return true;
    }

    size_t BktrBacking::ReadPatch(span<u8> output, size_t offset) {
        size_t total{};
        while (total < output.size()) {
            u64 current{offset + total};

            // The entry that contains this offset is the last one that starts at or before it
            auto next{std::upper_bound(subsections.begin(), subsections.end(), current, [](u64 value, const SubsectionEntry &entry) { return value < entry.offset; })};
            u32 generation{next != subsections.begin() ? (next - 1)->generation : 0};
            u64 rangeEnd{next != subsections.end() ? next->offset : subsectionsEnd};

            size_t remaining{output.size() - total};
            size_t chunk{(rangeEnd > current) ? static_cast<size_t>(std::min<u64>(remaining, rangeEnd - current)) : remaining}; // Ignore bogus ranges instead of looping forever

            if (!ReadPatchRange(output.subspan(total, chunk), current, generation))
                return total;
            total += chunk;
        }
        return total;
    }

    size_t BktrBacking::ReadImpl(span<u8> output, size_t offset) {
        size_t total{};
        while (total < output.size()) {
            u64 virtualOffset{offset + total};
            if (virtualOffset >= size)
                break;

            auto next{std::upper_bound(relocations.begin(), relocations.end(), virtualOffset, [](u64 value, const RelocationEntry &entry) { return value < entry.virtualOffset; })};
            if (next == relocations.begin())
                break;
            const auto &entry{*(next - 1)};
            u64 entryEnd{next != relocations.end() ? next->virtualOffset : size};

            size_t chunk{static_cast<size_t>(std::min<u64>(output.size() - total, std::max<u64>(entryEnd, virtualOffset + 1) - virtualOffset))};
            u64 physicalOffset{entry.physicalOffset + (virtualOffset - entry.virtualOffset)};
            auto slice{output.subspan(total, chunk)};

            size_t read{};
            if (entry.storageIndex == 0) {
                if (physicalOffset < baseSection->size) {
                    size_t available{std::min<size_t>(chunk, baseSection->size - physicalOffset)};
                    read = baseSection->ReadUnchecked(slice.subspan(0, available), physicalOffset);
                    if (read == available && available < chunk) {
                        std::memset(slice.data() + available, 0, chunk - available); // The base game doesn't have this data, so make it zero instead of failing
                        read = chunk;
                    }
                }
            } else {
                read = ReadPatch(slice, physicalOffset);
            }

            if (read != chunk) {
                LOGE("BKTR read failed at 0x{:X} (storage: {}, physical: 0x{:X}, size: 0x{:X})", virtualOffset, entry.storageIndex, physicalOffset, chunk);
                return total + read;
            }
            total += chunk;
        }
        return total;
    }
}
