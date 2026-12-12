// SPDX-License-Identifier: MPL-2.0

#pragma once

#include <crypto/key_store.h>
#include "loader.h"

namespace skyline::loader {
    /**
     * @brief Applies the update of the application of a loader, if there is one
     * @details The update is either the one that the user installed or the one that is inside of the ROM file itself (an NSP or XCI that comes with its update). When there are both the one with the highest version is used, and the installed one if they have the same version
     * @details The ExeFS of the update replaces the ExeFS of the application, the RomFS of the application is patched with the BKTR patch of the update and the control data (NACP) of the update replaces the one of the application
     * @note Nothing is changed if any part of this fails, the failure is logged and the application runs without the update
     */
    void ApplyInstalledUpdate(Loader &loader, const std::string &publicAppFilesPath, const std::shared_ptr<crypto::KeyStore> &keyStore);

    /**
     * @return The title IDs of all of the DLC of the application of a loader that are turned on, both the DLC that the user installed and the DLC that is inside of the ROM file itself. They are in ascending order and without repeats
     */
    std::vector<u64> ListAddOnContentIds(const Loader &loader, const std::string &publicAppFilesPath);

    /**
     * @brief Opens the RomFS of the DLC with the given title ID, it is looked for in the DLC that the user installed and then in the ROM file itself
     * @return nullptr if there is no such DLC or if the user turned it off
     */
    std::shared_ptr<vfs::Backing> OpenAddOnContentRomFs(const Loader &loader, const std::string &publicAppFilesPath, const std::string &privateAppFilesPath, u64 titleId);
}
