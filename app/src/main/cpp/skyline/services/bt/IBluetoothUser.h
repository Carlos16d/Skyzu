// SPDX-License-Identifier: MPL-2.0
// Copyright © 2022 Skyline Team and Contributors (https://github.com/skyline-emu/)

#pragma once

#include <services/serviceman.h>

namespace skyline::service::bt {
    /**
     * @brief IBluetoothUser is used to interact with BLE (Bluetooth Low Energy) devices
     * @url https://switchbrew.org/wiki/BTM_services#btm:u
     */
    class IBluetoothUser : public BaseService {
      public:
        IBluetoothUser(const DeviceState &state, ServiceManager &manager);

        /**
         * @brief Returns a dummy BLE event handle
         * @url https://switchbrew.org/wiki/BTM_services#GetBleEvent (0x9)
         */
        Result GetBleEvent(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response);

        /**
         * @brief Returns a dummy LE HID device handle
         * @url https://switchbrew.org/wiki/BTM_services#GetLeHidDeviceHandle (0xA)
         */
        Result GetLeHidDeviceHandle(type::KSession &session, ipc::IpcRequest &request, ipc::IpcResponse &response);

        SERVICE_DECL(
            SFUNC(0x9, IBluetoothUser, GetBleEvent),
            SFUNC(0xA, IBluetoothUser, GetLeHidDeviceHandle)
        )
    };
}
