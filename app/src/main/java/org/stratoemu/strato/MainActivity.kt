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
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.res.use
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.stratoemu.strato.adapter.*
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.data.AppItemTag
import org.stratoemu.strato.databinding.MainActivityBinding
import org.stratoemu.strato.input.ControllerActivity
import org.stratoemu.strato.loader.AppEntry
import org.stratoemu.strato.loader.LoaderResult
import org.stratoemu.strato.provider.DocumentsProvider
import org.stratoemu.strato.settings.AppSettings
import org.stratoemu.strato.settings.EmulationSettings
import org.stratoemu.strato.settings.SettingsActivity
import org.stratoemu.strato.ui.ConsoleDialogs
import org.stratoemu.strato.utils.BitmapColorExtractor
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.GpuDriverHelper
import org.stratoemu.strato.utils.WindowInsetsHelper
import javax.inject.Inject
import kotlin.math.ceil
import com.google.android.material.R as MaterialR

@AndroidEntryPoint
class MainActivity : AppCompatActivity(), InputManager.InputDeviceListener {

    private val binding by lazy { MainActivityBinding.inflate(layoutInflater) }

    @Inject
    lateinit var appSettings : AppSettings

    private val adapter = GenericAdapter()

    private val layoutType get() = LayoutType.values().getOrElse(appSettings.layoutType) { LayoutType.Grid }

    private val isConsoleLayout get() = layoutType == LayoutType.SwitchDock || layoutType == LayoutType.SwitchBanner

    private val viewModel by viewModels<MainViewModel>()

    private var appEntries : List<AppEntry>? = null

    private var appliedThemeIndex : Int = -1

    private var selectedGame : AppItem? = null

    private var inputManager : InputManager? = null

    enum class SortingOrder {
        AlphabeticalAsc,
        AlphabeticalDesc
    }

    private var refreshIconVisible = false
        set(visible) {
            field = visible
            binding.refreshIcon.apply {
                if (visible != isVisible) {
                    binding.refreshIcon.alpha = if (visible) 0f else 1f
                    animate().alpha(if (visible) 1f else 0f).withStartAction { isVisible = true }.withEndAction { isInvisible = !visible }.apply { duration = 500 }.start()
                }
            }
        }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context : Context?, intent : Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) {
                val pct = (level * 100) / scale
                binding.consoleBatteryText.text = "$pct%"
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

    private val settingsCallback = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (appliedThemeIndex != appSettings.appTheme) {
            recreate()
            return@registerForActivityResult
        }
        if (appSettings.refreshRequired) loadRoms(false)
    }

    private fun AppItem.toViewItem() = AppViewItem(
        layoutType = layoutType,
        item = this,
        onClick = ::selectStartGame,
        onLongClick = ::selectShowGameDialog,
        onSelected = ::selectConsoleItem,
        isSelectedProvider = { candidate -> selectedGame?.key() == candidate.key() }
    )

    override fun onCreate(savedInstanceState : Bundle?) {
        val localSettings = AppSettings(this)
        appliedThemeIndex = localSettings.appTheme
        applySelectedTheme(appliedThemeIndex)
        super.onCreate(savedInstanceState)

        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        WindowInsetsHelper.applyToActivity(binding.root, binding.appList)

        PreferenceManager.setDefaultValues(this, R.xml.app_preferences, false)
        PreferenceManager.setDefaultValues(this, R.xml.emulation_preferences, false)

        binding.subText.text = BuildConfig.VERSION_NAME
        binding.subText.setOnClickListener { if (it.isFocused) binding.subText.clearFocus() }

        binding.appList.setHasFixedSize(true)
        binding.consoleAppList.setHasFixedSize(true)
        binding.consoleAppList.itemAnimator = null

        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager

        setupAppList()
        setupConsoleDock()
        updateControllerIndicator()

        binding.swipeRefreshLayout.apply {
            setProgressBackgroundColorSchemeColor(
                obtainStyledAttributes(intArrayOf(MaterialR.attr.colorSurfaceVariant)).use { it.getColor(0, Color.BLACK) })
            setColorSchemeColors(obtainStyledAttributes(intArrayOf(MaterialR.attr.colorPrimary)).use { it.getColor(0, Color.WHITE) })
            post { setDistanceToTriggerSync(binding.swipeRefreshLayout.height / 3) }
            setOnRefreshListener { loadRoms(false) }
        }

        viewModel.stateData.observe(this, ::handleState)

        supportFragmentManager.setFragmentResultListener("appDialogClosed", this) { _, _ ->
            loadRoms(false)
        }
        loadRoms(!appSettings.refreshRequired)

        binding.searchBar.apply {
            binding.logIcon.setOnClickListener { shareLogs() }
            binding.settingsIcon.setOnClickListener { settingsCallback.launch(Intent(context, SettingsActivity::class.java)) }
            binding.refreshIcon.setOnClickListener { loadRoms(false) }
            addTextChangedListener(afterTextChanged = { editable ->
                editable?.let { text -> adapter.filter.filter(text.toString()) }
            })
        }

        window.decorView.findViewById<View>(android.R.id.content).viewTreeObserver.addOnTouchModeChangeListener { isInTouchMode ->
            refreshIconVisible = !isInTouchMode
        }
    }

    private fun applySystemFullscreen(fullscreen : Boolean) {
        val controller = WindowInsetsControllerCompat(window, binding.root)
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun applySelectedTheme(themeIndex : Int) {
        when (themeIndex) {
            0 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                setTheme(R.style.AppTheme_White)
            }
            1 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.AppTheme_Gray)
            }
            3 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.AppTheme_Oled)
            }
            4 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.AppTheme_Colorful)
            }
            else -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                setTheme(R.style.AppTheme)
            }
        }
    }

    private fun shareLogs() {
        val file = DocumentFile.fromSingleUri(this, DocumentsContract.buildDocumentUri(DocumentsProvider.AUTHORITY, "${DocumentsProvider.ROOT_ID}/logs/emulation.log"))!!
        if (file.exists() && file.length() != 0L) {
            val intent = Intent(Intent.ACTION_SEND)
                .setDataAndType(file.uri, "text/plain")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_STREAM, file.uri)
            startActivity(Intent.createChooser(intent, getString(R.string.log_share_prompt)))
        } else {
            Snackbar.make(findViewById(android.R.id.content), getString(R.string.logs_not_found), Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun setupConsoleDock() {
        binding.dockBtnControllers.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = "Controles"
            startActivity(Intent(this, ControllerActivity::class.java))
        }
        binding.dockBtnDisplay.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = "Tela & Gráficos"
            ConsoleDialogs.showDisplayGraphicsDialog(this, selectedGame)
        }
        binding.dockBtnDrivers.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = "Drivers GPU"
            ConsoleDialogs.showDriversMenuDialog(this)
        }
        binding.dockBtnMods.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = "Mods & Cheats"
            ConsoleDialogs.showModsCheatsDialog(this, selectedGame)
        }
        binding.dockBtnFolder.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = getString(R.string.search_location)
            documentPicker.launch(null)
        }
        binding.dockBtnRefresh.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = getString(R.string.refresh)
            loadRoms(false)
        }
        binding.dockBtnSettings.setOnClickListener {
            ConsoleSoundManager.playSelect()
            binding.consoleDockLabel.text = getString(R.string.settings)
            settingsCallback.launch(Intent(this, SettingsActivity::class.java))
        }
        binding.consoleProfileCard.setOnClickListener {
            ConsoleSoundManager.playSelect()
            settingsCallback.launch(Intent(this, SettingsActivity::class.java))
        }
        binding.hintOptions.setOnClickListener {
            selectedGame?.let { selectShowGameDialog(it) }
        }
        binding.hintStart.setOnClickListener {
            selectedGame?.let { selectStartGame(it) }
        }
    }

    private fun selectConsoleItem(appItem : AppItem) {
        val oldKey = selectedGame?.key()
        selectedGame = appItem

        binding.consoleSelectedTitle.text = appItem.title
        binding.heroGameTitle.text = appItem.title
        binding.heroGameMeta.text = listOfNotNull(appItem.author, appItem.version).joinToString(" • ")
        binding.heroBannerImage.setImageBitmap(appItem.bitmapIcon)

        val items = adapter.currentItems
        for (i in items.indices) {
            val item = items[i] as? AppViewItem ?: continue
            if (item.key() == oldKey || item.key() == appItem.key()) {
                adapter.notifyItemChanged(i)
            }
        }

        val key = appItem.key()
        val cached = BitmapColorExtractor.getCachedColor(key)
        if (cached != null) {
            applyDynamicColors(cached)
        } else {
            lifecycleScope.launch(Dispatchers.Default) {
                val color = BitmapColorExtractor.extractDominantColor(key, appItem.bitmapIcon)
                withContext(Dispatchers.Main) {
                    if (selectedGame?.key() == key) {
                        applyDynamicColors(color)
                    }
                }
            }
        }
    }

    private fun applyDynamicColors(dominant : Int) {
        if (appSettings.appTheme == 4) {
            binding.rootContainer.setBackgroundColor(dominant)
        }
        binding.heroBannerScrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(dominant, Color.TRANSPARENT)
        )
    }

    private fun updateLayoutModeUi() {
        val console = isConsoleLayout
        binding.classicContainer.isVisible = !console
        binding.consoleContainer.isVisible = console
        applySystemFullscreen(console)

        if (console) {
            val isBannerStyle = layoutType == LayoutType.SwitchBanner
            binding.heroBannerContainer.isVisible = isBannerStyle
            binding.consoleSelectedTitle.isVisible = !isBannerStyle

            val params = binding.consoleAppList.layoutParams as ConstraintLayout.LayoutParams
            params.topToBottom = if (isBannerStyle) R.id.hero_banner_container else R.id.console_top_bar
            params.bottomToTop = R.id.console_dock_card
            binding.consoleAppList.layoutParams = params

            binding.consoleAppList.adapter = adapter
            binding.consoleAppList.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        } else {
            binding.appList.adapter = adapter
            val itemWidth = 225
            val metrics = resources.displayMetrics
            val gridSpan = ceil((metrics.widthPixels / metrics.density) / itemWidth).toInt()
            binding.appList.layoutManager = CustomLayoutManager(gridSpan)
            setAppListDecoration()
        }
    }

    private fun updateControllerIndicator() {
        val ids = InputDevice.getDeviceIds()
        var label = "Portátil"
        var iconRes = R.drawable.ic_controller_handheld

        for (id in ids) {
            val dev = InputDevice.getDevice(id) ?: continue
            val isGamepad = (dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!isGamepad) continue

            val name = dev.name.lowercase()
            when {
                name.contains("joy-con (l)") || name.contains("left joy-con") -> {
                    label = "Joy-Con (E)"
                    iconRes = R.drawable.ic_controller_joycon_l
                    break
                }
                name.contains("joy-con (r)") || name.contains("right joy-con") -> {
                    label = "Joy-Con (D)"
                    iconRes = R.drawable.ic_controller_joycon_r
                    break
                }
                name.contains("pro controller") || name.contains("xbox") || name.contains("dualsense") || name.contains("gamepad") -> {
                    label = "Pro Controle"
                    iconRes = R.drawable.ic_controller_pro
                    break
                }
                else -> {
                    label = dev.name.take(16)
                    iconRes = R.drawable.ic_controller_pro
                }
            }
        }
        binding.consoleControllerLabel.text = label
        binding.consoleControllerIcon.setImageResource(iconRes)
    }

    override fun onInputDeviceAdded(deviceId : Int) = updateControllerIndicator()
    override fun onInputDeviceRemoved(deviceId : Int) = updateControllerIndicator()
    override fun onInputDeviceChanged(deviceId : Int) = updateControllerIndicator()

    override fun onKeyDown(keyCode : Int, event : KeyEvent?) : Boolean {
        if (isConsoleLayout) {
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> {
                    selectedGame?.let {
                        ConsoleSoundManager.playLaunch()
                        selectStartGame(it)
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
                    ConsoleDialogs.showModsCheatsDialog(this, selectedGame)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun setAppListDecoration() {
        binding.appList.apply {
            while (itemDecorationCount > 0) removeItemDecorationAt(0)
            when (layoutType) {
                LayoutType.List, LayoutType.SwitchDock, LayoutType.SwitchBanner -> Unit
                LayoutType.Grid, LayoutType.GridCompact -> addItemDecoration(GridSpacingItemDecoration(resources.getDimensionPixelSize(R.dimen.grid_padding)))
            }
        }
    }

    private inner class CustomLayoutManager(gridSpan : Int) : GridLayoutManager(this, gridSpan) {
        init {
            spanSizeLookup = object : SpanSizeLookup() {
                override fun getSpanSize(position : Int) = if (layoutType == LayoutType.List || adapter.currentItems[position].fullSpan) gridSpan else 1
            }
        }

        override fun onRequestChildFocus(parent : RecyclerView, state : RecyclerView.State, child : View, focused : View?) : Boolean {
            binding.appBarLayout.setExpanded(false)
            return super.onRequestChildFocus(parent, state, child, focused)
        }

        override fun onFocusSearchFailed(focused : View, focusDirection : Int, recycler : RecyclerView.Recycler, state : RecyclerView.State) : View? {
            val nextFocus = super.onFocusSearchFailed(focused, focusDirection, recycler, state)
            when (focusDirection) {
                View.FOCUS_DOWN -> return null
                View.FOCUS_UP -> {
                    if (nextFocus?.isFocusable != true) {
                        binding.searchBar.requestFocus()
                        binding.appBarLayout.setExpanded(true)
                        binding.appList.smoothScrollToPosition(0)
                        return null
                    }
                }
            }
            return nextFocus
        }
    }

    private fun setupAppList() {
        updateLayoutModeUi()
        if (appSettings.searchLocation.isEmpty()) documentPicker.launch(null)
    }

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
        MainState.Loading -> {
            binding.refreshIcon.apply { animate().rotation(rotation - 180f) }
            binding.swipeRefreshLayout.isRefreshing = true
        }

        is MainState.Loaded -> {
            binding.swipeRefreshLayout.isRefreshing = false
            appEntries = state.items
            populateAdapter()
        }

        is MainState.Error -> Snackbar.make(findViewById(android.R.id.content), getString(R.string.error) + ": ${state.ex.localizedMessage}", Snackbar.LENGTH_SHORT).show()
    }

    private fun selectStartGame(appItem : AppItem) {
        if (binding.swipeRefreshLayout.isRefreshing) return

        if (appSettings.selectAction) {
            AppDialog.newInstance(appItem).show(supportFragmentManager, "game")
        } else if (appItem.loaderResult == LoaderResult.Success) {
            startActivity(Intent(this, EmulationActivity::class.java).apply {
                putExtra(AppItemTag, appItem)
                putExtra(EmulationActivity.ReturnToMainTag, true)
            })
        }
    }

    private fun selectShowGameDialog(appItem : AppItem) {
        if (binding.swipeRefreshLayout.isRefreshing) return
        AppDialog.newInstance(appItem).show(supportFragmentManager, "game")
    }

    private fun loadRoms(loadFromFile : Boolean) {
        if (!loadFromFile) {
            binding.romPlaceholder.isVisible = true
            binding.romPlaceholder.text = getString(R.string.searching_roms)
        }
        viewModel.loadRoms(this, loadFromFile, Uri.parse(appSettings.searchLocation), EmulationSettings.global.systemLanguage)
        appSettings.refreshRequired = false
    }

    private fun populateAdapter() {
        val items = getAppItems()
        val isEmpty = items.isEmpty()
        binding.romPlaceholder.isVisible = isEmpty
        if (isEmpty) binding.romPlaceholder.text = getString(R.string.no_rom)
        binding.consoleEmptyText.isVisible = isEmpty
        adapter.setItems(items)

        if (!isEmpty && isConsoleLayout) {
            val first = selectedGame ?: items.first().item
            selectConsoleItem(first)
        }
    }

    private val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            binding.searchBar.apply {
                val inputMethodManager = context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                if (!inputMethodManager.hideSoftInputFromWindow(windowToken, 0)) {
                    text = ""
                    clearFocus()
                }
            }
            isEnabled = binding.searchBar.hasFocus() || binding.searchBar.text.isNotEmpty()
        }
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        inputManager?.registerInputDeviceListener(this, null)
        updateControllerIndicator()

        binding.searchBar.addTextChangedListener { text ->
            if (!onBackPressedCallback.isEnabled && !text.isNullOrEmpty()) {
                onBackPressedCallback.isEnabled = true
            }
        }

        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
        onBackPressedCallback.isEnabled = binding.searchBar.hasFocus() || binding.searchBar.text.isNotEmpty()
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(batteryReceiver)
        inputManager?.unregisterInputDeviceListener(this)
    }

    override fun onWindowFocusChanged(hasFocus : Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isConsoleLayout) {
            applySystemFullscreen(true)
        }
    }

    override fun onResume() {
        super.onResume()
        GpuDriverHelper.forceMaxGpuClocks(false)

        if (appliedThemeIndex != appSettings.appTheme) {
            recreate()
            return
        }

        var layoutTypeChanged = false
        for (appViewItem in adapter.allItems.filterIsInstance(AppViewItem::class.java)) {
            if (layoutType != appViewItem.layoutType) {
                appViewItem.layoutType = layoutType
                layoutTypeChanged = true
            } else {
                break
            }
        }

        if (layoutTypeChanged) {
            updateLayoutModeUi()
            adapter.notifyItemRangeChanged(0, adapter.currentItems.size)
        } else if (isConsoleLayout) {
            applySystemFullscreen(true)
        }

        viewModel.checkRomHash(Uri.parse(appSettings.searchLocation), EmulationSettings.global.systemLanguage)
    }
}
