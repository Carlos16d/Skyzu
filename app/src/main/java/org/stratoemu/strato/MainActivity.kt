/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.stratoemu.strato.adapter.AllSoftwareCircleViewItem
import org.stratoemu.strato.adapter.AppViewItem
import org.stratoemu.strato.adapter.GenericAdapter
import org.stratoemu.strato.adapter.GenericListItem
import org.stratoemu.strato.adapter.ImportSlotViewItem
import org.stratoemu.strato.adapter.LayoutType
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.data.AppItemTag
import org.stratoemu.strato.databinding.MainActivityBinding
import org.stratoemu.strato.loader.AppEntry
import org.stratoemu.strato.loader.LoaderResult
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.ui.ConsoleMenuOverlay
import org.stratoemu.strato.ui.Switch2ControllerArtView
import org.stratoemu.strato.ui.Switch2DockAnimator
import org.stratoemu.strato.ui.Switch2GameOptionsOverlay
import org.stratoemu.strato.ui.Switch2GroupsOverlay
import org.stratoemu.strato.ui.Switch2ImportHubOverlay
import org.stratoemu.strato.ui.Switch2UiKit
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.ContentInstaller
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.ProfileManager
import org.stratoemu.strato.utils.SaveManagementUtils
import org.stratoemu.strato.utils.Switch2CaptureHelper
import javax.inject.Inject

/**
 * Home nativa Nintendo Switch 2 para o Skyzu (org.stratoemu.strato).
 * 100% Kotlin + ViewBinding + Canvas — zero WebView, zero Compose.
 * Preserva Hilt, MainViewModel, ROMs, Keys, Firmware, Updates, DLCs, Mods, Saves, Drivers e EmulationActivity.
 */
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
    private var pendingContentGame : AppItem? = null
    private var lastFocusedDockIndex : Int = -1
    private var connectedControllerCount : Int = 0

    private enum class FocusZone { GAMES, DOCK, PROFILE }
    private var focusZone = FocusZone.GAMES
    private var focusedDockIndex = 0

    private var inputManager : InputManager? = null

    // Ordem EXATA do main_activity.xml: 0..6
    private val dockLabels = listOf(
        "Controles",
        "Tela e Gráficos",
        "Drivers GPU",
        "Traduções e Mods",
        "Álbum",
        "Importar",
        "Configurações"
    )

    private lateinit var dockSlots : List<FrameLayout>
    private lateinit var dockRings : List<View>
    private lateinit var dockButtons : List<ImageButton>
    private lateinit var ctrlLeds : List<View>

    private lateinit var saveImportPicker : ActivityResultLauncher<Array<String>>
    private lateinit var saveExportLauncher : ActivityResultLauncher<Intent>

    enum class SortingOrder {
        AlphabeticalAsc,
        AlphabeticalDesc
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context : Context?, intent : Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            if (level >= 0 && scale > 0) {
                val pct = (level * 100) / scale
                binding.consoleBatteryText.text = "$pct%"
                binding.consoleBatteryPill.levelPercent = pct
                binding.consoleBatteryPill.isCharging = charging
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

    private val wallpaperImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && ProfileManager.saveCustomWallpaper(this, uri)) {
            binding.consoleWallpaperView.refreshFromPrefs()
            Toast.makeText(this, "Papel de parede atualizado!", Toast.LENGTH_SHORT).show()
        }
    }

    private val prodKeysPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importKeyUri(uri, KeyReader.KeyType.Prod)
    }

    private val titleKeysPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importKeyUri(uri, KeyReader.KeyType.Title)
    }

    private val updateNspPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = pendingContentGame
        val tid = game?.titleId.orEmpty()
        if (uri != null && game != null && tid.isNotBlank()) {
            Toast.makeText(this, "Instalando Update/DLC...", Toast.LENGTH_SHORT).show()
            CoroutineScope(Dispatchers.IO).launch {
                val res = try {
                    ContentInstaller.installUpdate(this@MainActivity, tid, uri)
                } catch (e : Exception) {
                    ContentInstaller.InstallResult(false, 0, 0, "", e.localizedMessage ?: "Erro")
                }
                withContext(Dispatchers.Main) {
                    if (res.success) {
                        ConsoleSoundManager.playToggle(true)
                        Toast.makeText(this@MainActivity, "Instalado: ${res.updates} update(s), ${res.dlc} DLC(s)", Toast.LENGTH_SHORT).show()
                        loadRoms(false)
                    } else {
                        ConsoleSoundManager.playError()
                        Toast.makeText(this@MainActivity, "Falha: ${res.error}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private val modZipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = pendingContentGame
        val tid = game?.titleId.orEmpty()
        if (uri != null && game != null && tid.isNotBlank()) {
            Toast.makeText(this, "Instalando Mod/Cheat...", Toast.LENGTH_SHORT).show()
            CoroutineScope(Dispatchers.IO).launch {
                val ok = try {
                    ContentInstaller.installMod(this@MainActivity, tid, uri)
                } catch (_ : Exception) {
                    false
                }
                withContext(Dispatchers.Main) {
                    if (ok) {
                        ConsoleSoundManager.playToggle(true)
                        Toast.makeText(this@MainActivity, "Mod instalado em ${game.title}!", Toast.LENGTH_SHORT).show()
                    } else {
                        ConsoleSoundManager.playError()
                        Toast.makeText(this@MainActivity, "Falha ao instalar o .zip do mod", Toast.LENGTH_SHORT).show()
                    }
                }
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

    private fun importKeyUri(uri : Uri, keyType : KeyReader.KeyType) {
        val result = try {
            KeyReader.import(this, uri, keyType)
        } catch (_ : Exception) {
            KeyReader.ImportResult.InvalidKeys
        }
        if (result == KeyReader.ImportResult.Success) {
            ConsoleSoundManager.playToggle(true)
            viewModel.invalidateCache()
            if (appSettings.searchLocation.isNotEmpty()) {
                loadRoms(false)
            }
            Toast.makeText(this, "${keyType.fileName} importada! Atualizando capas...", Toast.LENGTH_SHORT).show()
        } else {
            ConsoleSoundManager.playError()
            Toast.makeText(this, "Erro ao importar ${keyType.fileName}: $result", Toast.LENGTH_LONG).show()
        }
    }

    private fun allGameItems() : List<AppItem> =
        adapter.currentItems.mapNotNull { (it as? AppViewItem)?.item }

    private fun AppItem.toViewItem() = AppViewItem(
        layoutType = LayoutType.SwitchDock,
        item = this,
        onClick = ::selectStartGame,
        onLongClick = ::selectShowGameDialog,
        onSelected = ::selectConsoleItem,
        isSelectedProvider = { candidate ->
            focusZone == FocusZone.GAMES &&
                selectedGame?.uri?.toString() == candidate.uri.toString() &&
                selectedGame?.key() == candidate.key()
        }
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
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        applySystemFullscreen()

        PreferenceManager.setDefaultValues(this, R.xml.app_preferences, false)
        PreferenceManager.setDefaultValues(this, R.xml.emulation_preferences, false)

        ConsoleSoundManager.init(this)
        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager

        saveImportPicker = SaveManagementUtils.registerDocumentPicker(this) {
            ConsoleSoundManager.playToggle(true)
            Toast.makeText(this, "Save importado com sucesso!", Toast.LENGTH_SHORT).show()
        }
        saveExportLauncher = SaveManagementUtils.registerStartForResultExportSave(this)

        dockSlots = listOf(
            binding.dockSlot0, binding.dockSlot1, binding.dockSlot2,
            binding.dockSlot3, binding.dockSlot4, binding.dockSlot5, binding.dockSlot6
        )
        dockRings = listOf(
            binding.dockRing0, binding.dockRing1, binding.dockRing2,
            binding.dockRing3, binding.dockRing4, binding.dockRing5, binding.dockRing6
        )
        dockButtons = listOf(
            binding.dockBtnControllers, binding.dockBtnDisplay, binding.dockBtnDrivers,
            binding.dockBtnMods, binding.dockBtnRefresh, binding.dockBtnFolder, binding.dockBtnSettings
        )
        ctrlLeds = listOf(
            binding.ctrlLed0, binding.ctrlLed1, binding.ctrlLed2, binding.ctrlLed3
        )

        styleHintCaps()
        styleDockPill()
        binding.consoleWallpaperView.refreshFromPrefs()

        // Garante anéis 100% circulares no avatar do perfil e em todos os 7 ícones da dock
        binding.consoleProfileRing.apply {
            isCircle = true
            strokeWidthDp = 2.8f
            showWhiteInnerRim = true
        }
        dockRings.forEach { ring ->
            (ring as? org.stratoemu.strato.ui.Switch2FocusRingView)?.apply {
                isCircle = true
                strokeWidthDp = 2.8f
                showWhiteInnerRim = true
            }
        }

        binding.consoleAppList.setHasFixedSize(true)
        binding.consoleAppList.itemAnimator = null
        binding.consoleAppList.adapter = adapter
        binding.consoleAppList.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)

        setupConsoleDock()
        refreshProfileUi()
        updateControllerIndicator(playChime = false)
        updateWifiStatus()
        adaptToOrientation(resources.configuration.orientation)

        viewModel.stateData.observe(this, ::handleState)
        supportFragmentManager.setFragmentResultListener("appDialogClosed", this) { _, _ ->
            if (appSettings.searchLocation.isNotEmpty()) loadRoms(false)
        }

        if (appSettings.searchLocation.isEmpty()) {
            populateAdapter()
        } else {
            loadRoms(!appSettings.refreshRequired)
        }
    }

    private fun styleHintCaps() {
        val p = Switch2UiKit.palette(this)
        Switch2UiKit.styleCircleCap(binding.hintOptionsCap, p.text, p.bg)
        Switch2UiKit.styleCircleCap(binding.hintStartCap, p.text, p.bg)
        binding.hintOptionsText.setTextColor(p.text)
        binding.hintStartText.setTextColor(p.text)
    }

    private fun styleDockPill() {
        val p = Switch2UiKit.palette(this)
        binding.consoleDockCard.background = GradientDrawable().apply {
            setColor(p.dockBg)
            cornerRadius = 28f * resources.displayMetrics.density
            setStroke(
                (1f * resources.displayMetrics.density).toInt().coerceAtLeast(1),
                if (p.isDark) Color.argb(30, 255, 255, 255) else Color.argb(20, 0, 0, 0)
            )
        }
    }

    private fun updateWifiStatus() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val online = try {
            val net = cm?.activeNetwork
            val caps = cm?.getNetworkCapabilities(net)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_ : Exception) {
            false
        }
        binding.consoleWifiIcon.connected = online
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
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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

    private fun refreshProfileUi() {
        binding.consoleProfileName.text = ProfileManager.getUserName(this)
        ProfileManager.applyAvatar(this, binding.consoleProfileAvatar, binding.consoleProfileCard)
    }

    private fun openImportHub() {
        Switch2ImportHubOverlay.show(
            context = this,
            gameCount = allGameItems().size,
            callbacks = object : Switch2ImportHubOverlay.Callbacks {
                override fun onPickGamesFolder() = documentPicker.launch(null)
                override fun onPickProdKeys() = prodKeysPicker.launch(arrayOf("*/*"))
                override fun onPickTitleKeys() = titleKeysPicker.launch(arrayOf("*/*"))
                override fun onImportSaveZip() = SaveManagementUtils.importSave(saveImportPicker)
                override fun onExportSavesZip() {
                    val target = selectedGame
                    if (target != null && SaveManagementUtils.saveFolderGameExists(target.titleId)) {
                        SaveManagementUtils.exportSave(
                            this@MainActivity,
                            saveExportLauncher,
                            target.titleId,
                            target.title
                        )
                    } else {
                        Toast.makeText(this@MainActivity, "Selecione um jogo com save para exportar", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    private fun openAllSoftwareGroups() {
        Switch2GroupsOverlay.show(this, allGameItems()) { game ->
            selectStartGame(game)
        }
    }

    private fun setupConsoleDock() {
        val actions = listOf<() -> Unit>(
            { ConsoleMenuOverlay.showControllersScreen(this) },
            { ConsoleMenuOverlay.showDisplayGraphicsScreen(this) { applyOrientationPreference() } },
            { ConsoleMenuOverlay.showDriversScreen(this) },
            { ConsoleMenuOverlay.showModsCheatsScreen(this, selectedGame) },
            { ConsoleMenuOverlay.showAlbumScreen(this) },
            { openImportHub() },
            {
                ConsoleMenuOverlay.showConsoleSettingsScreen(
                    context = this,
                    onThemeChanged = { recreate() },
                    onWallpaperChanged = { binding.consoleWallpaperView.refreshFromPrefs() },
                    onPickWallpaperGallery = { wallpaperImagePicker.launch("image/*") },
                    onOrientationChanged = { applyOrientationPreference() },
                    onOpenImportHub = { openImportHub() },
                    onLanguageChanged = {
                        viewModel.invalidateCache()
                        if (appSettings.searchLocation.isNotEmpty()) loadRoms(false)
                    }
                )
            }
        )

        dockSlots.forEachIndexed { idx, slot ->
            val trigger = {
                focusZone = FocusZone.DOCK
                focusedDockIndex = idx
                refreshFocusVisuals()
                ConsoleSoundManager.playSelect()
                Switch2DockAnimator.animateExecuteBurst(dockButtons[idx], idx)
                actions[idx].invoke()
            }
            slot.setOnClickListener { trigger() }
            dockButtons[idx].setOnClickListener { trigger() }
        }

        binding.consoleControllerStatus.setOnClickListener {
            focusZone = FocusZone.DOCK
            focusedDockIndex = 0
            refreshFocusVisuals()
            ConsoleSoundManager.playSelect()
            ConsoleMenuOverlay.showControllersScreen(this)
        }

        binding.profileButton.setOnClickListener {
            focusZone = FocusZone.PROFILE
            refreshFocusVisuals()
            ConsoleSoundManager.playSelect()
            ConsoleMenuOverlay.showProfileScreen(
                context = this,
                onPickGallery = { profileImagePicker.launch("image/*") },
                onProfileUpdated = { refreshProfileUi() },
                recentGames = allGameItems()
            )
        }

        binding.hintOptions.setOnClickListener {
            selectedGame?.let {
                ConsoleSoundManager.playSelect()
                selectShowGameDialog(it)
            }
        }

        binding.hintStart.setOnClickListener {
            activateFocusedCarouselItem()
        }

        updateDockHighlight(0, animate = false)
    }

    private fun updateDockHighlight(index : Int, animate : Boolean) {
        focusedDockIndex = index.coerceIn(0, dockSlots.lastIndex)
        val inDock = focusZone == FocusZone.DOCK
        binding.consoleDockLabel.text = if (inDock) dockLabels[focusedDockIndex] else ""

        dockSlots.forEachIndexed { i, slot ->
            val active = (inDock && i == focusedDockIndex)
            dockRings[i].isVisible = active
            val targetScale = if (active) 1.14f else 1.0f
            slot.animate().cancel()
            if (animate) {
                slot.animate().scaleX(targetScale).scaleY(targetScale)
                    .setDuration(160L)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .start()
            } else {
                slot.scaleX = targetScale
                slot.scaleY = targetScale
            }
            if (!active) {
                Switch2DockAnimator.resetIcon(dockButtons[i], i)
            }
        }

        if (inDock && animate && focusedDockIndex != lastFocusedDockIndex) {
            lastFocusedDockIndex = focusedDockIndex
            Switch2DockAnimator.animateFocusPass(dockButtons[focusedDockIndex], focusedDockIndex)
        } else if (!inDock) {
            lastFocusedDockIndex = -1
        }
    }

    private fun selectCarouselPosition(pos : Int) {
        val items = adapter.currentItems
        if (items.isEmpty()) return
        val wasOutsideGames = focusZone != FocusZone.GAMES
        focusZone = FocusZone.GAMES
        val clamped = pos.coerceIn(0, items.lastIndex)
        val oldPos = selectedGameIndex
        selectedGameIndex = clamped

        val item = items[clamped]
        selectedGame = (item as? AppViewItem)?.item
        binding.consoleSelectedTitle.text = selectedGame?.title ?: when (item) {
            is ImportSlotViewItem -> "Importar"
            is AllSoftwareCircleViewItem -> "Todos os Softwares e Grupos"
            else -> ""
        }

        if (wasOutsideGames) {
            refreshFocusVisuals()
        }
        if (oldPos in items.indices && oldPos != clamped) adapter.notifyItemChanged(oldPos)
        adapter.notifyItemChanged(clamped)
        binding.consoleAppList.smoothScrollToPosition(clamped)
        updateHintLabels()
    }

    private fun selectConsoleItem(appItem : AppItem) {
        val items = adapter.currentItems
        val targetId = appItem.uri.toString().ifBlank { appItem.key() }
        val idx = items.indexOfFirst { it is AppViewItem && it.key() == targetId }
        if (idx >= 0) {
            selectCarouselPosition(idx)
        }
    }

    private fun updateHintLabels() {
        val item = adapter.currentItems.getOrNull(selectedGameIndex)
        when {
            focusZone == FocusZone.DOCK -> {
                binding.hintOptions.isVisible = false
                binding.hintStartText.text = "Abrir"
            }
            focusZone == FocusZone.PROFILE -> {
                binding.hintOptions.isVisible = false
                binding.hintStartText.text = "Perfil"
            }
            item is ImportSlotViewItem -> {
                binding.hintOptions.isVisible = false
                binding.hintStartText.text = "Importar"
            }
            item is AllSoftwareCircleViewItem -> {
                binding.hintOptions.isVisible = false
                binding.hintStartText.text = "Abrir"
            }
            else -> {
                binding.hintOptions.isVisible = selectedGame != null &&
                    resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT
                binding.hintStartText.text = "Iniciar"
            }
        }
    }

    private fun activateFocusedCarouselItem() {
        val item = adapter.currentItems.getOrNull(selectedGameIndex)
        when (item) {
            is AppViewItem -> {
                ConsoleSoundManager.playLaunch()
                selectStartGame(item.item)
            }
            is ImportSlotViewItem -> {
                ConsoleSoundManager.playSelect()
                openImportHub()
            }
            is AllSoftwareCircleViewItem -> {
                ConsoleSoundManager.playSelect()
                openAllSoftwareGroups()
            }
            else -> openImportHub()
        }
    }

    private fun refreshFocusVisuals() {
        val isProfile = focusZone == FocusZone.PROFILE
        binding.consoleProfileRing.isVisible = isProfile
        binding.consoleProfileName.isVisible = isProfile
        binding.consoleProfileCard.animate()
            .scaleX(if (isProfile) 1.08f else 1.0f)
            .scaleY(if (isProfile) 1.08f else 1.0f)
            .setDuration(130L)
            .start()
        updateDockHighlight(focusedDockIndex, animate = true)
        // Rebinda todos os itens visíveis do carrossel para impedir anel duplo em qualquer situação
        val count = adapter.itemCount
        if (count > 0) {
            val childCount = binding.consoleAppList.childCount
            val refreshed = mutableSetOf<Int>()
            for (c in 0 until childCount) {
                val child = binding.consoleAppList.getChildAt(c)
                val pos = binding.consoleAppList.getChildAdapterPosition(child)
                if (pos in 0 until count && refreshed.add(pos)) {
                    adapter.notifyItemChanged(pos)
                }
            }
            if (selectedGameIndex in 0 until count && refreshed.add(selectedGameIndex)) {
                adapter.notifyItemChanged(selectedGameIndex)
            }
        }
        updateHintLabels()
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
        if (event != null &&
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
            event.action == MotionEvent.ACTION_MOVE
        ) {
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
                        ConsoleSoundManager.playDockTick(next, dockSlots.size)
                        updateDockHighlight(next, animate = true)
                    }
                    return true
                } else if (focusZone == FocusZone.GAMES && adapter.currentItems.isNotEmpty()) {
                    val next = (selectedGameIndex - 1).coerceAtLeast(0)
                    if (next != selectedGameIndex) {
                        ConsoleSoundManager.playMove(pan = -0.25f)
                        selectCarouselPosition(next)
                    }
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focusZone == FocusZone.DOCK) {
                    val next = (focusedDockIndex + 1).coerceAtMost(dockSlots.lastIndex)
                    if (next != focusedDockIndex) {
                        ConsoleSoundManager.playDockTick(next, dockSlots.size)
                        updateDockHighlight(next, animate = true)
                    }
                    return true
                } else if (focusZone == FocusZone.GAMES && adapter.currentItems.isNotEmpty()) {
                    val next = (selectedGameIndex + 1).coerceAtMost(adapter.currentItems.lastIndex)
                    if (next != selectedGameIndex) {
                        ConsoleSoundManager.playMove(pan = 0.25f)
                        selectCarouselPosition(next)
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
            keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
        ) {
            return handleDirectionKey(keyCode)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_F12, KeyEvent.KEYCODE_SYSRQ, KeyEvent.KEYCODE_BUTTON_MODE -> {
                Switch2CaptureHelper.captureActivity(this, "Skyzu_Home")
                return true
            }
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
                        activateFocusedCarouselItem()
                        return true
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
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_START -> {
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
        val padH = ((if (isPortrait) 16 else 28) * resources.displayMetrics.density).toInt()
        binding.consoleAppList.setPadding(
            padH,
            binding.consoleAppList.paddingTop,
            padH,
            binding.consoleAppList.paddingBottom
        )
        updateHintLabels()
    }

    override fun onConfigurationChanged(newConfig : Configuration) {
        super.onConfigurationChanged(newConfig)
        adaptToOrientation(newConfig.orientation)
        applySystemFullscreen()
    }

    private fun updateControllerIndicator(playChime : Boolean = false) {
        val ids = InputDevice.getDeviceIds()
        var label = "Portátil"
        var miniMode = Switch2ControllerArtView.Mode.MINI_PRO
        var activeCount = 0
        var controllerBatteryPct : Int? = null

        for (id in ids) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (dev.isVirtual) continue
            val isGamepad = (dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!isGamepad) continue
            if (dev.name?.contains("uinput", ignoreCase = true) == true) continue

            activeCount++
            val name = dev.name.lowercase()
            if (activeCount == 1) {
                when {
                    name.contains("joy-con (l)") || name.contains("left joy-con") -> {
                        label = "Joy-Con (E)"
                        miniMode = Switch2ControllerArtView.Mode.MINI_L
                    }
                    name.contains("joy-con (r)") || name.contains("right joy-con") -> {
                        label = "Joy-Con (D)"
                        miniMode = Switch2ControllerArtView.Mode.MINI_R
                    }
                    else -> {
                        label = "Pro Controle 2"
                        miniMode = Switch2ControllerArtView.Mode.MINI_PRO
                    }
                }
            }
            if (controllerBatteryPct == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    val bs = dev.batteryState
                    if (bs.isPresent && !bs.capacity.isNaN() && bs.capacity >= 0f) {
                        controllerBatteryPct = (bs.capacity * 100f).toInt().coerceIn(0, 100)
                    }
                } catch (_ : Exception) {}
            }
        }

        if (playChime) {
            if (activeCount > connectedControllerCount) ConsoleSoundManager.playControllerConnect()
            else if (activeCount < connectedControllerCount) ConsoleSoundManager.playControllerDisconnect()
        }
        connectedControllerCount = activeCount

        binding.consoleControllerLabel.text = label
        binding.consoleControllerMini.mode = miniMode

        // 4 LEDs = 25% cada quando controle com bateria está conectado:
        // 1 LED = 1-25% | 2 LEDs = 26-50% | 3 LEDs = 51-75% | 4 LEDs = 76-100%
        val litCount : Int
        val ledColor : Int
        if (activeCount > 0 && controllerBatteryPct != null) {
            val pct = controllerBatteryPct
            litCount = when {
                pct <= 0 -> 0
                pct <= 25 -> 1
                pct <= 50 -> 2
                pct <= 75 -> 3
                else -> 4
            }
            ledColor = when {
                pct <= 25 -> Color.parseColor("#EF4444")
                pct <= 50 -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#22C55E")
            }
            binding.consoleControllerBattery.text = "$pct%"
            binding.consoleControllerBattery.setTextColor(ledColor)
            binding.consoleControllerBattery.isVisible = true
        } else if (activeCount > 0) {
            // Controle conectado via USB/sem leitura de bateria
            litCount = activeCount.coerceIn(1, 4)
            ledColor = Color.parseColor("#22C55E")
            binding.consoleControllerBattery.isVisible = false
        } else {
            // Nenhum controle externo (modo portátil)
            litCount = 0
            ledColor = Color.parseColor("#22C55E")
            binding.consoleControllerBattery.isVisible = false
        }

        val offColor = Color.argb(95, 130, 136, 148)
        ctrlLeds.forEachIndexed { i, led ->
            val on = i < litCount
            led.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) ledColor else offColor)
            }
        }
    }

    override fun onInputDeviceAdded(deviceId : Int) = updateControllerIndicator(playChime = true)
    override fun onInputDeviceRemoved(deviceId : Int) = updateControllerIndicator(playChime = true)
    override fun onInputDeviceChanged(deviceId : Int) = updateControllerIndicator(playChime = false)

    private fun getCarouselItems() : MutableList<GenericListItem<*>> =
        mutableListOf<GenericListItem<*>>().apply {
            appEntries?.let { entries ->
                sortGameList(entries.toList()).forEach { entry ->
                    add(AppItem(entry).toViewItem())
                }
            }
            val importIdx = size
            add(
                ImportSlotViewItem(
                    isSelectedProvider = { focusZone == FocusZone.GAMES && selectedGameIndex == importIdx },
                    onClick = ::openImportHub,
                    onSelected = { selectCarouselPosition(importIdx) }
                )
            )
            val allSwIdx = size
            add(
                AllSoftwareCircleViewItem(
                    isSelectedProvider = { focusZone == FocusZone.GAMES && selectedGameIndex == allSwIdx },
                    onClick = ::openAllSoftwareGroups,
                    onSelected = { selectCarouselPosition(allSwIdx) }
                )
            )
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
        is MainState.Error -> Snackbar.make(
            findViewById(android.R.id.content),
            getString(R.string.error) + ": ${state.ex.localizedMessage}",
            Snackbar.LENGTH_SHORT
        ).show()
    }

    private fun selectStartGame(appItem : AppItem) {
        if (appSettings.selectAction) {
            selectShowGameDialog(appItem)
        } else if (appItem.loaderResult == LoaderResult.Success) {
            binding.consoleLaunchOverlay.playLaunch(appItem.title, appItem.bitmapIcon) {
                startActivity(Intent(this, EmulationActivity::class.java).apply {
                    putExtra(AppItemTag, appItem)
                    putExtra(EmulationActivity.ReturnToMainTag, true)
                })
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
        }
    }

    private fun selectShowGameDialog(appItem : AppItem) {
        Switch2GameOptionsOverlay.show(
            context = this,
            game = appItem,
            callbacks = object : Switch2GameOptionsOverlay.Callbacks {
                override fun onLaunchGame(game : AppItem) = selectStartGame(game)
                override fun onPickUpdateNsp(game : AppItem) {
                    pendingContentGame = game
                    updateNspPicker.launch(arrayOf("*/*"))
                }
                override fun onPickModZip(game : AppItem) {
                    pendingContentGame = game
                    modZipPicker.launch(arrayOf("application/zip", "*/*"))
                }
                override fun onImportSave(game : AppItem) {
                    SaveManagementUtils.importSave(saveImportPicker)
                }
                override fun onExportSave(game : AppItem) {
                    SaveManagementUtils.exportSave(
                        this@MainActivity,
                        saveExportLauncher,
                        game.titleId,
                        game.title
                    )
                }
                override fun onOpenCnxTranslations(game : AppItem) {
                    ConsoleMenuOverlay.showCnxTranslationsForGame(this@MainActivity, game)
                }
                override fun onDataChanged() {
                    if (appSettings.searchLocation.isNotEmpty()) loadRoms(false)
                }
            }
        )
    }

    private fun loadRoms(loadFromFile : Boolean) {
        if (appSettings.searchLocation.isEmpty()) {
            populateAdapter()
            return
        }
        viewModel.loadRoms(
            this,
            loadFromFile,
            Uri.parse(appSettings.searchLocation),
            EmulationSettings.global.systemLanguage
        )
        appSettings.refreshRequired = false
    }

    private fun populateAdapter() {
        val items = getCarouselItems()
        binding.consoleEmptyText.isVisible = false

        val preferredPos = selectedGame?.let { sel ->
            val selId = sel.uri.toString().ifBlank { sel.key() }
            items.indexOfFirst { it is AppViewItem && it.key() == selId }
        }?.takeIf { it >= 0 } ?: 0

        selectedGameIndex = preferredPos.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        selectedGame = (items.getOrNull(selectedGameIndex) as? AppViewItem)?.item
        binding.consoleSelectedTitle.text = selectedGame?.title ?: when (items.getOrNull(selectedGameIndex)) {
            is ImportSlotViewItem -> "Importar"
            is AllSoftwareCircleViewItem -> "Todos os Softwares e Grupos"
            else -> ""
        }
        updateHintLabels()

        adapter.setOnFilterPublishedListener {
            binding.consoleAppList.post {
                val count = adapter.itemCount
                if (count > 0) {
                    val safeIdx = selectedGameIndex.coerceIn(0, count - 1)
                    adapter.notifyItemChanged(safeIdx)
                }
            }
        }
        adapter.setItems(items)
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        inputManager?.registerInputDeviceListener(this, null)
        updateControllerIndicator(playChime = false)
        updateWifiStatus()
    }

    override fun onStop() {
        super.onStop()
        stopHoldRepeat()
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
        updateControllerIndicator(playChime = false)
        binding.consoleWallpaperView.refreshFromPrefs()
        updateWifiStatus()

        if (appliedThemeIndex != appSettings.appTheme) {
            recreate()
            return
        }

        if (appSettings.refreshRequired && appSettings.searchLocation.isNotEmpty()) {
            viewModel.invalidateCache()
            loadRoms(false)
        } else if (appSettings.searchLocation.isNotEmpty()) {
            viewModel.checkRomHash(
                Uri.parse(appSettings.searchLocation),
                EmulationSettings.global.systemLanguage
            )
        }
    }
}
