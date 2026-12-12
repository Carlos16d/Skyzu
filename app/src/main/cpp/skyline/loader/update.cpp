// SPDX-License-Identifier: MPL-2.0

#include <algorithm>
#include <functional>
#include <set>
#include <vfs/installed_content.h>
#include <vfs/nca.h>
#include <vfs/rom_filesystem.h>
#include "update.h"

namespace skyline::loader {
    namespace {
        /**
         * @brief An update that can be applied: the one that the user installed or the one that is inside of the ROM file
         */
        struct UpdateSource {
            u64 titleId;
            u32 version;
            const char *origin; //!< Where the update is from, this is only used for the log
            std::shared_ptr<crypto::KeyStore> keyStore; //!< The key store that has the title keys that the NCAs of the update need
            std::function<std::shared_ptr<vfs::Backing>(vfs::ContentRecordType)> openContent;
        };

        void ApplyUpdate(Loader &loader, const UpdateSource &update) {
            LOGI("Applying the {} update {:016X} (version {}) to {:016X}", update.origin, update.titleId, update.version, loader.programId);

            auto programBacking{update.openContent(vfs::ContentRecordType::Program)};
            if (!programBacking)
                throw exception("The update doesn't have a Program NCA");
            vfs::NCA programNca(std::move(programBacking), update.keyStore);

            // Everything is prepared before anything is changed so that a failure leaves the application as it was
            std::shared_ptr<vfs::FileSystem> exeFs{programNca.exeFs};
            if (!exeFs)
                throw exception("The Program NCA of the update doesn't have an ExeFS");
            LOGI("Update ExeFS: main.npdm: {}, main: {}", exeFs->FileExists("main.npdm"), exeFs->FileExists("main"));

            std::shared_ptr<vfs::Backing> patchedRomFs;
            if (programNca.HasBktrRomFs()) {
                if (!loader.baseRomFsSection)
                    throw exception("The RomFS of the application is not available to apply the update on");

                patchedRomFs = programNca.CreatePatchedRomFs(loader.baseRomFsSection);
                if (!patchedRomFs)
                    throw exception("Failed to create the patched RomFS");

                vfs::RomFileSystem check(patchedRomFs); // Fails if the patched RomFS can't be read, so the base game is used instead of a corrupted RomFS
                LOGI("The patched RomFS is valid (size: 0x{:X})", patchedRomFs->size);
            } else if (programNca.romFs) {
                patchedRomFs = programNca.romFs; // A full RomFS and not a patch
            }

            std::optional<vfs::NACP> nacp;
            try {
                if (auto controlBacking{update.openContent(vfs::ContentRecordType::Control)}) {
                    vfs::NCA controlNca(std::move(controlBacking), update.keyStore);
                    if (controlNca.romFs) {
                        vfs::RomFileSystem controlRomFs(controlNca.romFs);
                        if (auto nacpBacking{controlRomFs.OpenFile("control.nacp")})
                            nacp.emplace(std::move(nacpBacking));
                    }
                }
            } catch (const std::exception &e) {
                LOGW("Couldn't read the control data of the update, the one of the application will be used: {}", e.what());
            }

            loader.exeFsOverride = std::move(exeFs);
            if (patchedRomFs)
                loader.romFs = std::move(patchedRomFs);
            if (nacp)
                loader.nacp = std::move(nacp);

            LOGI("The update was applied");
        }
    }

    void ApplyInstalledUpdate(Loader &loader, const std::string &publicAppFilesPath, const std::shared_ptr<crypto::KeyStore> &keyStore) {
        if (loader.programId == 0)
            return;

        try {
            auto installed{vfs::installed_content::FindUpdate(publicAppFilesPath, loader.programId)};

            // The update that comes with the ROM, if it has more than one then it's the one with the highest version
            const vfs::EmbeddedTitle *embedded{};
            for (const auto &title : loader.embeddedTitles)
                if (title.info.IsUpdate() && title.info.baseTitleId == loader.programId && (!embedded || title.info.version > embedded->info.version))
                    embedded = &title;

            // An update that the user installed and then turned off stays off, even if the ROM has the same update
            if (embedded) {
                for (const auto &title : vfs::installed_content::ListAllForApplication(publicAppFilesPath, loader.programId)) {
                    if (title.titleId == embedded->info.titleId && !title.enabled) {
                        LOGI("The update {:016X} that is in the ROM is not used since the user turned it off", title.titleId);
                        embedded = nullptr;
                        break;
                    }
                }
            }

            if (installed && (!embedded || installed->version >= embedded->info.version)) {
                vfs::installed_content::LoadTickets(publicAppFilesPath, keyStore);
                ApplyUpdate(loader, UpdateSource{installed->titleId, installed->version, "installed", keyStore, [title = *installed](vfs::ContentRecordType type) {
                    return vfs::installed_content::OpenContent(title, type);
                }});
            } else if (embedded) {
                ApplyUpdate(loader, UpdateSource{embedded->info.titleId, embedded->info.version, "embedded", embedded->keyStore, [title = *embedded](vfs::ContentRecordType type) {
                    return title.OpenContent(type);
                }});
            } else {
                LOGI("No update is installed or in the ROM for {:016X}", loader.programId);
            }
        } catch (const std::exception &e) {
            LOGE("Failed to apply the update, the application will run without it: {}", e.what());
        }
    }

    std::vector<u64> ListAddOnContentIds(const Loader &loader, const std::string &publicAppFilesPath) {
        std::vector<u64> titleIds;
        if (loader.programId == 0)
            return titleIds;

        for (const auto &title : vfs::installed_content::ListAddOnContent(publicAppFilesPath, loader.programId))
            titleIds.push_back(title.titleId);

        // The DLC that is in the ROM is used too, unless the user installed the same DLC and turned it off
        std::set<u64> turnedOff;
        for (const auto &title : vfs::installed_content::ListAllForApplication(publicAppFilesPath, loader.programId))
            if (!title.enabled)
                turnedOff.insert(title.titleId);

        for (const auto &title : loader.embeddedTitles)
            if (title.info.IsAddOnContent() && title.info.baseTitleId == loader.programId && !turnedOff.contains(title.info.titleId))
                titleIds.push_back(title.info.titleId);

        std::sort(titleIds.begin(), titleIds.end());
        titleIds.erase(std::unique(titleIds.begin(), titleIds.end()), titleIds.end());
        return titleIds;
    }

    std::shared_ptr<vfs::Backing> OpenAddOnContentRomFs(const Loader &loader, const std::string &publicAppFilesPath, const std::string &privateAppFilesPath, u64 titleId) {
        try {
            // The DLC that the user installed
            if (auto installed{vfs::installed_content::FindTitle(publicAppFilesPath, titleId)}) {
                if (!installed->enabled)
                    return nullptr;

                if (auto backing{vfs::installed_content::OpenContent(*installed, vfs::ContentRecordType::Data)}) {
                    auto keyStore{std::make_shared<crypto::KeyStore>(privateAppFilesPath + "keys/")};
                    vfs::installed_content::LoadTickets(publicAppFilesPath, keyStore);

                    vfs::NCA nca(std::move(backing), keyStore);
                    if (nca.romFs) {
                        LOGI("Mounting the installed DLC {:016X}", titleId);
                        return nca.romFs;
                    }
                    LOGE("The NCA of the DLC {:016X} doesn't have a RomFS", titleId);
                }
            }

            // The DLC that is inside of the ROM file
            for (const auto &title : loader.embeddedTitles) {
                if (!title.info.IsAddOnContent() || title.info.baseTitleId != loader.programId || title.info.titleId != titleId)
                    continue;

                if (auto backing{title.OpenContent(vfs::ContentRecordType::Data)}) {
                    vfs::NCA nca(std::move(backing), title.keyStore);
                    if (nca.romFs) {
                        LOGI("Mounting the DLC {:016X} that is in the ROM", titleId);
                        return nca.romFs;
                    }
                    LOGE("The NCA of the DLC {:016X} that is in the ROM doesn't have a RomFS", titleId);
                }
            }
        } catch (const std::exception &e) {
            LOGE("Failed to open the DLC {:016X}: {}", titleId, e.what());
        }

        return nullptr;
    }
}
