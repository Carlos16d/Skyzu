// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <optional>
#include "region_backing.h"
#include "rom_filesystem.h"
#include <cstdio>

namespace skyline::vfs {
    RomFileSystem::RomFileSystem(std::shared_ptr<Backing> pBacking) : FileSystem(), backing(std::move(pBacking)) {
        header = backing->Read<RomFsHeader>();
        LOGI("ROMFS-HDR fileMetaOff={:#x} fileMetaSz={:#x} dataOff={:#x} backingSize={:#x}", (u64)header.fileMetaTableOffset, (u64)header.fileMetaTableSize, (u64)header.dataOffset, (u64)backing->size);
        if (header.dirMetaTableOffset > backing->size || header.dirMetaTableSize > backing->size - header.dirMetaTableOffset || header.fileMetaTableOffset > backing->size || header.fileMetaTableSize > backing->size - header.fileMetaTableOffset) { throw exception("RomFS header out of bounds"); }
        TraverseDirectory(0, "");
    }

    void RomFileSystem::TraverseFiles(u32 offset, const std::string &path) {
        LOGI("ROMFS-TF-ENTER path={} off={:#x} metaOff={:#x}", path, (u64)offset, (u64)header.fileMetaTableOffset);
        RomFsFileEntry entry;
        do {
            entry = backing->Read<RomFsFileEntry>(header.fileMetaTableOffset + offset);
            { static u64 _c = 0; if ((++_c % 200) == 0) LOGI("ROMFS-TF-PROG cnt={} off={:#x} path={}", _c, (u64)offset, path); }
            if (entry.nameSize > 0x1000 || entry.size > 0x10000000) { std::array<u8,0x20> _r{}; backing->Read(span(_r), header.fileMetaTableOffset + offset); char _h[96]; std::snprintf(_h, sizeof(_h), "%02x%02x%02x%02x %02x%02x%02x%02x %02x%02x%02x%02x%02x%02x%02x%02x %02x%02x%02x%02x%02x%02x%02x%02x %02x%02x%02x%02x", _r[0],_r[1],_r[2],_r[3],_r[4],_r[5],_r[6],_r[7],_r[8],_r[9],_r[10],_r[11],_r[12],_r[13],_r[14],_r[15],_r[16],_r[17],_r[18],_r[19],_r[20],_r[21],_r[22],_r[23],_r[24],_r[25],_r[26],_r[27]); LOGW("ROMFS-TF-BAD off={:#x} sib={:#x} sz={:#x} ns={:#x} raw={}", (u64)offset, (u64)entry.siblingOffset, (u64)entry.size, (u64)entry.nameSize, _h); }

            if (entry.nameSize) {
                std::vector<char> name(entry.nameSize);
                backing->Read(span(name), header.fileMetaTableOffset + offset + sizeof(RomFsFileEntry));

                std::string fullPath{path + (path.empty() ? "" : "/") + std::string(name.data(), entry.nameSize)};
                fileMap.emplace(fullPath, entry);
            }

            offset = entry.siblingOffset;
        } while (offset != constant::RomFsEmptyEntry);
    }

    void RomFileSystem::TraverseDirectory(u32 offset, const std::string &path) {
        LOGI("ROMFS-TD-ENTER path={} off={:#x} metaOff={:#x}", path, (u64)offset, (u64)header.dirMetaTableOffset);
        RomFsDirectoryEntry entry;
        do {
            entry = backing->Read<RomFsDirectoryEntry>(header.dirMetaTableOffset + offset);

            std::string childPath(path);
            if (entry.nameSize) {
                std::vector<char> name(entry.nameSize);
                backing->Read(span(name), header.dirMetaTableOffset + offset + sizeof(RomFsDirectoryEntry));
                childPath = path + (path.empty() ? "" : "/") + std::string(name.data(), entry.nameSize);
            }

            directoryMap.emplace(childPath, entry);

            if (entry.fileOffset != constant::RomFsEmptyEntry)
                TraverseFiles(entry.fileOffset, childPath);

            if (entry.childOffset != constant::RomFsEmptyEntry)
                TraverseDirectory(entry.childOffset, childPath);

            offset = entry.siblingOffset;
        } while (entry.siblingOffset != constant::RomFsEmptyEntry);
    }

    std::shared_ptr<Backing> RomFileSystem::OpenFileImpl(const std::string &path, Backing::Mode mode) {
        try {
            const auto &entry{fileMap.at(path)};
            LOGI("ROMFS-OPEN path={} dataOff={:#x} size={:#x}", path, (u64)(header.dataOffset + entry.offset), (u64)entry.size);
            if (entry.size > 0x10000000) LOGW("ROMFS-OF-BAD path={} dataOff={:#x} size={:#x}", path, (u64)(header.dataOffset + entry.offset), (u64)entry.size);
            return std::make_shared<RegionBacking>(backing, header.dataOffset + entry.offset, entry.size, mode);
        } catch (std::out_of_range &e) {
            return nullptr;
        }
    }

    std::optional<Directory::EntryType> RomFileSystem::GetEntryTypeImpl(const std::string &path) {
        if (fileMap.count(path))
            return Directory::EntryType::File;
        else if (directoryMap.count(path))
            return Directory::EntryType::Directory;

        return std::nullopt;
    }

    std::shared_ptr<Directory> RomFileSystem::OpenDirectoryImpl(const std::string &path, Directory::ListMode listMode) {
        try {
            auto &entry{directoryMap.at(path)};
            return std::make_shared<RomFileSystemDirectory>(backing, header, entry, listMode);
        } catch (std::out_of_range &e) {
            return nullptr;
        }
    }

    RomFileSystemDirectory::RomFileSystemDirectory(std::shared_ptr<Backing> backing, const RomFileSystem::RomFsHeader &header, const RomFileSystem::RomFsDirectoryEntry &ownEntry, ListMode listMode) : Directory(listMode), backing(std::move(backing)), header(header), ownEntry(ownEntry) {}

    std::vector<RomFileSystemDirectory::Entry> RomFileSystemDirectory::Read() {
        std::vector<Entry> contents;

        if (listMode.file && ownEntry.fileOffset != constant::RomFsEmptyEntry) {
            RomFileSystem::RomFsFileEntry romFsFileEntry;
            u32 offset{ownEntry.fileOffset};

            do {
                romFsFileEntry = backing->Read<RomFileSystem::RomFsFileEntry>(header.fileMetaTableOffset + offset);
                if (romFsFileEntry.nameSize > 0x1000 || romFsFileEntry.size > 0x10000000) LOGW("ROMFS-RD-BAD off={:#x} sib={:#x} sz={:#x} ns={:#x}", (u64)offset, (u64)romFsFileEntry.siblingOffset, (u64)romFsFileEntry.size, (u64)romFsFileEntry.nameSize);

                if (romFsFileEntry.nameSize) {
                    std::vector<char> name(romFsFileEntry.nameSize);
                    backing->Read(span(name), header.fileMetaTableOffset + offset + sizeof(RomFileSystem::RomFsFileEntry));

                    contents.emplace_back(Entry{std::string(name.data(), romFsFileEntry.nameSize), EntryType::File, romFsFileEntry.size});
                }

                offset = romFsFileEntry.siblingOffset;
            } while (offset != constant::RomFsEmptyEntry);
        }

        if (listMode.directory && ownEntry.childOffset != constant::RomFsEmptyEntry) {
            RomFileSystem::RomFsDirectoryEntry romFsDirectoryEntry;
            u32 offset{ownEntry.childOffset};

            do {
                romFsDirectoryEntry = backing->Read<RomFileSystem::RomFsDirectoryEntry>(header.dirMetaTableOffset + offset);

                if (romFsDirectoryEntry.nameSize) {
                    std::vector<char> name(romFsDirectoryEntry.nameSize);
                    backing->Read(span(name), header.dirMetaTableOffset + offset + sizeof(RomFileSystem::RomFsDirectoryEntry));

                    contents.emplace_back(Entry{std::string(name.data(), romFsDirectoryEntry.nameSize), EntryType::Directory});
                }

                offset = romFsDirectoryEntry.siblingOffset;
            } while (offset != constant::RomFsEmptyEntry);
        }

        return contents;
    }
}
