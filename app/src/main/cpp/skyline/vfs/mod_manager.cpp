// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <algorithm>
#include <filesystem>
#include <unistd.h>

#include <os.h>
#include <loader/loader.h>

#include "mod_manager.h"
#include "os_filesystem.h"
#include "rom_filesystem.h"
#include "romfs_backing.h"
#include "romfs_builder.h"

namespace skyline::vfs {
    std::shared_ptr<Backing> ModManager::TryBuildModdedRomFs(const DeviceState &state) {
        if (!state.loader || !state.loader->romFs || !state.loader->nacp)
            return nullptr;

        auto titleId{state.loader->nacp->GetSaveDataOwnerId()};
        auto basePath{state.os->downloadPath.empty() ? state.os->publicAppFilesPath : state.os->downloadPath};
        auto modsRoot{basePath + "mods/" + titleId + "/"};

        // Every folder in the mods folder of the title that has a romfs folder is a mod, a ".disabled" file in it turns it off without uninstalling it
        // They are applied in alphabetical order, so when two mods replace the same file the last one wins
        std::vector<std::string> modPaths;
        std::error_code error;
        for (const auto &entry : std::filesystem::directory_iterator(modsRoot, error)) {
            if (!entry.is_directory(error))
                continue;

            auto path{entry.path()};
            if (path.filename() == "romfs") {
                modPaths.push_back(path.string() + "/"); // The layout from before there were multiple mods
                continue;
            }

            if (std::filesystem::exists(path / ".disabled", error))
                continue;
            if (std::filesystem::is_directory(path / "romfs", error))
                modPaths.push_back((path / "romfs").string() + "/");
        }
        std::sort(modPaths.begin(), modPaths.end());

        // The RomFS of the loader already has the update that the user installed applied to it (see loader/update.cpp), the mods go on top of it
        if (modPaths.empty())
            return nullptr;

        auto originalBacking{state.loader->romFs};
        auto currentBacking{originalBacking};

        try {
            for (const auto &modPath : modPaths) {
                auto baseFs{std::make_shared<RomFileSystem>(currentBacking)};
                auto modFs{std::make_shared<OsFileSystem>(modPath)};
                auto modDir{modFs->OpenDirectory("")};
                if (!modDir || modDir->Read().empty())
                    continue;

                RomFSBuildContext modBuilder(baseFs, modFs);
                auto modResult{modBuilder.Build()};
                if (modResult.segments.empty())
                    continue;

                auto segCount{modResult.segments.size()};
                auto totalSize{modResult.totalSize};
                currentBacking = std::make_shared<RomFsBacking>(std::move(modResult.segments), modResult.totalSize);
                LOGI("ModManager: applied the mod {} for title {} ({} segments, {} bytes)", modPath, titleId, segCount, totalSize);
            }

            if (currentBacking == originalBacking)
                return nullptr;

            return currentBacking;
        } catch (const std::exception &e) {
            LOGE("ModManager: failed for title {}: {}", titleId, e.what());
            return nullptr;
        }
    }
}
