// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <os.h>
#include <kernel/types/KProcess.h>
#include <loader/loader.h>
#include <loader/update.h>
#include "IAddOnContentManager.h"
#include "IPurchaseEventManager.h"

namespace skyline::service::aocsrv {
    IAddOnContentManager::IAddOnContentManager(const DeviceState &state, ServiceManager &manager)
        : BaseService(state, manager),
          addOnContentListChangedEvent(std::make_shared<type::KEvent>(state, false)) {}

    u64 IAddOnContentManager::GetBaseId() {
        u64 baseId{};
        if (state.loader->nacp)
            baseId = state.loader->nacp->GetAddOnContentBaseId();
        if (baseId == 0)
            baseId = state.loader->programId + 0x1000; // The default when the NACP doesn't have a base ID
        return baseId;
    }

    Result IAddOnContentManager::CountAddOnContent(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        u32 count{};
        if (state.loader->programId)
            count = static_cast<u32>(loader::ListAddOnContentIds(*state.loader, state.os->publicAppFilesPath).size());

        LOGD("DLC: {}", count);
        response.Push<u32>(count);
        return {};
    }

    Result IAddOnContentManager::ListAddOnContent(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        auto offset{request.Pop<u32>()};
        auto count{request.Pop<u32>()};

        // The games identify a DLC by its index, which is added to the base ID to get its title ID
        std::vector<u32> indices;
        if (state.loader->programId) {
            u64 baseId{GetBaseId()};
            for (auto titleId : loader::ListAddOnContentIds(*state.loader, state.os->publicAppFilesPath))
                indices.push_back(static_cast<u32>(titleId >= baseId && titleId - baseId < 0x1000 ? titleId - baseId : titleId & 0x7FF));
        }
        std::sort(indices.begin(), indices.end());

        u32 written{};
        if (offset < indices.size()) {
            auto output{request.outputBuf.at(0).cast<u32>()};
            written = static_cast<u32>(std::min<size_t>({static_cast<size_t>(count), indices.size() - offset, output.size()}));
            std::copy_n(indices.begin() + offset, written, output.begin());
        }

        LOGD("DLC listed: offset: {}, count: {}, written: {}", offset, count, written);
        response.Push<u32>(written);
        return {};
    }

    Result IAddOnContentManager::GetAddOnContentBaseId(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        u64 baseId{GetBaseId()};
        LOGD("DLC base ID: 0x{:016X}", baseId);
        response.Push<u64>(baseId);
        return {};
    }

    Result IAddOnContentManager::PrepareAddOnContent(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        auto index{request.Pop<u32>()};
        LOGD("Preparing DLC with index {}", index);
        return {};
    }

    Result IAddOnContentManager::GetAddOnContentListChangedEvent(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        KHandle handle{state.process->InsertItem(addOnContentListChangedEvent)};
        LOGD("Add On Content List Changed Event Handle: 0x{:X}", handle);

        response.copyHandles.push_back(handle);
        return {};
    }

    Result IAddOnContentManager::GetAddOnContentListChangedEventWithProcessId(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        KHandle handle{state.process->InsertItem(addOnContentListChangedEvent)};
        LOGD("Add On Content List Changed Event Handle: 0x{:X}", handle);

        response.copyHandles.push_back(handle);
        return {};
    }

    Result IAddOnContentManager::CheckAddOnContentMountStatus(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        return {};
    }

    Result IAddOnContentManager::CreateEcPurchasedEventManager(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        manager.RegisterService(SRVREG(IPurchaseEventManager), session, response);
        return {};
    }
}
