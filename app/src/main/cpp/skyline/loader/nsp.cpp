// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <algorithm>
#include <kernel/types/KProcess.h>
#include <vfs/ticket.h>
#include "nca.h"
#include "nsp.h"

namespace skyline::loader {
    static void ExtractTickets(const std::shared_ptr<vfs::PartitionFileSystem>& dir, const std::shared_ptr<crypto::KeyStore> &keyStore) {
        std::vector<vfs::Ticket> tickets;

        auto dirContent{dir->OpenDirectory("", {false, true})};
        for (const auto &entry : dirContent->Read()) {
            if (entry.name.substr(entry.name.find_last_of('.') + 1) == "tik")
                tickets.emplace_back(dir->OpenFile(entry.name));
        }

        for (auto ticket : tickets) {
            auto titleKey{span(ticket.titleKeyBlock).subspan(0, 16).as<crypto::KeyStore::Key128>()};
            keyStore->PopulateTitleKey(ticket.rightsId, titleKey);
        }
    }

    NspLoader::NspLoader(const std::shared_ptr<vfs::Backing> &backing, const std::shared_ptr<crypto::KeyStore> &keyStore) : nsp(std::make_shared<vfs::PartitionFileSystem>(backing)) {
        ExtractTickets(nsp, keyStore);

        std::vector<vfs::NCA> controlNcas;
        std::optional<LoaderResult> failure;

        auto root{nsp->OpenDirectory("", {false, true})};
        for (const auto &entry : root->Read()) {
            if (entry.name.substr(entry.name.find_last_of('.') + 1) != "nca")
                continue;

            try {
                auto nca{vfs::NCA(nsp->OpenFile(entry.name), keyStore)};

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

        if (!programNca || controlNcas.empty()) {
            if (failure)
                throw loader_exception(*failure);
            throw exception("Incomplete NSP file");
        }

        // A bundle has more than one control NCA (the one of the game and the one of its update), the one of the game is used here and the one of the update is used when the update is applied
        auto control{std::find_if(controlNcas.begin(), controlNcas.end(), [this](const vfs::NCA &nca) { return nca.header.programId == programNca->header.programId; })};
        if (control == controlNcas.end())
            control = controlNcas.begin();
        controlNca = std::move(*control);

        embeddedTitles = vfs::installed_content::ScanContainer(nsp, keyStore);
        for (const auto &title : embeddedTitles)
            LOGI("The NSP has the {} {:016X} (version {}) for {:016X}", title.info.IsUpdate() ? "update" : "DLC", title.info.titleId, title.info.version, title.info.baseTitleId);

        romFs = programNca->romFs;
        programId = programNca->header.programId;
        baseRomFsSection = programNca->romFsSection;
        try { controlRomFs = std::make_shared<vfs::RomFileSystem>(controlNca->romFs); } catch (const std::exception &) { controlRomFs = nullptr; }
        if (controlRomFs) { auto _n = controlRomFs->OpenFile("control.nacp"); if (_n) nacp.emplace(std::move(_n)); }
    }

    void *NspLoader::LoadProcessData(const std::shared_ptr<kernel::type::KProcess> &process, const DeviceState &state) {
        std::shared_ptr<vfs::FileSystem> exeFs{exeFsOverride ? exeFsOverride : programNca->exeFs};
        process->npdm = vfs::NPDM(exeFs->OpenFile("main.npdm"));
        return NcaLoader::LoadExeFs(this, exeFs, process, state);
    }

    std::vector<u8> NspLoader::GetIcon(language::ApplicationLanguage language) {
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