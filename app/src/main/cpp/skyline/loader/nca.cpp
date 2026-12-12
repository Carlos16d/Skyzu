// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <kernel/types/KProcess.h>
#include <vfs/npdm.h>
#include "nso.h"
#include "nca.h"

namespace skyline::loader {
    NcaLoader::NcaLoader(std::shared_ptr<vfs::Backing> backing, std::shared_ptr<crypto::KeyStore> keyStore) : nca(std::move(backing), std::move(keyStore)) {
        if (nca.exeFs == nullptr)
            throw exception("Only NCAs with an ExeFS can be loaded directly");

        programId = nca.header.programId;
        baseRomFsSection = nca.romFsSection;
    }

    void *NcaLoader::LoadExeFs(Loader *loader, const std::shared_ptr<vfs::FileSystem> &exeFs, const std::shared_ptr<kernel::type::KProcess> &process, const DeviceState &state) {
        LOGI("[nca] LoadExeFs enter");
        if (exeFs == nullptr)
            throw exception("Cannot load a null ExeFS");

        LOGI("[nca] checking rtld");
        if (!exeFs->FileExists("rtld"))
            throw exception("Cannot load an ExeFS that doesn't contain rtld");

        LOGI("[nca] rtld exists");
        auto nsoFile{exeFs->OpenFile("rtld")};
        if (!nsoFile) { LOGE("[nca] rtld null"); throw exception("rtld null"); }
        LOGI("[nca] rtld opened");

        LOGI("[nca] InitializeVmm");
        state.process->memory.InitializeVmm(process->npdm.meta.flags.type);
        LOGI("[nca] InitializeVmm done");

        LOGI("[nca] loading rtld.nso");
        auto loadInfo{NsoLoader::LoadNso(loader, nsoFile, process, state, 0, "rtld.nso")};
        LOGI("[nca] rtld.nso loaded");
        u64 offset{loadInfo.size};
        u8 *base{loadInfo.base};
        void *entry{loadInfo.entry};

        LOGI("Loaded 'rtld.nso' at {} (.text @ {})", fmt::ptr(base), entry);

        for (const auto &nso : {"main", "subsdk0", "subsdk1", "subsdk2", "subsdk3", "subsdk4", "subsdk5", "subsdk6", "subsdk7", "sdk"}) {
            if (exeFs->FileExists(nso))
                nsoFile = exeFs->OpenFile(nso);
            else
                continue;

            loadInfo = NsoLoader::LoadNso(loader, nsoFile, process, state, offset, nso + std::string(".nso"), true);
            LOGI("Loaded '{}.nso' at {} (.text @ {})", nso, fmt::ptr(base + offset), loadInfo.entry);
            offset += loadInfo.size;
        }

        state.process->memory.InitializeRegions(span<u8>{base, offset});

        return entry;
    }

    void *NcaLoader::LoadProcessData(const std::shared_ptr<kernel::type::KProcess> &process, const DeviceState &state) {
        std::shared_ptr<vfs::FileSystem> exeFs{exeFsOverride ? exeFsOverride : nca.exeFs};
        process->npdm = vfs::NPDM(exeFs->OpenFile("main.npdm"));
        return LoadExeFs(this, exeFs, process, state);
    }
}
