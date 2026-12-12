// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <algorithm>
#include <cstring>
#include <span>
#include <string_view>

#include <common/utils.h>

#include "memory_backing.h"
#include "romfs_builder.h"
#include "rom_filesystem.h"

namespace skyline::vfs {
    namespace {
        using RomFsHeader = RomFileSystem::RomFsHeader;
        using RomFsDirectoryEntry = RomFileSystem::RomFsDirectoryEntry;
        using RomFsFileEntry = RomFileSystem::RomFsFileEntry;

        constexpr u32 RomFsEntryEmpty{0xFFFFFFFF};
        constexpr u32 RomFsFilePartitionOfs{0x200};
        constexpr u64 RomFsMaxPath{0x301};

        u32 RomFsCalcPathHash(u32 parent, std::string_view path, u32 start, size_t pathLen) {
            u32 hash{parent ^ 123456789};
            for (u32 i{}; i < pathLen; i++) {
                hash = (hash >> 5) | (hash << 27);
                hash ^= static_cast<u8>(path[start + i]);
            }
            return hash;
        }

        u64 RomFsGetHashTableCount(u64 numEntries) {
            if (numEntries < 3)
                return 3;

            if (numEntries < 19)
                return numEntries | 1;

            u64 count{numEntries};
            while (count % 2 == 0 || count % 3 == 0 || count % 5 == 0 || count % 7 == 0 ||
                   count % 11 == 0 || count % 13 == 0 || count % 17 == 0)
                count++;
            return count;
        }
    }

    void RomFSBuildContext::VisitDirectory(const std::string &basePath, const std::string &extPath,
                                           std::shared_ptr<DirectoryContext> parent) {
        auto baseDir{base->OpenDirectory(basePath)};
        if (!baseDir)
            return;

        auto entries{baseDir->Read()};

        for (const auto &entry : entries) {
            auto childBasePath{basePath.empty() ? entry.name : basePath + "/" + entry.name};
            auto childExtPath{extPath.empty() ? entry.name : extPath + "/" + entry.name};
            auto romfsChildPath{parent->path + "/" + entry.name};

            // .stub means "remove this file/dir entirely from the output"
            if (ext && ext->FileExists(childExtPath + ".stub"))
                continue;

            if (entry.type == Directory::EntryType::File) {
                auto child{std::make_shared<FileContext>()};
                child->path = romfsChildPath;
                child->curPathOfs = static_cast<u32>(romfsChildPath.size() - entry.name.size());
                child->pathLen = static_cast<u32>(romfsChildPath.size());

                if (child->pathLen >= RomFsMaxPath)
                    throw exception("RomFS path too long: {}", romfsChildPath);

                // Override wins if present
                if (ext && ext->FileExists(childExtPath))
                    child->source = ext->OpenFile(childExtPath);
                else
                    child->source = base->OpenFile(childBasePath);

                child->size = child->source->size;
                AddFile(parent, std::move(child));
            } else {
                auto child{std::make_shared<DirectoryContext>()};
                child->path = romfsChildPath;
                child->curPathOfs = static_cast<u32>(romfsChildPath.size() - entry.name.size());
                child->pathLen = static_cast<u32>(romfsChildPath.size());

                if (child->pathLen >= RomFsMaxPath)
                    throw exception("RomFS path too long: {}", romfsChildPath);

                if (!AddDirectory(parent, child))
                    continue;

                VisitDirectory(childBasePath, childExtPath, child);
            }
        }
    }

    bool RomFSBuildContext::AddDirectory(std::shared_ptr<DirectoryContext> parentDir,
                                         std::shared_ptr<DirectoryContext> dir) {
        numDirs++;
        dirTableSize += sizeof(RomFsDirectoryEntry) +
                        util::AlignUp(dir->pathLen - dir->curPathOfs, 4);
        dir->parent = std::move(parentDir);
        directories.emplace_back(std::move(dir));
        return true;
    }

    bool RomFSBuildContext::AddFile(std::shared_ptr<DirectoryContext> parentDir,
                                    std::shared_ptr<FileContext> file) {
        numFiles++;
        fileTableSize += sizeof(RomFsFileEntry) +
                         util::AlignUp(file->pathLen - file->curPathOfs, 4);
        file->parent = std::move(parentDir);
        files.emplace_back(std::move(file));
        return true;
    }

    RomFSBuildContext::RomFSBuildContext(std::shared_ptr<FileSystem> base_,
                                         std::shared_ptr<FileSystem> ext_)
        : base(std::move(base_)), ext(std::move(ext_)) {
        root = std::make_shared<DirectoryContext>();
        root->path = "";
        root->curPathOfs = 0;
        root->pathLen = 0;

        directories.emplace_back(root);
        numDirs = 1;
        dirTableSize = sizeof(RomFsDirectoryEntry);

        VisitDirectory("", "", root);
    }

    RomFSBuildContext::BuildResult RomFSBuildContext::Build() {
        const u64 dirHashTableEntryCount{RomFsGetHashTableCount(numDirs)};
        const u64 fileHashTableEntryCount{RomFsGetHashTableCount(numFiles)};
        dirHashTableSize = 4 * dirHashTableEntryCount;
        fileHashTableSize = 4 * fileHashTableEntryCount;

        RomFsHeader header{};

        std::vector<u8> metadata(fileHashTableSize + fileTableSize + dirHashTableSize + dirTableSize);
        auto dirHashTablePointer{reinterpret_cast<u32 *>(metadata.data())};
        auto dirTablePointer{metadata.data() + dirHashTableSize};
        auto fileHashTablePointer{reinterpret_cast<u32 *>(metadata.data() + dirHashTableSize + dirTableSize)};
        auto fileTablePointer{metadata.data() + dirHashTableSize + dirTableSize + fileHashTableSize};

        std::span<u32> dirHashTable(dirHashTablePointer, dirHashTableEntryCount);
        std::span<u32> fileHashTable(fileHashTablePointer, fileHashTableEntryCount);
        std::span<u8> dirTable(dirTablePointer, dirTableSize);
        std::span<u8> fileTable(fileTablePointer, fileTableSize);

        std::memset(dirHashTable.data(), 0xFF, dirHashTable.size_bytes());
        std::memset(fileHashTable.data(), 0xFF, fileHashTable.size_bytes());

        std::sort(files.begin(), files.end(),
                  [](const auto &a, const auto &b) { return a->path < b->path; });
        std::sort(directories.begin(), directories.end(),
                  [](const auto &a, const auto &b) { return a->path < b->path; });

        // Assign file offsets (data partition), aligned to 16 bytes each
        u32 entryOffset{};
        for (const auto &curFile : files) {
            filePartitionSize = util::AlignUp(filePartitionSize, 16);
            curFile->offset = filePartitionSize;
            filePartitionSize += curFile->size;
            curFile->entryOffset = entryOffset;
            entryOffset += static_cast<u32>(sizeof(RomFsFileEntry) +
                                            util::AlignUp(curFile->pathLen - curFile->curPathOfs, 4));
        }

        // Bind sibling links for files (Eden's deferred-parents trick)
        for (auto it{files.rbegin()}; it != files.rend(); ++it) {
            auto &curFile{*it};
            curFile->sibling = curFile->parent->file;
            curFile->parent->file = curFile;
        }

        // Assign directory offsets in the directory metadata table
        entryOffset = 0;
        for (const auto &curDir : directories) {
            curDir->entryOffset = entryOffset;
            entryOffset += static_cast<u32>(sizeof(RomFsDirectoryEntry) +
                                            util::AlignUp(curDir->pathLen - curDir->curPathOfs, 4));
        }

        // Bind sibling links for directories (root has no sibling)
        for (auto it{directories.rbegin()}; (*it) != root; ++it) {
            auto &curDir{*it};
            curDir->sibling = curDir->parent->child;
            curDir->parent->child = curDir;
        }

        std::vector<std::pair<u64, std::shared_ptr<Backing>>> out;
        out.reserve(numFiles + 2);

        // Fill header
        header.headerSize = sizeof(RomFsHeader);
        header.fileHashTableSize = fileHashTableSize;
        header.fileMetaTableSize = fileTableSize;
        header.dirHashTableSize = dirHashTableSize;
        header.dirMetaTableSize = dirTableSize;
        header.dataOffset = RomFsFilePartitionOfs;
        header.dirHashTableOffset = util::AlignUp(header.dataOffset + filePartitionSize, 4);
        header.dirMetaTableOffset = header.dirHashTableOffset + header.dirHashTableSize;
        header.fileHashTableOffset = header.dirMetaTableOffset + header.dirMetaTableSize;
        header.fileMetaTableOffset = header.fileHashTableOffset + header.fileHashTableSize;

        std::vector<u8> headerData(sizeof(RomFsHeader));
        std::memcpy(headerData.data(), &header, headerData.size());
        out.emplace_back(0, std::make_shared<MemoryBacking>(std::move(headerData)));

        // Populate file metadata table + hash table + file data segments
        for (const auto &curFile : files) {
            RomFsFileEntry curEntry{};

            curEntry.parentOffset = curFile->parent->entryOffset;
            curEntry.siblingOffset = curFile->sibling == nullptr
                                          ? RomFsEntryEmpty
                                          : curFile->sibling->entryOffset;
            curEntry.offset = curFile->offset;
            curEntry.size = curFile->size;

            const auto nameSize{curFile->pathLen - curFile->curPathOfs};
            const auto hash{RomFsCalcPathHash(curFile->parent->entryOffset, curFile->path,
                                              curFile->curPathOfs, nameSize)};
            curEntry.hash = fileHashTable[hash % fileHashTableEntryCount];
            fileHashTable[hash % fileHashTableEntryCount] = curFile->entryOffset;
            curEntry.nameSize = nameSize;

            out.emplace_back(curFile->offset + RomFsFilePartitionOfs, std::move(curFile->source));

            std::memcpy(fileTable.data() + curFile->entryOffset, &curEntry, sizeof(RomFsFileEntry));
            std::memset(fileTable.data() + curFile->entryOffset + sizeof(RomFsFileEntry), 0,
                        util::AlignUp(curEntry.nameSize, 4));
            std::memcpy(fileTable.data() + curFile->entryOffset + sizeof(RomFsFileEntry),
                        curFile->path.data() + curFile->curPathOfs, nameSize);
        }

        // Populate directory metadata table + hash table
        for (const auto &curDir : directories) {
            RomFsDirectoryEntry curEntry{};

            curEntry.parentOffset = curDir == root ? 0 : curDir->parent->entryOffset;
            curEntry.siblingOffset = curDir->sibling == nullptr
                                          ? RomFsEntryEmpty
                                          : curDir->sibling->entryOffset;
            curEntry.childOffset = curDir->child == nullptr
                                        ? RomFsEntryEmpty
                                        : curDir->child->entryOffset;
            curEntry.fileOffset = curDir->file == nullptr
                                       ? RomFsEntryEmpty
                                       : curDir->file->entryOffset;

            const auto nameSize{curDir->pathLen - curDir->curPathOfs};
            const auto hash{RomFsCalcPathHash(curDir == root ? 0 : curDir->parent->entryOffset,
                                              curDir->path, curDir->curPathOfs, nameSize)};
            curEntry.hash = dirHashTable[hash % dirHashTableEntryCount];
            dirHashTable[hash % dirHashTableEntryCount] = curDir->entryOffset;
            curEntry.nameSize = nameSize;

            std::memcpy(dirTable.data() + curDir->entryOffset, &curEntry,
                        sizeof(RomFsDirectoryEntry));
            std::memset(dirTable.data() + curDir->entryOffset + sizeof(RomFsDirectoryEntry), 0,
                        util::AlignUp(curEntry.nameSize, 4));
            std::memcpy(dirTable.data() + curDir->entryOffset + sizeof(RomFsDirectoryEntry),
                        curDir->path.data() + curDir->curPathOfs, nameSize);
        }

        // Metadata segment (hash tables + entry tables)
        out.emplace_back(header.dirHashTableOffset,
                         std::make_shared<MemoryBacking>(std::move(metadata)));

        BuildResult result;
        result.segments = std::move(out);
        result.totalSize = header.fileMetaTableOffset + header.fileMetaTableSize;
        return result;
    }
}
