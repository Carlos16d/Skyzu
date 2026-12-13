/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

object ControllerAutoMapper {
    data class Result(val controllerId : Int, val activated : Boolean)

    /**
     * How the face buttons of the gamepad are matched with the ones of the Switch
     */
    enum class FaceLayout(val value : Int) {
        Direct(0), //!< Padrão: A é A, B é B, X é X e Y é Y (padrão Xbox)
        Swapped(1); //!< Inverte: A vira B, X vira Y (padrão Nintendo/PlayStation)

        companion object {
            fun fromValue(value : Int) = values().firstOrNull { it.value == value } ?: Direct
        }
    }

    private const val MaxControllers = 8
    private const val PressThreshold = 0.5f
    private const val StickMinimum = -0.5f

    /**
     * @return If the device is something that can be mapped like a gamepad
     */
    fun isGamepad(device : InputDevice?) : Boolean {
        if (device == null || device.isVirtual)
            return false

        // FIX: Ignore uinput virtual nodes that cause ghost controllers
        if (device.name?.contains("uinput", ignoreCase = true) == true)
            return false

        val sources = device.sources
        return (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    fun connectedGamepads() : List<InputDevice> {
        val gamepads = mutableListOf<InputDevice>()
        for (deviceId in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(deviceId)
            if (device != null && isGamepad(device))
                gamepads.add(device)
        }
        return gamepads
    }

    fun hasMapping(inputManager : InputManager, descriptor : String) : Boolean = inputManager.eventMap.keys.any { it?.descriptor == descriptor }

    fun autoMapConnected(inputManager : InputManager, layout : FaceLayout) : List<Result> {
        val results = mutableListOf<Result>()
        var changed = false
        for (device in connectedGamepads()) {
            val oldSize = inputManager.eventMap.size
            autoMap(inputManager, device, layout, preserveExisting = true)?.let {
                results.add(it)
                changed = changed || it.activated || inputManager.eventMap.size != oldSize
            }
        }

        if (changed)
            inputManager.syncFile()
        return results
    }

    fun mappedControllerIds(inputManager : InputManager, descriptor : String) : Set<Int> =
        inputManager.eventMap.entries.mapNotNull { (host, guest) ->
            if (host?.descriptor == descriptor) guest?.id else null
        }.toSet()

    fun autoMap(
        inputManager : InputManager,
        device : InputDevice,
        layout : FaceLayout,
        controllerId : Int? = null,
        preserveExisting : Boolean = false
    ) : Result? {
        val descriptor = device.descriptor
        val existingIds = mappedControllerIds(inputManager, descriptor)
        if (preserveExisting && existingIds.size > 1)
            return null

        val id : Int
        if (controllerId != null) {
            id = controllerId
            if (!preserveExisting)
                inputManager.eventMap.entries.removeAll { (host, guest) -> guest?.id == id || host?.descriptor == descriptor }
        } else if (preserveExisting && existingIds.size == 1) {
            id = existingIds.single()
        } else {
            val activeDescriptors = connectedGamepads().map { it.descriptor }.toSet() - descriptor
            id = pickController(inputManager.controllers, inputManager.eventMap, activeDescriptors) ?: return null
        }

        val previous = inputManager.controllers[id] ?: return null
        var activated = false
        if (previous.type == ControllerType.None) {
            val controller = if (id == 0) HandheldController(id) else ProController(id)
            controller.rumbleDeviceDescriptor = previous.rumbleDeviceDescriptor
            controller.rumbleDeviceName = previous.rumbleDeviceName
            inputManager.controllers[id] = controller
            activated = true
        }

        writeMapping(inputManager.eventMap, device.descriptor, device.vendorId, AxisInfo(device), id, inputManager.controllers[id]!!.type, layout, preserveExisting)
        return Result(id, activated)
    }

    private fun isTaken(eventMap : Map<HostEvent?, GuestEvent?>, id : Int, activeDescriptors : Set<String>) : Boolean =
        eventMap.any { (host, guest) -> guest != null && guest.id == id && host != null && activeDescriptors.contains(host.descriptor) }

    internal fun pickController(controllers : Map<Int, Controller>, eventMap : Map<HostEvent?, GuestEvent?>, activeDescriptors : Set<String>) : Int? {
        for (id in 0 until MaxControllers) {
            val type = controllers[id]?.type
            if ((type == ControllerType.ProController || type == ControllerType.HandheldProController) && !isTaken(eventMap, id, activeDescriptors))
                return id
        }
        for (id in 0 until MaxControllers) {
            if (controllers[id]?.type == ControllerType.None && !isTaken(eventMap, id, activeDescriptors))
                return id
        }
        return null
    }

    internal class AxisInfo(private val minimums : Map<Int, Float>) {
        constructor(device : InputDevice) : this(HashMap<Int, Float>().also { minimums ->
            for (range in device.motionRanges) {
                if ((range.source and InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && !minimums.containsKey(range.axis))
                    minimums[range.axis] = range.min
            }
        })

        fun has(axis : Int) = minimums.containsKey(axis)
        fun hasBoth(first : Int, second : Int) = has(first) && has(second)
        fun isBipolar(axis : Int) = (minimums[axis] ?: 0f) <= StickMinimum
    }

    internal fun writeMapping(
        eventMap : MutableMap<HostEvent?, GuestEvent?>,
        descriptor : String,
        vendor : Int,
        axes : AxisInfo,
        id : Int,
        type : ControllerType,
        layout : FaceLayout,
        preserveExisting : Boolean = false
    ) {
        fun put(host : HostEvent, guest : GuestEvent) {
            if (!preserveExisting || eventMap[host] == null)
                eventMap[host] = guest
        }

        fun supports(button : ButtonId) = type.buttons.contains(button)

        fun key(keyCode : Int, button : ButtonId) {
            if (supports(button))
                put(KeyHostEvent(descriptor, keyCode), ButtonGuestEvent(id, button))
        }

        fun axisButton(axis : Int, polarity : Boolean, button : ButtonId) {
            if (supports(button))
                put(MotionHostEvent(descriptor, axis, polarity), ButtonGuestEvent(id, button, PressThreshold))
        }

        fun stickButton(keyCode : Int, stick : StickId) {
            if (type.sticks.contains(stick))
                put(KeyHostEvent(descriptor, keyCode), ButtonGuestEvent(id, stick.button))
        }

        fun stick(stick : StickId, xAxis : Int, yAxis : Int) {
            if (!type.sticks.contains(stick))
                return
            put(MotionHostEvent(descriptor, xAxis, true), AxisGuestEvent(id, stick.xAxis, true))
            put(MotionHostEvent(descriptor, xAxis, false), AxisGuestEvent(id, stick.xAxis, false))
            put(MotionHostEvent(descriptor, yAxis, false), AxisGuestEvent(id, stick.yAxis, true))
            put(MotionHostEvent(descriptor, yAxis, true), AxisGuestEvent(id, stick.yAxis, false))
        }

        // Face buttons
        val swap = (layout == FaceLayout.Swapped)
        
        key(KeyEvent.KEYCODE_BUTTON_A, if (swap) ButtonId.B else ButtonId.A)
        key(KeyEvent.KEYCODE_BUTTON_B, if (swap) ButtonId.A else ButtonId.B)
        key(KeyEvent.KEYCODE_BUTTON_X, if (swap) ButtonId.Y else ButtonId.X)
        key(KeyEvent.KEYCODE_BUTTON_Y, if (swap) ButtonId.X else ButtonId.Y)

        // Shoulder buttons, sticks buttons and the Plus/Minus buttons
        key(KeyEvent.KEYCODE_BUTTON_L1, ButtonId.L)
        key(KeyEvent.KEYCODE_BUTTON_R1, ButtonId.R)
        stickButton(KeyEvent.KEYCODE_BUTTON_THUMBL, StickId.Left)
        stickButton(KeyEvent.KEYCODE_BUTTON_THUMBR, StickId.Right)
        key(KeyEvent.KEYCODE_BUTTON_START, ButtonId.Plus)
        key(KeyEvent.KEYCODE_BUTTON_SELECT, ButtonId.Minus)

        // D-pad
        key(KeyEvent.KEYCODE_DPAD_UP, ButtonId.DpadUp)
        key(KeyEvent.KEYCODE_DPAD_DOWN, ButtonId.DpadDown)
        key(KeyEvent.KEYCODE_DPAD_LEFT, ButtonId.DpadLeft)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, ButtonId.DpadRight)
        if (axes.hasBoth(MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y)) {
            axisButton(MotionEvent.AXIS_HAT_X, true, ButtonId.DpadRight)
            axisButton(MotionEvent.AXIS_HAT_X, false, ButtonId.DpadLeft)
            axisButton(MotionEvent.AXIS_HAT_Y, false, ButtonId.DpadUp)
            axisButton(MotionEvent.AXIS_HAT_Y, true, ButtonId.DpadDown)
        }

        // Left stick
        if (axes.hasBoth(MotionEvent.AXIS_X, MotionEvent.AXIS_Y))
            stick(StickId.Left, MotionEvent.AXIS_X, MotionEvent.AXIS_Y)

        // Triggers
        var triggers : Pair<Int, Int>? = when {
            axes.hasBoth(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER) -> Pair(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER)
            axes.hasBoth(MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS) -> Pair(MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS)
            else -> null
        }

        // Right stick
        val pairs = listOf(Pair(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY), Pair(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)).filter { axes.hasBoth(it.first, it.second) }
        val rightStick = pairs.firstOrNull { axes.isBipolar(it.first) && axes.isBipolar(it.second) }
        if (triggers == null)
            triggers = pairs.firstOrNull { !axes.isBipolar(it.first) && !axes.isBipolar(it.second) }

        if (rightStick != null)
            stick(StickId.Right, rightStick.first, rightStick.second)

        if (triggers != null) {
            axisButton(triggers.first, true, ButtonId.ZL)
            axisButton(triggers.second, true, ButtonId.ZR)
        } else {
            key(KeyEvent.KEYCODE_BUTTON_L2, ButtonId.ZL)
            key(KeyEvent.KEYCODE_BUTTON_R2, ButtonId.ZR)
        }
    }
}
