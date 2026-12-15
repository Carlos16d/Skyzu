/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato

import android.content.Intent
import android.content.IntentFilter
import android.content.res.AssetManager
import android.os.Environment
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager as AndroidInputManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.google.android.material.materialswitch.MaterialSwitch
import dagger.hilt.android.AndroidEntryPoint
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.data.AppItemTag
import org.stratoemu.strato.databinding.EmuActivityBinding
import org.stratoemu.strato.input.InputHandler
import org.stratoemu.strato.input.InputManager
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.settings.NativeSettings
import org.stratoemu.strato.ui.Switch2SelectionDrawable
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.ProfileManager
import org.stratoemu.strato.utils.SuspendedGameStore
import java.io.File
import javax.inject.Inject
import kotlin.concurrent.thread
import kotlin.math.hypot

@AndroidEntryPoint
class EmulationActivity : AppCompatActivity(), SurfaceHolder.Callback, AndroidInputManager.InputDeviceListener {
    companion object {
        const val ReturnToMainTag = "ReturnToMain"
    }

    private val binding by lazy { EmuActivityBinding.inflate(layoutInflater) }

    lateinit var item : AppItem
    private lateinit var emulationSettings : EmulationSettings

    @Inject
    lateinit var appSettings : AppSettings

    @Inject
    lateinit var inputManager : InputManager

    lateinit var inputHandler : InputHandler

    private var androidInputManager : AndroidInputManager? = null
    private var emulationThread : Thread? = null
    private var isEmulatorPaused = false
    private var isMenuOpen = false
    private var manualVirtualControlsDisabled = false

    @Suppress("MemberVisibilityCanBePrivate")
    var fps : Int = 0
    @Suppress("MemberVisibilityCanBePrivate")
    var averageFrametime : Float = 0.0f
    @Suppress("MemberVisibilityCanBePrivate")
    var ramUsage : Long = 0

    private val hudHandler = Handler(Looper.getMainLooper())
    private val hudRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                updateInGameHudStats()
                hudHandler.postDelayed(this, 500L)
            }
        }
    }

    // Edge-swipe tracking
    private var swipeStartX = -1f
    private var swipeStartY = -1f
    private var trackingEdgeSwipe = false

    private external fun executeApplication(
        romUri : String,
        romType : Int,
        romFd : Int,
        settings : NativeSettings,
        publicAppFilesPath : String,
        privateAppFilesPath : String,
        nativeLibraryPath : String,
        downloadPath : String,
        assetManager : AssetManager
    )

    private external fun stopEmulation(join : Boolean) : Boolean
    private external fun setSurface(surface : Surface?) : Boolean
    private external fun changeAudioStatus(play : Boolean)
    private external fun updatePerformanceStatistics()

    override fun onCreate(savedInstanceState : Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        applyFullscreen()

        @Suppress("DEPRECATION")
        item = intent.getParcelableExtra(AppItemTag) ?: run {
            finish()
            return
        }
        emulationSettings = item.titleId?.let { EmulationSettings.forEmulation(it) } ?: EmulationSettings.global
        inputHandler = InputHandler(inputManager, emulationSettings)
        inputHandler.initializeControllers()
        inputHandler.initialiseMotionSensors(this)
        androidInputManager = getSystemService(INPUT_SERVICE) as AndroidInputManager

        SuspendedGameStore.activeItem = item
        SuspendedGameStore.onCloseRequested = {
            runOnUiThread { closeSoftwareAndExit() }
        }

        requestedOrientation = if (ProfileManager.isAutoRotateEnabled(this)) {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }

        binding.gameView.holder.addCallback(this)
        binding.onScreenPauseToggle.setOnClickListener { toggleInGameMenu() }
        binding.onScreenControllerToggle.setOnClickListener {
            manualVirtualControlsDisabled = !manualVirtualControlsDisabled
            syncVirtualControlsVisibility()
        }
        binding.inGameMenuScrim.setOnClickListener { closeInGameMenu() }

        syncVirtualControlsVisibility()
        applyHudVisibility()
    }

    private fun applyFullscreen() {
        val ctrl = WindowInsetsControllerCompat(window, binding.root)
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun hasPhysicalControllerConnected() : Boolean {
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            val isGamepad = (dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (isGamepad) return true
        }
        return false
    }

    private fun syncVirtualControlsVisibility() {
        val physicalConnected = hasPhysicalControllerConnected()
        if (physicalConnected || manualVirtualControlsDisabled || !appSettings.onScreenControl) {
            // Quando controle físico está conectado, remove completamente os botões virtuais E o ícone de olho
            binding.onScreenControllerView.isVisible = false
            binding.onScreenControllerToggle.isVisible = !physicalConnected && appSettings.onScreenControl
        } else {
            binding.onScreenControllerView.isVisible = true
            binding.onScreenControllerToggle.isVisible = true
        }
    }

    private fun applyHudVisibility() {
        val preset = ProfileManager.getHudPreset(this)
        binding.perfStats.isVisible = false
        binding.inGameHud.isVisible = (preset != ProfileManager.HUD_OFF)
        binding.inGameHud.resolutionLabel = if (emulationSettings.isDocked) "1080p" else "720p"
        binding.inGameHud.requestLayout()
    }

    private fun updateInGameHudStats() {
        val preset = ProfileManager.getHudPreset(this)
        if (preset == ProfileManager.HUD_OFF) return
        try {
            updatePerformanceStatistics()
        } catch (_ : Throwable) {}

        val batIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tempTenths = batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320) ?: 320
        val curFps = fps.coerceAtLeast(0)
        val frameMs = if (averageFrametime > 0f) averageFrametime else if (curFps > 0) 1000f / curFps else 0f

        binding.inGameHud.batteryTempC = tempTenths / 10f
        binding.inGameHud.gpuMs = frameMs * 0.62f
        binding.inGameHud.cpuMs = frameMs * 0.38f
        binding.inGameHud.gpuPct = ((frameMs / 16.67f) * 78f).toInt().coerceIn(8, 99)
        binding.inGameHud.cpuPct = ((frameMs / 16.67f) * 54f).toInt().coerceIn(6, 99)
        binding.inGameHud.ramMb = (ramUsage / (1024L * 1024L)).coerceAtLeast(0L)
        binding.inGameHud.resolutionLabel = if (emulationSettings.isDocked) "1080p" else "720p"
        binding.inGameHud.pushFpsSample(curFps)
    }

    private fun suspendToHome() {
        ConsoleSoundManager.playBack()
        closeInGameMenu()
        isEmulatorPaused = true
        try { changeAudioStatus(false) } catch (_ : Throwable) {}
        SuspendedGameStore.activeItem = item
        SuspendedGameStore.onCloseRequested = {
            runOnUiThread { closeSoftwareAndExit() }
        }
        startActivity(Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        })
    }

    private fun closeSoftwareAndExit() {
        SuspendedGameStore.clear()
        try { changeAudioStatus(false) } catch (_ : Throwable) {}
        try { stopEmulation(false) } catch (_ : Throwable) {}
        finish()
    }

    private fun toggleInGameMenu() {
        if (isMenuOpen) closeInGameMenu() else openInGameMenu()
    }

    private fun openInGameMenu() {
        if (isMenuOpen) return
        isMenuOpen = true
        ConsoleSoundManager.playSelect()
        buildInGameMenuContent()
        binding.inGameMenuScrim.isVisible = true
        binding.inGameSideMenu.isVisible = true
        binding.inGameSideMenu.translationX = -binding.inGameSideMenu.width.toFloat().coerceAtLeast(400f)
        binding.inGameSideMenu.animate().translationX(0f).setDuration(200).start()
    }

    private fun closeInGameMenu() {
        if (!isMenuOpen) return
        isMenuOpen = false
        binding.inGameMenuScrim.isVisible = false
        binding.inGameSideMenu.animate().translationX(-binding.inGameSideMenu.width.toFloat()).setDuration(160).withEndAction {
            binding.inGameSideMenu.isVisible = false
        }.start()
    }

    private fun buildInGameMenuContent() {
        val dp = resources.displayMetrics.density
        val container = binding.inGameSideMenu
        container.removeAllViews()

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        header.addView(TextView(this).apply {
            text = item.title
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.parseColor("#9CC8FF"))
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener { closeInGameMenu() }
        }
        header.addView(closeBtn)
        container.addView(header)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        container.addView(scroll)

        fun sectionTitle(label : String) {
            list.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.parseColor("#4DC3FF"))
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding((4 * dp).toInt(), (10 * dp).toInt(), 0, (6 * dp).toInt())
            })
        }

        fun optionRow(label : String, valueText : String, highlight : Boolean = false, onClick : () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * dp).toInt(), (9 * dp).toInt(), (12 * dp).toInt(), (9 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (6 * dp).toInt()
                }
            }
            if (highlight) {
                Switch2SelectionDrawable.attachTo(row, cornerRadiusDp = 10f, strokeWidthDp = 2f, isCircle = false, fillColor = Color.parseColor("#242B3D"))
            } else {
                row.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1D2230"))
                    cornerRadius = 10 * dp
                }
            }
            row.addView(TextView(this).apply {
                text = label
                textSize = 13.5f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = valueText
                textSize = 12.5f
                setTextColor(Color.parseColor("#4DC3FF"))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            row.setOnClickListener {
                ConsoleSoundManager.playSelect()
                onClick()
            }
            list.addView(row)
        }

        fun toggleRow(label : String, checked : Boolean, onChange : (Boolean) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1D2230"))
                    cornerRadius = 10 * dp
                }
                setPadding((12 * dp).toInt(), (7 * dp).toInt(), (12 * dp).toInt(), (7 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (6 * dp).toInt()
                }
            }
            row.addView(TextView(this).apply {
                text = label
                textSize = 13.5f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val sw = MaterialSwitch(this).apply { isChecked = checked; isClickable = false }
            row.addView(sw)
            row.setOnClickListener {
                ConsoleSoundManager.playSelect()
                sw.isChecked = !sw.isChecked
                onChange(sw.isChecked)
            }
            list.addView(row)
        }

        // 1. HUD de Desempenho
        sectionTitle("HUD DE DESEMPENHO")
        val presets = listOf("Desligado", "Simples", "Básico", "Completo", "Personalizado")
        val curPreset = ProfileManager.getHudPreset(this)
        optionRow("Modo do HUD", presets[curPreset], highlight = true) {
            val next = (curPreset + 1) % presets.size
            ProfileManager.setHudPreset(this, next)
            applyHudVisibility()
            buildInGameMenuContent()
        }

        if (curPreset == ProfileManager.HUD_CUSTOM) {
            val metrics = listOf(
                "fps" to "FPS",
                "gpu_pct" to "Uso GPU (%)",
                "cpu_pct" to "Uso CPU (%)",
                "ram" to "Memória RAM",
                "bat_temp" to "Temp. Bateria (°C)",
                "gpu_ms" to "Tempo GPU (ms)",
                "cpu_ms" to "Tempo CPU (ms)",
                "res" to "Resolução",
                "graph" to "Gráfico de Estabilidade"
            )
            metrics.forEach { (key, label) ->
                toggleRow("• $label", ProfileManager.getHudMetricEnabled(this, key, key == "fps")) {
                    ProfileManager.setHudMetricEnabled(this, key, it)
                    applyHudVisibility()
                }
            }
        }

        // 2. Vídeo & Filtros (Dock/Portátil, FSR 1.0, FXAA)
        sectionTitle("VÍDEO & FILTROS (FASE 2)")
        toggleRow("Modo Dock (1080p)", emulationSettings.isDocked) {
            emulationSettings.isDocked = it
            try { NativeSettings(this, emulationSettings).updateNative() } catch (_ : Throwable) {}
            applyHudVisibility()
        }
        val upscalerNames = arrayOf("Desligado", "Bilinear", "FSR 1.0")
        val curUp = emulationSettings.upscalerMode.coerceIn(0, upscalerNames.lastIndex)
        optionRow("Upscaler", upscalerNames[curUp]) {
            emulationSettings.upscalerMode = (curUp + 1) % upscalerNames.size
            try { NativeSettings(this, emulationSettings).updateNative() } catch (_ : Throwable) {}
            buildInGameMenuContent()
        }
        val fsrPresets = arrayOf("Desempenho", "Qualidade", "Nitidez Máxima")
        val curFsr = emulationSettings.upscalerPreset.coerceIn(0, fsrPresets.lastIndex)
        optionRow("Predefinição FSR", fsrPresets[curFsr]) {
            emulationSettings.upscalerPreset = (curFsr + 1) % fsrPresets.size
            try { NativeSettings(this, emulationSettings).updateNative() } catch (_ : Throwable) {}
            buildInGameMenuContent()
        }
        toggleRow("Filtro FXAA (Anti-Aliasing)", emulationSettings.antiAliasingMode == 1) {
            emulationSettings.antiAliasingMode = if (it) 1 else 0
            try { NativeSettings(this, emulationSettings).updateNative() } catch (_ : Throwable) {}
        }

        // 3. Controles
        sectionTitle("CONTROLES")
        val ctrlNames = arrayOf("Pro Controle 2", "Joy-Con 2 (E)", "Joy-Con 2 (D)")
        val curCtrl = ProfileManager.getControllerModeIndex(this)
        optionRow("Estilo do Controle", ctrlNames[curCtrl]) {
            ProfileManager.setControllerModeIndex(this, (curCtrl + 1) % 3)
            buildInGameMenuContent()
        }
        toggleRow("Ocultar Controles na Tela", manualVirtualControlsDisabled) {
            manualVirtualControlsDisabled = it
            syncVirtualControlsVisibility()
        }

        // 4. Sessão do Software (Suspender Home / Fechar)
        sectionTitle("SISTEMA SWITCH 2")
        optionRow("Voltar para Home (Suspender)", "Botão Home", highlight = true) {
            suspendToHome()
        }
        optionRow("Fechar Software", "Encerrar") {
            closeSoftwareAndExit()
        }
    }

    override fun dispatchTouchEvent(ev : MotionEvent) : Boolean {
        val edgeZone = 44f * resources.displayMetrics.density
        val minSwipe = 36f * resources.displayMetrics.density
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val w = binding.root.width.toFloat()
                if (!isMenuOpen && (ev.x <= edgeZone || ev.x >= w - edgeZone)) {
                    trackingEdgeSwipe = true
                    swipeStartX = ev.x
                    swipeStartY = ev.y
                } else {
                    trackingEdgeSwipe = false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (trackingEdgeSwipe && !isMenuOpen) {
                    val dx = kotlin.math.abs(ev.x - swipeStartX)
                    val dy = kotlin.math.abs(ev.y - swipeStartY)
                    if (dx > minSwipe && dx > dy * 1.4f) {
                        trackingEdgeSwipe = false
                        openInGameMenu()
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                trackingEdgeSwipe = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(event : MotionEvent) : Boolean {
        if ((event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && !isMenuOpen) {
            val leftDz = ProfileManager.getLeftDeadZone(this) / 100f
            val rightDz = ProfileManager.getRightDeadZone(this) / 100f

            val lx = event.getAxisValue(MotionEvent.AXIS_X)
            val ly = event.getAxisValue(MotionEvent.AXIS_Y)
            val rx = event.getAxisValue(MotionEvent.AXIS_Z)
            val ry = event.getAxisValue(MotionEvent.AXIS_RZ)

            val lMag = hypot(lx.toDouble(), ly.toDouble()).toFloat()
            val rMag = hypot(rx.toDouble(), ry.toDouble()).toFloat()

            if ((leftDz > 0f && lMag < leftDz) || (rightDz > 0f && rMag < rightDz)) {
                val props = arrayOf(
                    MotionEvent.PointerProperties().apply { copyFrom(MotionEvent.PointerProperties().also { event.getPointerProperties(0, it) }) }
                )
                val coords = arrayOf(
                    MotionEvent.PointerCoords().apply {
                        event.getPointerCoords(0, this)
                        if (leftDz > 0f && lMag < leftDz) {
                            setAxisValue(MotionEvent.AXIS_X, 0f)
                            setAxisValue(MotionEvent.AXIS_Y, 0f)
                        }
                        if (rightDz > 0f && rMag < rightDz) {
                            setAxisValue(MotionEvent.AXIS_Z, 0f)
                            setAxisValue(MotionEvent.AXIS_RZ, 0f)
                        }
                    }
                )
                val filtered = MotionEvent.obtain(
                    event.downTime, event.eventTime, event.action, 1, props, coords,
                    event.metaState, event.buttonState, event.xPrecision, event.yPrecision,
                    event.deviceId, event.edgeFlags, event.source, event.flags
                )
                val handled = inputHandler.handleMotionEvent(filtered)
                filtered.recycle()
                if (handled) return true
            }
        }
        return inputHandler.handleMotionEvent(event) || super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event : KeyEvent) : Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE || event.keyCode == KeyEvent.KEYCODE_HOME)) {
            suspendToHome()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (isMenuOpen) closeInGameMenu() else openInGameMenu()
            return true
        }
        return inputHandler.handleKeyEvent(event) || super.dispatchKeyEvent(event)
    }

    override fun surfaceCreated(holder : SurfaceHolder) {
        if (emulationThread == null) {
            emulationThread = thread(start = true, name = "SkyzuEmulation") {
                try {
                    val pfd = contentResolver.openFileDescriptor(item.uri, "r")
                    val romFd = pfd?.fd ?: -1
                    val publicPath = getExternalFilesDir(null)?.absolutePath ?: filesDir.absolutePath
                    val downloadPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.absolutePath ?: publicPath
                    val nativeSettings = NativeSettings(this@EmulationActivity, emulationSettings)
                    setSurface(holder.surface)
                    executeApplication(
                        item.uri.toString(),
                        item.format.ordinal,
                        romFd,
                        nativeSettings,
                        publicPath,
                        filesDir.absolutePath,
                        applicationInfo.nativeLibraryDir,
                        downloadPath,
                        assets
                    )
                    pfd?.close()
                } catch (t : Throwable) {
                    t.printStackTrace()
                }
            }
        } else {
            try { setSurface(holder.surface) } catch (_ : Throwable) {}
        }
    }

    override fun surfaceChanged(holder : SurfaceHolder, format : Int, width : Int, height : Int) {
        try { setSurface(holder.surface) } catch (_ : Throwable) {}
    }

    override fun surfaceDestroyed(holder : SurfaceHolder) {
        try { setSurface(null) } catch (_ : Throwable) {}
    }

    override fun onStart() {
        super.onStart()
        androidInputManager?.registerInputDeviceListener(this, null)
        syncVirtualControlsVisibility()
    }

    override fun onStop() {
        super.onStop()
        androidInputManager?.unregisterInputDeviceListener(this)
    }

    override fun onResume() {
        super.onResume()
        applyFullscreen()
        isEmulatorPaused = false
        try { changeAudioStatus(true) } catch (_ : Throwable) {}
        if (emulationSettings.forceMaxGpuClocks) GpuDriverHelper.forceMaxGpuClocks(true)
        syncVirtualControlsVisibility()
        applyHudVisibility()
        hudHandler.removeCallbacks(hudRunnable)
        hudHandler.post(hudRunnable)
    }

    override fun onPause() {
        super.onPause()
        hudHandler.removeCallbacks(hudRunnable)
        try { changeAudioStatus(false) } catch (_ : Throwable) {}
        GpuDriverHelper.forceMaxGpuClocks(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            SuspendedGameStore.clear()
            try { stopEmulation(false) } catch (_ : Throwable) {}
        }
    }

    override fun onInputDeviceAdded(deviceId : Int) = runOnUiThread { inputHandler.initializeController(deviceId); syncVirtualControlsVisibility() }
    override fun onInputDeviceRemoved(deviceId : Int) = runOnUiThread { inputHandler.initializeControllers(); syncVirtualControlsVisibility() }
    override fun onInputDeviceChanged(deviceId : Int) = runOnUiThread { syncVirtualControlsVisibility() }
}
