// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#pragma once

#include <memory>
#include "backing.h"

namespace skyline {
    struct DeviceState;
}

namespace skyline::vfs {
    /**
     * @brief Manages the discovery and application of RomFS mods (translation patches, texture packs, etc)
     * @note Every mod is a folder under <publicAppFilesPath>/mods/<title_id>/<mod name>/ (title_id is the NACP's SaveDataOwnerId in 16-char uppercase hex) with its files in a romfs folder, a mod is turned off by a ".disabled" file in its folder
     */
    class ModManager {
      public:
        /**
         * @brief Attempts to build a RomFS with mods overlaid on top of the base RomFS
         * @param state The device state (uses state.loader->romFs, state.loader->nacp and state.os->publicAppFilesPath)
         * @return A Backing for the modded RomFS, or nullptr if no mod is present for the current title
         */
        static std::shared_ptr<Backing> TryBuildModdedRomFs(const DeviceState &state);
    };
}
