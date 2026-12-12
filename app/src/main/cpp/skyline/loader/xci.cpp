// SPDX-License-Identifier: MPL-2.0
// Copyright © 2021 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <algorithm>
#include <common.h>
#include <kernel/types/KProcess.h>
#include <vfs/region_backing.h>
#include "nca.h"
#include "xci.h"

namespace skyline::loader {
    XciLoader::XciLoader(const std::shared_ptr<vfs::Backing> &backing, const std::shared_ptr<crypto::KeyStore> &keyStore) {
        header = backing->Read<GamecardHeader>();

        if (header.magic != util::MakeMagic<u32>("HEAD"))
            throw exception("Invalid XCI file");

        xci = std::make_shared<vfs::PartitionFileSystem>(std::make_shared<vfs::RegionBacking>(backing, header.hfs0PartitionOffset, header.hfs0HeaderSize * sizeof(u32)));

        auto root{xci->OpenDirectory("", {false, true})};
        for (const auto &entry : root->Read()) {
            auto entryDir{std::make_shared<vfs::PartitionFileSystem>(xci->OpenFile(entry.name))};
            if (entry.name == "secure")
                secure = entryDir;
            else if (entry.name == "normal")
                normal = entryDir;
            else if (entry.name == "update")
                update = entryDir;
            else if (entry.name == "logo")
                logo = entryDir;
        }

        std::vector<vfs::NCA> controlNcas;
        std::optional<LoaderResult> failure;

        if (secure) {
            // A bundled XCI has the tickets of its update and DLC in the secure partition, their keys are needed to open their NCAs
            vfs::installed_content::LoadContainerTickets(secure, keyStore);

            root = secure->OpenDirectory("", {false, true});
            for (const auto &entry : root->Read()) {
                if (entry.name.substr(entry.name.find_last_of('.') + 1) != "nca")
                    continue;

                try {
                    auto nca{vfs::NCA(secure->OpenFile(entry.name), keyStore, true)};

                    if (nca.contentType == vfs::NcaContentType::Program && nca.romFs != nullptr && nca.exeFs != nullptr)
                        programNca = std::move(nca);
                    else if (nca.contentType == vfs::NcaContentType::Control && nca.romFs != nullptr)
                        controlNcas.push_back(std::move(nca));
                } catch (const loader_exception &e) {
                    // Only the NCAs of the game itself are needed to start it, so an NCA that fails (like the update of a bundle that needs newer keys than the ones that the user has) can't stop the rest from being used
                    if (!failure)
                        failure = e.error;
                } catch (const std::exception &e) {
                    continue;
                }
            }
        } else {
            throw exception("Corrupted secure partition");
        }

        if (!programNca || controlNcas.empty()) {
            if (failure)
                throw loader_exception(*failure);
            throw exception("Incomplete XCI file");
        }

        // A bundle has more than one control NCA (the one of the game and the one of its update), the one of the game is used here and the one of the update is used when the update is applied
        auto control{std::find_if(controlNcas.begin(), controlNcas.end(), [this](const vfs::NCA &nca) { return nca.header.programId == programNca->header.programId; })};
        if (control == controlNcas.end())
            control = controlNcas.begin();
        controlNca = std::move(*control);

        embeddedTitles = vfs::installed_content::ScanContainer(secure, keyStore);
        for (const auto &title : embeddedTitles)
            LOGI("The XCI has the {} {:016X} (version {}) for {:016X}", title.info.IsUpdate() ? "update" : "DLC", title.info.titleId, title.info.version, title.info.baseTitleId);

        romFs = programNca->romFs;
        programId = programNca->header.programId;
        baseRomFsSection = programNca->romFsSection;
        controlRomFs = std::make_shared<vfs::RomFileSystem>(controlNca->romFs);
        nacp.emplace(controlRomFs->OpenFile("control.nacp"));
    }

    void *XciLoader::LoadProcessData(const std::shared_ptr<kernel::type::KProcess> &process, const DeviceState &state) {
        std::shared_ptr<vfs::FileSystem> exeFs{exeFsOverride ? exeFsOverride : programNca->exeFs};

        process->npdm = vfs::NPDM(exeFs->OpenFile("main.npdm"));
        return NcaLoader::LoadExeFs(this, exeFs, process, state);
    }

    std::vector<u8> XciLoader::GetIcon(language::ApplicationLanguage language) {
        if (controlRomFs == nullptr)
            return std::vector<u8>();

        std::shared_ptr<vfs::Backing> icon{};

        auto iconName{fmt::format("icon_{}.dat", language::ToString(language))};
        if (!(icon = controlRomFs->OpenFileUnchecked(iconName, {true, false, false}))) {
            iconName = fmt::format("icon_{}.dat", nacp->GetFirstSupportedTitleLanguage());
            icon = controlRomFs->OpenFileUnchecked(iconName, {true, false, false});
        }

        if (icon == nullptr)
            return std::vector<u8>();

        std::vector<u8> buffer(icon->size);
        icon->Read(buffer);
        return buffer;
    }
}