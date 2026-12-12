// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#pragma once

#include <memory>
#include <string>
#include <utility>
#include <vector>
#include "backing.h"
#include "filesystem.h"

namespace skyline::vfs {
    /**
     * @brief Builds a RomFS image from a base filesystem, optionally overlaying an external (mod) filesystem
     * @note Adapted from Eden's FileSys::RomFSBuildContext (src/core/file_sys/fsmitm_romfsbuild.cpp)
     * @note IPS patches and .stub files are ignored in this implementation (Phase 1: file substitution only)
     */
    class RomFSBuildContext {
      private:
        struct FileContext;

        struct DirectoryContext {
            std::string path; //!< The virtual RomFS path of this entry (with leading '/')
            u32 curPathOfs{}; //!< The offset in `path` where this entry's own name starts
            u32 pathLen{}; //!< The total length of `path`
            u32 entryOffset{}; //!< The offset of this directory's entry in the directory metadata table
            std::shared_ptr<DirectoryContext> parent;
            std::shared_ptr<DirectoryContext> child;
            std::shared_ptr<DirectoryContext> sibling;
            std::shared_ptr<FileContext> file;
        };

        struct FileContext {
            std::string path;
            u32 curPathOfs{};
            u32 pathLen{};
            u32 entryOffset{};
            u64 offset{}; //!< Offset within the file partition
            u64 size{};
            std::shared_ptr<DirectoryContext> parent;
            std::shared_ptr<FileContext> sibling;
            std::shared_ptr<Backing> source;
        };

        std::shared_ptr<FileSystem> base; //!< The base filesystem (parsed RomFS of the program NCA)
        std::shared_ptr<FileSystem> ext;  //!< The overlay filesystem (mods), may be nullptr

        std::shared_ptr<DirectoryContext> root;
        std::vector<std::shared_ptr<DirectoryContext>> directories;
        std::vector<std::shared_ptr<FileContext>> files;

        u64 numDirs{};
        u64 numFiles{};
        u64 dirTableSize{};
        u64 fileTableSize{};
        u64 dirHashTableSize{};
        u64 fileHashTableSize{};
        u64 filePartitionSize{};

        /**
         * @brief Recursively walks the base filesystem, applying overrides from `ext` where present
         */
        void VisitDirectory(const std::string &basePath, const std::string &extPath,
                            std::shared_ptr<DirectoryContext> parent);

        bool AddDirectory(std::shared_ptr<DirectoryContext> parentDir,
                          std::shared_ptr<DirectoryContext> dir);

        bool AddFile(std::shared_ptr<DirectoryContext> parentDir,
                     std::shared_ptr<FileContext> file);

      public:
        struct BuildResult {
            std::vector<std::pair<u64, std::shared_ptr<Backing>>> segments; //!< (offset, backing) pairs for RomFsBacking
            u64 totalSize{}; //!< Total size of the rebuilt RomFS image in bytes
        };

        /**
         * @param base A filesystem providing the base RomFS content (usually a RomFileSystem over the program NCA's RomFS backing)
         * @param ext An optional overlay filesystem providing file substitutions (usually an OsFileSystem over mods/<title_id>/romfs)
         */
        RomFSBuildContext(std::shared_ptr<FileSystem> base, std::shared_ptr<FileSystem> ext);

        BuildResult Build();
    };
}
