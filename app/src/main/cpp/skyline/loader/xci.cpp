// SPDX-License-Identifier: MPL-2.0
// Copyright © 2021 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <algorithm>
#include <cctype>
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
                auto dot = entry.name.find_last_of('.');
                if (dot == std::string::npos)
                    continue;
                std::string ext = entry.name.substr(dot + 1);
                std::transform(ext.begin(), ext.end(), ext.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
                if (ext != "nca")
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
        try { controlRomFs = std::make_shared<vfs::RomFileSystem>(controlNca->romFs); } catch (const std::exception &) { controlRomFs = nullptr; }
        if (controlRomFs) {
            auto _n = controlRomFs->OpenFileUnchecked("control.nacp", {true, false, false});
            if (_n) nacp.emplace(std::move(_n));
        }
    }

    void *XciLoader::LoadProcessData(const std::shared_ptr<kernel::type::KProcess> &process, const DeviceState &state) {
        std::shared_ptr<vfs::FileSystem> exeFs{exeFsOverride ? exeFsOverride : programNca->exeFs};

        process->npdm = vfs::NPDM(exeFs->OpenFile("main.npdm"));
        return NcaLoader::LoadExeFs(this, exeFs, process, state);
    }

    std::vector<u8> XciLoader::GetIcon(language::ApplicationLanguage language) {
        if (controlRomFs == nullptr)
            return std::vector<u8>();

        auto tryOpenIcon = [this](const std::string &name) -> std::shared_ptr<vfs::Backing> {
            auto f = controlRomFs->OpenFileUnchecked(name, {true, false, false});
            return (f != nullptr && f->size > 0) ? f : nullptr;
        };

        std::shared_ptr<vfs::Backing> icon{};
        // 1) Requested language (normalize BrazilianPortuguese -> Portuguese)
        auto normalizedLang = (language == language::ApplicationLanguage::BrazilianPortuguese)
            ? language::ApplicationLanguage::Portuguese
            : language;
        icon = tryOpenIcon(fmt::format("icon_{}.dat", language::ToString(normalizedLang)));
        // 2) Western fallback order before first-supported (which is often Japanese/Chinese)
        if (!icon) {
            static constexpr const char *fallbackIcons[] = {
                "icon_Portuguese.dat",
                "icon_AmericanEnglish.dat",
                "icon_BritishEnglish.dat",
                "icon_LatinAmericanSpanish.dat",
                "icon_Spanish.dat",
                "icon_French.dat",
                "icon_German.dat",
                "icon_Italian.dat",
            };
            for (const char *name : fallbackIcons) {
                icon = tryOpenIcon(name);
                if (icon)
                    break;
            }
        }
        // 3) First supported title language
        if (!icon && nacp && nacp->supportedTitleLanguages != 0) {
            icon = tryOpenIcon(fmt::format("icon_{}.dat", language::ToString(nacp->GetFirstSupportedTitleLanguage())));
        }
        // 4) Japanese last resort before arbitrary icon_*.dat
        if (!icon)
            icon = tryOpenIcon("icon_Japanese.dat");
        if (!icon) {
            for (const auto &entry : controlRomFs->fileMap) {
                if (entry.first.starts_with("icon_") && entry.first.ends_with(".dat")) {
                    icon = tryOpenIcon(entry.first);
                    if (icon)
                        break;
                }
            }
        }
        if (icon == nullptr)
            return std::vector<u8>();

        std::vector<u8> buffer(icon->size);
        icon->Read(buffer);
        return buffer;
    }
}