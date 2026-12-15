/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.widget.Toast
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.hardware.input.InputManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import org.stratoemu.strato.adapter.AppViewItem
import org.stratoemu.strato.adapter.GenericAdapter
import org.stratoemu.strato.adapter.LayoutType
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.data.AppItemTag
import org.stratoemu.strato.databinding.MainActivityBinding
import org.stratoemu.strato.input.ControllerActivity
import org.stratoemu.strato.loader.AppEntry
import org.stratoemu.strato.loader.LoaderResult
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.settings.SettingsActivity
import org.stratoemu.strato.ui.ConsoleMenuOverlay
import org.stratoemu.strato.ui.Switch2SelectionDrawable
import org.stratoemu.strato.utils.ContentInstaller
import org.stratoemu.strato.utils.SaveManagementUtils
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.ProfileManager
import org.stratoemu.strato.utils.SuspendedGameStore
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity(), InputManager.InputDeviceListener {

    private val binding by lazy { MainActivityBinding.inflate(layoutInflater) }

    @Inject
    lateinit var appSettings : AppSettings

    private val adapter = GenericAdapter()
    private val viewModel by viewModels<MainViewModel>()
    private var appEntries : List<AppEntry>? = null

    private var appliedThemeIndex : Int = -1
    private var selectedGameIndex : Int = 0
    private var selectedGame : AppItem? = null

    private enum class FocusZone { GAMES, DOCK, PROFILE }
    private var focusZone = FocusZone.GAMES
    private var focusedDockIndex = 0

    private var inputManager : InputManager? = null
    private var lastStickMoveTime = 0L

    private val dockLabels = listOf(
        "Controles",
        "Tela & Gráficos",
        "Drivers GPU",
        "Mods & Cheats",
        "Pasta de ROMs",
        "Atualizar Jogos",
        "Configurações"
    )

    private lateinit var dockSlots : List<FrameLayout>
    private lateinit var dockRings : List<View>

    enum class SortingOrder {
        AlphabeticalAsc,
        AlphabeticalDesc
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context : Context?, intent : Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) {
                binding.consoleBatteryPill.levelPct = (level * 100) / scale
            }
        }
    }

    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let { uri ->
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            appSettings.searchLocation = uri.toString()
            loadRoms(false)
        }
    }

    private val profileImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && ProfileManager.saveCustomPhoto(this, uri)) {
            refreshProfileUi()
        }
    }

    private var pendingPickerItem : AppItem? = null
    private var pendingPickerDone : (() -> Unit)? = null

    private val dlcPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val item = pendingPickerItem ?: return@registerForActivityResult
        val tid = item.titleId ?: return@registerForActivityResult
        val onDone = pendingPickerDone
        pendingPickerItem = null
        pendingPickerDone = null
        if (uris.isNullOrEmpty()) return@registerForActivityResult

        val progress = androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(R.string.installing_package)
            .setCancelable(false)
            .show()

        Thread {
            var updates = 0
            var dlc = 0
            var failures = 0
            var firstError : String? = null
            for (uri in uris) {
                val res = ContentInstaller.installUpdate(applicationContext, tid, uri)
                if (res.success) {
                    updates += res.updates
                    dlc += res.dlc
                } else {
                    failures++
                    if (firstError == null) firstError = res.error
                }
            }
            runOnUiThread {
                progress.dismiss()
                if (failures == 0) {
                    Toast.makeText(this, getString(R.string.package_installed_details, updates, dlc), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, getString(R.string.package_install_partial, updates, dlc, failures, firstError ?: ""), Toast.LENGTH_LONG).show()
                }
                onDone?.invoke()
            }
        }.start()
    }

    private val modPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val item = pendingPickerItem ?: return@registerForActivityResult
        val tid = item.titleId ?: return@registerForActivityResult
        val onDone = pendingPickerDone
        pendingPickerItem = null
        pendingPickerDone = null
        if (uris.isNullOrEmpty()) return@registerForActivityResult

        val progress = androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(R.string.installing_package)
            .setCancelable(false)
            .show()

        Thread {
            var installed = 0
            for (uri in uris) {
                if (ContentInstaller.installMod(applicationContext, tid, uri)) installed++
            }
            runOnUiThread {
                progress.dismiss()
                if (installed > 0) {
                    Toast.makeText(this, getString(R.string.mods_installed_count, installed), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.package_install_failed, Toast.LENGTH_SHORT).show()
                }
                onDone?.invoke()
            }
        }.start()
    }

    private val saveImportPicker = SaveManagementUtils.registerDocumentPicker(this) {
        pendingPickerDone?.invoke()
        pendingPickerDone = null
    }

    private val saveExportLauncher = SaveManagementUtils.registerStartForResultExportSave(this)

    private val gameOptionsCallbacks = object : ConsoleMenuOverlay.GameOptionsCallbacks {
        override fun onLaunchGame(item : AppItem) {
            if (item.loaderResult == LoaderResult.Success) {
                val intent = Intent(this@MainActivity, EmulationActivity::class.java).apply {
                    putExtra(AppItemTag, item)
                    putExtra(EmulationActivity.ReturnToMainTag, true)
                    if (SuspendedGameStore.isPlaying(item)) {
                        addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    }
                }
                startActivity(intent)
            }
        }

        override fun onOpenGameSettings(item : AppItem) {
            if (item.loaderResult == LoaderResult.Success) {
                settingsCallback.launch(Intent(this@MainActivity, SettingsActivity::class.java).apply {
                    putExtra(AppItemTag, item)
                })
            }
        }

        override fun onPickDlcUpdate(item : AppItem, onDone : () -> Unit) {
            pendingPickerItem = item
            pendingPickerDone = onDone
            dlcPicker.launch(arrayOf("*/*"))
        }

        override fun onPickMod(item : AppItem, onDone : () -> Unit) {
            pendingPickerItem = item
            pendingPickerDone = onDone
            modPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
        }

        override fun onImportSave(item : AppItem, onDone : () -> Unit) {
            pendingPickerDone = onDone
            SaveManagementUtils.importSave(saveImportPicker)
        }

        override fun onExportSave(item : AppItem) {
            val tid = item.titleId ?: return
            val ver = ContentInstaller.getInstalledVersion(this@MainActivity, tid)?.takeIf { it.isNotBlank() } ?: item.version ?: ""
            SaveManagementUtils.exportSave(this@MainActivity, saveExportLauncher, tid, "${item.title} (v$ver) [$tid]")
        }

        override fun onPinShortcut(item : AppItem) {
            val shortcutManager = getSystemService(ShortcutManager::class.java)
            if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported) {
                val intent = Intent(this@MainActivity, EmulationActivity::class.java).apply {
                    data = item.uri
                    action = Intent.ACTION_VIEW
                }
                val info = ShortcutInfo.Builder(this@MainActivity, item.title)
                    .setShortLabel(item.title)
                    .setActivity(ComponentName(this@MainActivity, EmulationActivity::class.java))
                    .setIcon(Icon.createWithAdaptiveBitmap(item.bitmapIcon))
                    .setIntent(intent)
                    .build()
                shortcutManager.requestPinShortcut(info, null)
            } else {
                Toast.makeText(this@MainActivity, "Atalhos não suportados neste launcher", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val settingsCallback = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (appliedThemeIndex != appSettings.appTheme) {
            recreate()
            return@registerForActivityResult
        }
        if (appSettings.refreshRequired) loadRoms(false)
    }

    private fun AppItem.toViewItem() = AppViewItem(
        layoutType = LayoutType.SwitchDock,
        item = this,
        onClick = ::selectStartGame,
        onLongClick = ::selectShowGameDialog,
        onSelected = ::selectConsoleItem,
        isSelectedProvider = { candidate -> focusZone == FocusZone.GAMES && selectedGame?.key() == candidate.key() }
    )

    override fun onCreate(savedInstanceState : Bundle?) {
        val localSettings = AppSettings(this)
        appliedThemeIndex = localSettings.appTheme
        applySelectedTheme(appliedThemeIndex)
        applyOrientationPreference()
        super.onCreate(savedInstanceState)

        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        applySystemFullscreen()

        PreferenceManager.setDefaultValues(this, R.xml.app_preferences, false)
        PreferenceManager.setDefaultValues(this, R.xml.emulation_preferences, false)

        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager

        dockSlots = listOf(
            binding.dockSlot0, binding.dockSlot1, binding.dockSlot2,
            binding.dockSlot3, binding.dockSlot4, binding.dockSlot5, binding.dockSlot6
        )
        dockRings = listOf(
            binding.dockRing0, binding.dockRing1, binding.dockRing2,
            binding.dockRing3, binding.dockRing4, binding.dockRing5, binding.dockRing6
        )

        binding.consoleAppList.setHasFixedSize(true)
        binding.consoleAppList.itemAnimator = null
        binding.consoleAppList.adapter = adapter
        binding.consoleAppList.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)

        setupConsoleDock()
        refreshProfileUi()
        updateControllerIndicator()
        adaptToOrientation(resources.configuration.orientation)

        viewModel.stateData.observe(this, ::handleState)
        supportFragmentManager.setFragmentResultListener("appDialogClosed", this) { _, _ -> loadRoms(false) }

        if (appSettings.searchLocation.isEmpty()) {
            documentPicker.launch(null)
        } else {
            loadRoms(!appSettings.refreshRequired)
        }
    }

    private fun applyOrientationPreference() {
        requestedOrientation = if (ProfileManager.isAutoRotateEnabled(this)) {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun applySystemFullscreen() {
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun applySelectedTheme(themeIndex : Int) {
        when (themeIndex) {
            1 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.AppTheme_Gray)
            }
            2 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.AppTheme_Oled)
            }
            else -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                setTheme(R.style.AppTheme_White)
            }
        }
    }

    private fun resolveThemeOnBackground() : Int {
        val tv = TypedValue()
        return if (theme.resolveAttribute(com.google.android.material.R.attr.colorOnBackground, tv, true)) tv.data else android.graphics.Color.WHITE
    }

    private fun refreshProfileUi() {
        binding.consoleProfileName.text = ProfileManager.getUserName(this)
        ProfileManager.applyAvatar(this, binding.consoleProfileAvatar, binding.consoleProfileCard)
        val dp = resources.displayMetrics.density
        binding.consoleProfileOuterRing.cardElevation = if (ProfileManager.isIconShadowEnabled(this)) 6f * dp else 0f
        val fg = resolveThemeOnBackground()
        binding.consoleBatteryPill.strokeColor = fg
        binding.consoleWifiIcon.setColorFilter(fg)
    }

    private fun setupConsoleDock() {
        val actions = listOf<() -> Unit>(
            { ConsoleMenuOverlay.showControllersScreen(this) { updateControllerIndicator() } },
            { ConsoleMenuOverlay.showDisplayGraphicsScreen(this) { applyOrientationPreference() } },
            { ConsoleMenuOverlay.showDriversScreen(this) },
            { ConsoleMenuOverlay.showModsCheatsScreen(this, selectedGame) },
            { documentPicker.launch(null) },
            { loadRoms(false) },
            {
                ConsoleMenuOverlay.showSettingsHubScreen(
                    context = this,
                    onThemeChanged = { recreate() },
                    onOrientationChanged = { applyOrientationPreference() },
                    onPickRomFolder = { documentPicker.launch(null) },
                    onOpenAdvanced = { settingsCallback.launch(Intent(this, SettingsActivity::class.java)) }
                )
            }
        )

        val buttons = listOf(
            binding.dockBtnControllers, binding.dockBtnDisplay, binding.dockBtnDrivers,
            binding.dockBtnMods, binding.dockBtnFolder, binding.dockBtnRefresh, binding.dockBtnSettings
        )

        dockSlots.forEachIndexed { idx, slot ->
            val trigger = {
                focusZone = FocusZone.DOCK
                updateDockHighlight(idx, animate = true)
                ConsoleSoundManager.playSelect()
                actions[idx].invoke()
            }
            slot.setOnClickListener { trigger() }
            buttons[idx].setOnClickListener { trigger() }
        }

        binding.profileButton.setOnClickListener {
            ConsoleSoundManager.playSelect()
            ConsoleMenuOverlay.showProfileScreen(
                context = this,
                onPickGallery = { profileImagePicker.launch("image/*") },
                onProfileUpdated = { refreshProfileUi() }
            )
        }

        binding.consoleControllerStatus.setOnClickListener {
            ConsoleSoundManager.playSelect()
            val next = (ProfileManager.getControllerModeIndex(this) + 1) % 3
            ProfileManager.setControllerModeIndex(this, next)
            updateControllerIndicator()
            binding.consoleControllerIcon.animate().scaleX(1.22f).scaleY(1.22f).setDuration(110).withEndAction {
                binding.consoleControllerIcon.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }.start()
        }
        binding.consoleControllerStatus.setOnLongClickListener {
            ConsoleSoundManager.playSelect()
            ConsoleMenuOverlay.showControllersScreen(this) { updateControllerIndicator() }
            true
        }

        binding.consoleHintOptions.setOnClickListener {
            selectedGame?.let {
                ConsoleSoundManager.playSelect()
                selectShowGameDialog(it)
            }
        }
        binding.consoleHintClose.setOnClickListener {
            selectedGame?.let {
                if (SuspendedGameStore.isPlaying(it)) {
                    ConsoleSoundManager.playSelect()
                    promptCloseSuspendedSoftware(it)
                }
            }
        }
        binding.consoleHintLaunch.setOnClickListener {
            selectedGame?.let {
                ConsoleSoundManager.playLaunch()
                selectStartGame(it)
            }
        }

        updateDockHighlight(0, animate = false)
    }

    private fun updateDockHighlight(index : Int, animate : Boolean) {
        focusedDockIndex = index.coerceIn(0, dockSlots.lastIndex)
        val newLabel = if (focusZone == FocusZone.DOCK) dockLabels[focusedDockIndex] else ""
        if (binding.consoleDockLabel.text != newLabel) {
            binding.consoleDockLabel.text = newLabel
            if (animate && newLabel.isNotEmpty()) {
                binding.consoleDockLabel.alpha = 0f
                binding.consoleDockLabel.translationY = 6f
                binding.consoleDockLabel.animate().alpha(1f).translationY(0f).setDuration(160).start()
            }
        }

        val dockButtons = listOf(
            binding.dockBtnControllers, binding.dockBtnDisplay, binding.dockBtnDrivers,
            binding.dockBtnMods, binding.dockBtnFolder, binding.dockBtnRefresh, binding.dockBtnSettings
        )
        val dp = resources.displayMetrics.density

        dockSlots.forEachIndexed { i, slot ->
            val active = (focusZone == FocusZone.DOCK && i == focusedDockIndex)
            val ring = dockRings[i]
            ring.isVisible = active
            if (active) {
                Switch2SelectionDrawable.attachTo(ring, cornerRadiusDp = 24f, strokeWidthDp = 3f, isCircle = true)
            } else {
                Switch2SelectionDrawable.clearFrom(ring, null)
            }

            val targetScale = if (active) 1.22f else 1.0f
            val targetY = if (active) -4f * dp else 0f
            slot.animate().cancel()
            if (animate) {
                slot.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .translationY(targetY)
                    .setDuration(180)
                    .setInterpolator(OvershootInterpolator(2.0f))
                    .start()

                val btn = dockButtons.getOrNull(i)
                if (active && btn != null) {
                    btn.animate().cancel()
                    when (i) {
                        5 -> btn.animate().rotationBy(360f).setDuration(420).start()
                        6 -> btn.animate().rotation(45f).setDuration(220).setInterpolator(OvershootInterpolator(1.8f)).start()
                        else -> {
                            btn.rotation = -10f
                            btn.animate().rotation(0f).setDuration(240).setInterpolator(OvershootInterpolator(2.2f)).start()
                        }
                    }
                } else if (btn != null) {
                    btn.animate().rotation(0f).setDuration(140).start()
                }
            } else {
                slot.scaleX = targetScale
                slot.scaleY = targetScale
                slot.translationY = targetY
            }
        }
    }

    private fun refreshActiveSoftwareHints(appItem : AppItem? = selectedGame) {
        val playing = SuspendedGameStore.isPlaying(appItem)
        binding.consoleHintClose.isVisible = playing
        binding.consoleHintLaunch.text = if (playing) "A Continuar" else "A Iniciar"
    }

    private fun promptCloseSuspendedSoftware(item : AppItem) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Fechar o software em uso?")
            .setMessage("Deseja encerrar \"${item.title}\"? Progresso não salvo será perdido.")
            .setPositiveButton("Fechar") { _, _ ->
                ConsoleSoundManager.playBack()
                SuspendedGameStore.requestCloseActive()
                adapter.notifyDataSetChanged()
                refreshActiveSoftwareHints()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun selectConsoleItem(appItem : AppItem) {
        val oldKey = selectedGame?.key()
        selectedGame = appItem
        binding.consoleSelectedTitle.text = appItem.title
        refreshActiveSoftwareHints(appItem)

        val items = adapter.currentItems
        for (i in items.indices) {
            val item = items[i] as? AppViewItem ?: continue
            if (item.key() == appItem.key()) {
                selectedGameIndex = i
                adapter.notifyItemChanged(i)
                binding.consoleAppList.smoothScrollToPosition(i)
            } else if (item.key() == oldKey) {
                adapter.notifyItemChanged(i)
            }
        }
    }


    private fun refreshFocusVisuals() {
        val isProfile = focusZone == FocusZone.PROFILE
        if (isProfile) {
            Switch2SelectionDrawable.attachTo(binding.profileButton, cornerRadiusDp = 24f, strokeWidthDp = 2.8f, isCircle = false)
        } else {
            Switch2SelectionDrawable.clearFrom(binding.profileButton, null)
        }
        binding.consoleProfileCard.strokeWidth = 0
        binding.consoleProfileCard.animate().scaleX(if (isProfile) 1.12f else 1.0f).scaleY(if (isProfile) 1.12f else 1.0f).setDuration(150).setInterpolator(OvershootInterpolator(1.8f)).start()
        updateDockHighlight(focusedDockIndex, animate = true)
        if (selectedGameIndex in adapter.currentItems.indices) {
            adapter.notifyItemChanged(selectedGameIndex)
        }
    }


    private val repeatHandler = Handler(Looper.getMainLooper())
    private var heldKeyCode : Int = 0
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (heldKeyCode != 0) {
                handleDirectionKey(heldKeyCode)
                repeatHandler.postDelayed(this, 105L)
            }
        }
    }

    private fun startHoldRepeat(keyCode : Int) {
        if (heldKeyCode == keyCode) return
        stopHoldRepeat()
        heldKeyCode = keyCode
        handleDirectionKey(keyCode)
        repeatHandler.postDelayed(repeatRunnable, 260L)
    }

    private fun stopHoldRepeat() {
        heldKeyCode = 0
        repeatHandler.removeCallbacks(repeatRunnable)
    }

    override fun onKeyUp(keyCode : Int, event : KeyEvent?) : Boolean {
        if (keyCode == heldKeyCode) stopHoldRepeat()
        return super.onKeyUp(keyCode, event)
    }

    override fun onGenericMotionEvent(event : MotionEvent?) : Boolean {
        if (event != null && (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && event.action == MotionEvent.ACTION_MOVE) {
            val axisX = event.getAxisValue(MotionEvent.AXIS_X)
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val axisY = event.getAxisValue(MotionEvent.AXIS_Y)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)

            val dx = if (kotlin.math.abs(hatX) > 0.5f) hatX else axisX
            val dy = if (kotlin.math.abs(hatY) > 0.5f) hatY else axisY

            when {
                dx < -0.55f -> { startHoldRepeat(KeyEvent.KEYCODE_DPAD_LEFT); return true }
                dx > 0.55f -> { startHoldRepeat(KeyEvent.KEYCODE_DPAD_RIGHT); return true }
                dy < -0.55f -> { startHoldRepeat(KeyEvent.KEYCODE_DPAD_UP); return true }
                dy > 0.55f -> { startHoldRepeat(KeyEvent.KEYCODE_DPAD_DOWN); return true }
                else -> stopHoldRepeat()
            }
        }
        return super.onGenericMotionEvent(event)
    }

    private fun handleDirectionKey(keyCode : Int) : Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (focusZone == FocusZone.DOCK) {
                    val next = (focusedDockIndex - 1).coerceAtLeast(0)
                    if (next != focusedDockIndex) {
                        ConsoleSoundManager.playMove()
                        updateDockHighlight(next, animate = true)
                    }
                    return true
                } else if (focusZone == FocusZone.GAMES && adapter.currentItems.isNotEmpty()) {
                    val next = (selectedGameIndex - 1).coerceAtLeast(0)
                    if (next != selectedGameIndex) {
                        ConsoleSoundManager.playMove()
                        (adapter.currentItems[next] as? AppViewItem)?.let { selectConsoleItem(it.item) }
                    }
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focusZone == FocusZone.DOCK) {
                    val next = (focusedDockIndex + 1).coerceAtMost(dockSlots.lastIndex)
                    if (next != focusedDockIndex) {
                        ConsoleSoundManager.playMove()
                        updateDockHighlight(next, animate = true)
                    }
                    return true
                } else if (focusZone == FocusZone.GAMES && adapter.currentItems.isNotEmpty()) {
                    val next = (selectedGameIndex + 1).coerceAtMost(adapter.currentItems.lastIndex)
                    if (next != selectedGameIndex) {
                        ConsoleSoundManager.playMove()
                        (adapter.currentItems[next] as? AppViewItem)?.let { selectConsoleItem(it.item) }
                    }
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (focusZone == FocusZone.PROFILE) {
                    focusZone = FocusZone.GAMES
                    ConsoleSoundManager.playMove()
                    refreshFocusVisuals()
                    return true
                } else if (focusZone == FocusZone.GAMES) {
                    focusZone = FocusZone.DOCK
                    ConsoleSoundManager.playMove()
                    refreshFocusVisuals()
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (focusZone == FocusZone.DOCK) {
                    focusZone = FocusZone.GAMES
                    ConsoleSoundManager.playMove()
                    refreshFocusVisuals()
                    return true
                } else if (focusZone == FocusZone.GAMES) {
                    focusZone = FocusZone.PROFILE
                    ConsoleSoundManager.playMove()
                    refreshFocusVisuals()
                    return true
                }
            }
        }
        return false
    }

    override fun onKeyDown(keyCode : Int, event : KeyEvent?) : Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return handleDirectionKey(keyCode)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                when (focusZone) {
                    FocusZone.DOCK -> {
                        dockSlots[focusedDockIndex].performClick()
                        return true
                    }
                    FocusZone.PROFILE -> {
                        binding.profileButton.performClick()
                        return true
                    }
                    FocusZone.GAMES -> {
                        selectedGame?.let {
                            ConsoleSoundManager.playLaunch()
                            selectStartGame(it)
                            return true
                        }
                    }
                }
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (focusZone != FocusZone.GAMES) {
                    focusZone = FocusZone.GAMES
                    refreshFocusVisuals()
                    ConsoleSoundManager.playBack()
                    return true
                }
            }
            KeyEvent.KEYCODE_BUTTON_X -> {
                selectedGame?.let {
                    ConsoleSoundManager.playSelect()
                    if (SuspendedGameStore.isPlaying(it)) {
                        promptCloseSuspendedSoftware(it)
                    } else {
                        selectShowGameDialog(it)
                    }
                    return true
                }
            }
            KeyEvent.KEYCODE_BUTTON_START -> {
                selectedGame?.let {
                    ConsoleSoundManager.playSelect()
                    selectShowGameDialog(it)
                    return true
                }
            }
            KeyEvent.KEYCODE_BUTTON_Y -> {
                ConsoleSoundManager.playSelect()
                ConsoleMenuOverlay.showModsCheatsScreen(this, selectedGame)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun adaptToOrientation(orientation : Int) {
        val isPortrait = orientation == Configuration.ORIENTATION_PORTRAIT
        binding.consoleHintOptions.isVisible = !isPortrait
        val padH = ((if (isPortrait) 16 else 36) * resources.displayMetrics.density).toInt()
        binding.consoleAppList.setPadding(padH, binding.consoleAppList.paddingTop, padH, binding.consoleAppList.paddingBottom)
    }

    override fun onConfigurationChanged(newConfig : Configuration) {
        super.onConfigurationChanged(newConfig)
        adaptToOrientation(newConfig.orientation)
        applySystemFullscreen()
    }

    private fun updateControllerIndicator() {
        val mode = ProfileManager.getControllerModeIndex(this)
        val iconRes = when (mode) {
            1 -> R.drawable.ic_controller_joycon_l
            2 -> R.drawable.ic_controller_joycon_r
            else -> {
                var hasGamepad = false
                for (id in InputDevice.getDeviceIds()) {
                    val dev = InputDevice.getDevice(id) ?: continue
                    if ((dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                        (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
                        hasGamepad = true
                        break
                    }
                }
                if (hasGamepad) R.drawable.ic_controller_pro else R.drawable.ic_controller_handheld
            }
        }
        binding.consoleControllerIcon.setImageResource(iconRes)
    }

    override fun onInputDeviceAdded(deviceId : Int) = updateControllerIndicator()
    override fun onInputDeviceRemoved(deviceId : Int) = updateControllerIndicator()
    override fun onInputDeviceChanged(deviceId : Int) = updateControllerIndicator()

    private fun getAppItems() = mutableListOf<AppViewItem>().apply {
        appEntries?.let { entries ->
            sortGameList(entries.toList()).forEach { entry ->
                add(AppItem(entry).toViewItem())
            }
        }
    }

    private fun sortGameList(gameList : List<AppEntry>) : List<AppEntry> {
        val sortedApps : MutableList<AppEntry> = mutableListOf()
        gameList.forEach { entry ->
            if (!appSettings.filterInvalidFiles || entry.loaderResult != LoaderResult.ParsingError)
                sortedApps.add(entry)
        }
        when (appSettings.sortAppsBy) {
            SortingOrder.AlphabeticalAsc.ordinal -> sortedApps.sortBy { it.name }
            SortingOrder.AlphabeticalDesc.ordinal -> sortedApps.sortByDescending { it.name }
        }
        return sortedApps
    }

    private fun handleState(state : MainState) = when (state) {
        MainState.Loading -> binding.consoleEmptyText.apply {
            isVisible = true
            text = getString(R.string.searching_roms)
        }
        is MainState.Loaded -> {
            appEntries = state.items
            populateAdapter()
        }
        is MainState.Error -> Snackbar.make(findViewById(android.R.id.content), getString(R.string.error) + ": ${state.ex.localizedMessage}", Snackbar.LENGTH_SHORT).show()
    }

    private fun selectStartGame(appItem : AppItem) {
        if (appSettings.selectAction) {
            ConsoleMenuOverlay.showGameOptionsScreen(this, appItem, gameOptionsCallbacks)
        } else if (appItem.loaderResult == LoaderResult.Success) {
            startActivity(Intent(this, EmulationActivity::class.java).apply {
                putExtra(AppItemTag, appItem)
                putExtra(EmulationActivity.ReturnToMainTag, true)
                if (SuspendedGameStore.isPlaying(appItem)) {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
            })
        }
    }

    private fun selectShowGameDialog(appItem : AppItem) {
        ConsoleMenuOverlay.showGameOptionsScreen(this, appItem, gameOptionsCallbacks)
    }

    private fun loadRoms(loadFromFile : Boolean) {
        viewModel.loadRoms(this, loadFromFile, Uri.parse(appSettings.searchLocation), EmulationSettings.global.systemLanguage)
        appSettings.refreshRequired = false
    }

    private fun populateAdapter() {
        val items = getAppItems()
        val isEmpty = items.isEmpty()
        binding.consoleEmptyText.isVisible = isEmpty
        if (isEmpty) binding.consoleEmptyText.text = getString(R.string.no_rom)
        adapter.setItems(items)

        if (!isEmpty) {
            val first = selectedGame ?: items.first().item
            selectConsoleItem(first)
        }
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        inputManager?.registerInputDeviceListener(this, null)
        updateControllerIndicator()
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(batteryReceiver)
        inputManager?.unregisterInputDeviceListener(this)
    }

    override fun onWindowFocusChanged(hasFocus : Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemFullscreen()
    }

    override fun onResume() {
        super.onResume()
        GpuDriverHelper.forceMaxGpuClocks(false)
        applySystemFullscreen()
        applyOrientationPreference()
        refreshProfileUi()
        adapter.notifyDataSetChanged()
        refreshActiveSoftwareHints()

        if (appliedThemeIndex != appSettings.appTheme) {
            recreate()
            return
        }

        viewModel.checkRomHash(Uri.parse(appSettings.searchLocation), EmulationSettings.global.systemLanguage)
    }
}
