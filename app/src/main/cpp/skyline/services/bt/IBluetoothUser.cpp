// SPDX-License-Identifier: MPL-2.0
// Copyright © 2022 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <kernel/types/KProcess.h>
#include <kernel/types/KEvent.h>
#include "IBluetoothUser.h"

namespace skyline::service::bt {
    IBluetoothUser::IBluetoothUser(const DeviceState &state, ServiceManager &manager) : BaseService(state, manager) {}

    Result IBluetoothUser::GetBleEvent(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        auto event{std::make_shared<kernel::type::KEvent>(state, false)};
        response.copyHandles.push_back(state.process->InsertItem(event));
        return {};
    }

    Result IBluetoothUser::GetLeHidDeviceHandle(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response) {
        auto event{std::make_shared<kernel::type::KEvent>(state, false)};
        response.copyHandles.push_back(state.process->InsertItem(event));
        return {};
    }
}
