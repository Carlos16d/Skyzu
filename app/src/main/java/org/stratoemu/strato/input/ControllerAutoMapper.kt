/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Creates the mapping of a gamepad by itself, so that a controller that was just connected works right away without going through the controller setup
 *
 * The conventions are the ones that Eden uses for its own auto-mapping on Android:
 * - The left stick is [MotionEvent.AXIS_X]/[MotionEvent.AXIS_Y], the right stick is [MotionEvent.AXIS_RX]/[MotionEvent.AXIS_RY] or [MotionEvent.AXIS_Z]/[MotionEvent.AXIS_RZ]
 * - ZL and ZR are the analog triggers if the gamepad has them, otherwise they are the L2 and R2 buttons
 * - The D-pad is the hat axes together with the D-pad buttons
 * - The A/B and X/Y buttons are swapped for the brands that report their buttons by position (Xbox, PlayStation, Nintendo...) so that they end up in the same place as on a Switch
 */
object ControllerAutoMapper {
    /**
     * What the result of [autoMap] means for the guest
     *
     * @param controllerId The index of the guest controller that the gamepad was mapped to
     * @param activated If the guest controller was turned on to map the gamepad, it must be initialized on the guest when the emulation is already running
     */
    data class Result(val controllerId : Int, val activated : Boolean)

    /**
     * How the face buttons of the gamepad are matched with the ones of the Switch
     */
    enum class FaceLayout(val value : Int) {
        Auto(0), //!< Swap the buttons depending on the brand of the gamepad
        Swapped(1), //!< Always swap A with B and X with Y (the physical position of the buttons is kept)
        Direct(2); //!< Never swap, A is A, B is B, X is X and Y is Y (the names of the buttons are kept)

        companion object {
            fun fromValue(value : Int) = values().firstOrNull { it.value == value } ?: Auto
        }
    }

    private const val MaxControllers = 8

    /**
     * The value at which an analog axis counts as a pressed button
     */
    private const val PressThreshold = 0.5f

    /**
     * An axis that can go this far into the negative values is a stick, the ones that can't (triggers) rest at the lowest value
     */
    private const val StickMinimum = -0.5f

    private const val VendorSony = 0x054C
    private const val VendorNintendo = 0x057E
    private const val VendorRazer = 0x1532
    private const val VendorRedMagic = 0x3537
    private const val VendorBackbone = 0x358A
    private const val VendorMicrosoft = 0x045E

    /**
     * The gamepads of these brands report A and B swapped when compared to the Switch
     */
    private val swappedAbVendors = setOf(VendorSony, VendorNintendo, VendorRazer, VendorRedMagic, VendorBackbone, VendorMicrosoft)

    /**
     * The gamepads of these brands report X and Y swapped when compared to the Switch, Nintendo isn't here because its gamepads already report X and Y like the Switch does
     */
    private val swappedXyVendors = setOf(VendorSony, VendorRazer, VendorRedMagic, VendorBackbone, VendorMicrosoft)

    /**
     * @return If the device is something that can be mapped like a gamepad
     */
    fun isGamepad(device : InputDevice?) : Boolean {
        if (device == null || device.isVirtual)
            return false

        // FIX: Ignore uinput virtual nodes (like uinput-xiaomi) that cause ghost controllers
        if (device.name?.contains("uinput", ignoreCase = true) == true)
            return false

        val sources = device.sources
        return (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    /**
     * @return Every gamepad that is connected right now
     */
    fun connectedGamepads() : List<InputDevice> {
        val gamepads = mutableListOf<InputDevice>()
        for (deviceId in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(deviceId)
            if (device != null && isGamepad(device))
                gamepads.add(device)
        }
        return gamepads
    }

    /**
     * @return If there is any mapping at all for the device with this descriptor, either made by the user or by [autoMap]
     */
    fun hasMapping(inputManager : InputManager, descriptor : String) : Boolean = inputManager.eventMap.keys.any { it?.descriptor == descriptor }

    /**
     * Maps connected gamepads and fills missing standard events without replacing existing manual choices.
     *
     * @return What happened with each gamepad that was mapped
     */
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

    /**
     * Returns the player slots that have events mapped from this Android input device.
     * A device may have more than one slot only when the user explicitly configured it that way.
     */
    fun mappedControllerIds(inputManager : InputManager, descriptor : String) : Set<Int> =
        inputManager.eventMap.entries.mapNotNull { (host, guest) ->
            if (host?.descriptor == descriptor) guest?.id else null
        }.toSet()

    /**
     * Maps a gamepad to a guest controller
     *
     * @param controllerId The guest controller to map the gamepad to, if it is null then the first controller that doesn't have a connected gamepad is used. When it isn't null the previous mapping of that controller and the gamepad is replaced, and the controller is turned on if it was off
     * @return null if there is no controller left for the gamepad
     * @note The caller is responsible for saving the changes with [InputManager.syncFile]
     */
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
            // The manual Auto-map action intentionally replaces this slot's old mapping.
            if (!preserveExisting)
                inputManager.eventMap.entries.removeAll { (host, guest) -> guest?.id == id || host?.descriptor == descriptor }
        } else if (preserveExisting && existingIds.size == 1) {
            // Complete a partial map in its existing player slot instead of silently skipping it
            // or moving the controller to another player.
            id = existingIds.single()
        } else {
            val activeDescriptors = connectedGamepads().map { it.descriptor }.toSet() - descriptor
            id = pickController(inputManager.controllers, inputManager.eventMap, activeDescriptors) ?: return null
        }

        val previous = inputManager.controllers[id] ?: return null
        var activated = false
        if (previous.type == ControllerType.None) {
            // A controller that was off is turned on as a Pro Controller (or the handheld controller for the first one), like the user would do by hand
            val controller = if (id == 0) HandheldController(id) else ProController(id)
            controller.rumbleDeviceDescriptor = previous.rumbleDeviceDescriptor
            controller.rumbleDeviceName = previous.rumbleDeviceName
            inputManager.controllers[id] = controller
            activated = true
        }

        writeMapping(inputManager.eventMap, device.descriptor, device.vendorId, AxisInfo(device), id, inputManager.controllers[id]!!.type, layout, preserveExisting)
        return Result(id, activated)
    }

    /**
     * @return A controller is taken when there is a gamepad that is connected right now and is mapped to it
     */
    private fun isTaken(eventMap : Map<HostEvent?, GuestEvent?>, id : Int, activeDescriptors : Set<String>) : Boolean =
        eventMap.any { (host, guest) -> guest != null && guest.id == id && host != null && activeDescriptors.contains(host.descriptor) }

    /**
     * @return The controller that a new gamepad should be mapped to, null if all of them are taken
     */
    internal fun pickController(controllers : Map<Int, Controller>, eventMap : Map<HostEvent?, GuestEvent?>, activeDescriptors : Set<String>) : Int? {
        // First a controller that is already turned on, only the ones that a gamepad can fully map (JoyCons are left alone since the user chose them on purpose)
        for (id in 0 until MaxControllers) {
            val type = controllers[id]?.type
            if ((type == ControllerType.ProController || type == ControllerType.HandheldProController) && !isTaken(eventMap, id, activeDescriptors))
                return id
        }

        // Then the first controller that is turned off, it will be turned on for the gamepad
        for (id in 0 until MaxControllers) {
            if (controllers[id]?.type == ControllerType.None && !isTaken(eventMap, id, activeDescriptors))
                return id
        }

        return null
    }

    /**
     * The axes of a gamepad, with the lowest value that each of them can have
     */
    internal class AxisInfo(private val minimums : Map<Int, Float>) {
        constructor(device : InputDevice) : this(HashMap<Int, Float>().also { minimums ->
            for (range in device.motionRanges) {
                if ((range.source and InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && !minimums.containsKey(range.axis))
                    minimums[range.axis] = range.min
            }
        })

        fun has(axis : Int) = minimums.containsKey(axis)

        fun hasBoth(first : Int, second : Int) = has(first) && has(second)

        /**
         * @return If the axis goes to the negative values, which makes it a stick and not a trigger
         */
        fun isBipolar(axis : Int) = (minimums[axis] ?: 0f) <= StickMinimum
    }

    /**
     * Writes the events of the gamepad to the event map, they are the same as the ones that the controller setup would create
     */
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
            // Automatic plug-and-play fills gaps but never overwrites a user's manual choice.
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
            // Android has the Y axis pointing down, so pushing the stick up (the negative values) is the positive direction on the guest
            put(MotionHostEvent(descriptor, yAxis, false), AxisGuestEvent(id, stick.yAxis, true))
            put(MotionHostEvent(descriptor, yAxis, true), AxisGuestEvent(id, stick.yAxis, false))
        }

        // Face buttons
        val swapAb = when (layout) {
            FaceLayout.Auto -> swappedAbVendors.contains(vendor)
            FaceLayout.Swapped -> true
            FaceLayout.Direct -> false
        }
        val swapXy = when (layout) {
            FaceLayout.Auto -> swappedXyVendors.contains(vendor)
            FaceLayout.Swapped -> true
            FaceLayout.Direct -> false
        }
        key(KeyEvent.KEYCODE_BUTTON_A, if (swapAb) ButtonId.B else ButtonId.A)
        key(KeyEvent.KEYCODE_BUTTON_B, if (swapAb) ButtonId.A else ButtonId.B)
        key(KeyEvent.KEYCODE_BUTTON_X, if (swapXy) ButtonId.Y else ButtonId.X)
        key(KeyEvent.KEYCODE_BUTTON_Y, if (swapXy) ButtonId.X else ButtonId.Y)

        // Shoulder buttons, sticks buttons and the Plus/Minus buttons
        key(KeyEvent.KEYCODE_BUTTON_L1, ButtonId.L)
        key(KeyEvent.KEYCODE_BUTTON_R1, ButtonId.R)
        stickButton(KeyEvent.KEYCODE_BUTTON_THUMBL, StickId.Left)
        stickButton(KeyEvent.KEYCODE_BUTTON_THUMBR, StickId.Right)
        key(KeyEvent.KEYCODE_BUTTON_START, ButtonId.Plus)
        key(KeyEvent.KEYCODE_BUTTON_SELECT, ButtonId.Minus)

        // D-pad, it is either some buttons or the hat axes depending on the gamepad so both are mapped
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

        // The triggers are the axes that Android has for them, if it doesn't then they are the other pair of axes that can't go negative (it can't be a stick)
        var triggers : Pair<Int, Int>? = when {
            axes.hasBoth(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER) -> Pair(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER)
            axes.hasBoth(MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS) -> Pair(MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS)
            else -> null
        }

        // Right stick, Eden looks for RX/RY first and then for Z/RZ. A pair that goes to the negative values is a stick, one that doesn't is a pair of triggers
        val pairs = listOf(Pair(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY), Pair(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)).filter { axes.hasBoth(it.first, it.second) }
        val rightStick = pairs.firstOrNull { axes.isBipolar(it.first) && axes.isBipolar(it.second) }
        if (triggers == null)
            triggers = pairs.firstOrNull { !axes.isBipolar(it.first) && !axes.isBipolar(it.second) }

        if (rightStick != null)
            stick(StickId.Right, rightStick.first, rightStick.second)

        if (triggers != null) {
            // With analog triggers the L2/R2 buttons are left out, a gamepad that sends both would fight with itself over the state of the button
            axisButton(triggers.first, true, ButtonId.ZL)
            axisButton(triggers.second, true, ButtonId.ZR)
        } else {
            key(KeyEvent.KEYCODE_BUTTON_L2, ButtonId.ZL)
            key(KeyEvent.KEYCODE_BUTTON_R2, ButtonId.ZR)
        }
    }
}
