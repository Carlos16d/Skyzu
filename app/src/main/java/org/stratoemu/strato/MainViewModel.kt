package org.stratoemu.strato

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.stratoemu.strato.loader.AppEntry
import org.stratoemu.strato.loader.LoaderResult
import org.stratoemu.strato.utils.fromFile
import org.stratoemu.strato.utils.toFile
import java.io.File
import javax.inject.Inject

sealed class MainState {
    object Loading : MainState()
    class Loaded(val items : ArrayList<AppEntry>) : MainState()
    class Error(val ex : Exception) : MainState()
}

@HiltViewModel
class MainViewModel @Inject constructor(@ApplicationContext context : Context, private val romProvider : RomProvider) : AndroidViewModel(context as Application) {
    companion object {
        private val TAG = MainViewModel::class.java.simpleName
    }

    private var state
        get() = _stateData.value
        set(value) = _stateData.postValue(value)

    private val _stateData = MutableLiveData<MainState>()
    val stateData : LiveData<MainState> = _stateData

    private fun romsCacheFile() : File =
        File(getApplication<StratoApplication>().filesDir.canonicalPath + "/roms.bin")

    private fun hasProdKeys() : Boolean =
        File(getApplication<StratoApplication>().filesDir.canonicalPath + "/keys/prod.keys").let { it.exists() && it.length() > 0L }

    /**
     * Removes cached roms.bin so the next load rescans ROMs and covers with the latest keys.
     */
    fun invalidateCache() {
        try {
            val file = romsCacheFile()
            if (file.exists()) file.delete()
        } catch (_ : Exception) {
        }
    }

    /**
     * Deterministic signature independent of Bitmap object identity so checkRomHash does not thrash.
     */
    private fun itemsSignature(items : List<AppEntry>) : Int {
        var h = 17
        for (e in items) {
            h = 31 * h + e.name.hashCode()
            h = 31 * h + (e.titleId?.hashCode() ?: 0)
            h = 31 * h + (e.version?.hashCode() ?: 0)
            h = 31 * h + e.format.ordinal
            h = 31 * h + e.uri.toString().hashCode()
            h = 31 * h + e.loaderResult.value
            h = 31 * h + (if (e.icon != null) 1 else 0)
            h = 31 * h + (e.icon?.width ?: 0)
            h = 31 * h + (e.icon?.height ?: 0)
        }
        return h
    }

    private fun needsKeyHealing(items : List<AppEntry>) : Boolean {
        if (!hasProdKeys()) return false
        return items.any {
            it.icon == null ||
                it.loaderResult == LoaderResult.MissingHeaderKey ||
                it.loaderResult == LoaderResult.MissingTitleKey ||
                it.loaderResult == LoaderResult.MissingTitleKek ||
                it.loaderResult == LoaderResult.MissingKeyArea
        }
    }

    /**
     * Merges a fresh scan with previous valid entries so a transient binder/FD hiccup never wipes a valid cover.
     */
    private fun mergePreservingValidCovers(previous : List<AppEntry>, fresh : ArrayList<AppEntry>) : ArrayList<AppEntry> {
        if (previous.isEmpty()) return fresh
        val prevByUri = previous.associateBy { it.uri.toString() }
        val merged = ArrayList<AppEntry>(fresh.size)
        for (item in fresh) {
            val prev = prevByUri[item.uri.toString()]
            if (prev != null && prev.icon != null && prev.loaderResult == LoaderResult.Success &&
                (item.icon == null || item.loaderResult != LoaderResult.Success)
            ) {
                merged.add(prev)
            } else {
                merged.add(item)
            }
        }
        return merged
    }

    /**
     * This refreshes the contents of the adapter by either trying to load cached adapter data or searches for them to recreate a list
     *
     * @param loadFromFile If this is false then trying to load cached adapter data is skipped entirely
     */
    fun loadRoms(context : Context, loadFromFile : Boolean, searchLocation : Uri, systemLanguage : Int) {
        if (state == MainState.Loading)
            return

        state = MainState.Loading
        val romsFile = romsCacheFile()

        viewModelScope.launch(Dispatchers.IO) {
            var cachedItems : ArrayList<AppEntry>? = null
            if (loadFromFile && romsFile.exists()) {
                try {
                    val loaded = fromFile<ArrayList<AppEntry>>(romsFile)
                    cachedItems = loaded
                    if (!needsKeyHealing(loaded)) {
                        state = MainState.Loaded(loaded)
                        checkRomHash(searchLocation, systemLanguage)
                        return@launch
                    }
                    // Show cached list immediately while rescanning missing covers/keys
                    state = MainState.Loaded(loaded)
                } catch (e : Exception) {
                    Log.w(TAG, "Ran into exception while loading: ${e.message}")
                    try { romsFile.delete() } catch (_ : Exception) {}
                }
            }

            state = if (searchLocation.toString().isEmpty()) {
                MainState.Loaded(ArrayList())
            } else {
                try {
                    KeyReader.importFromLocation(context, searchLocation)
                    val scanned = romProvider.loadRoms(searchLocation, systemLanguage)
                    val finalItems = if (loadFromFile && cachedItems != null) {
                        mergePreservingValidCovers(cachedItems, scanned)
                    } else {
                        scanned
                    }
                    finalItems.toFile(romsFile)
                    MainState.Loaded(finalItems)
                } catch (e : Exception) {
                    Log.w(TAG, "Ran into exception while saving: ${e.message}")
                    cachedItems?.let { MainState.Loaded(it) } ?: MainState.Error(e)
                }
            }
        }
    }

    /**
     * Tracks whether an auto refresh is already in progress
     */
    private var isAutoRefreshingRoms = false

    /**
     * This checks if the roms have changed since the last time they were loaded and if so it reloads and persists them
     */
    fun checkRomHash(searchLocation : Uri, systemLanguage : Int) {
        if (isAutoRefreshingRoms || searchLocation.toString().isEmpty() || state !is MainState.Loaded)
            return
        isAutoRefreshingRoms = true

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val previous = (state as? MainState.Loaded)?.items ?: emptyList()
                val currentSig = itemsSignature(previous)

                if (!hasProdKeys() || needsKeyHealing(previous)) {
                    try {
                        KeyReader.importFromLocation(getApplication(), searchLocation)
                    } catch (_ : Exception) {}
                }

                val scanned = romProvider.loadRoms(searchLocation, systemLanguage)
                val merged = mergePreservingValidCovers(previous, scanned)
                val newSig = itemsSignature(merged)

                if (newSig != currentSig) {
                    try { merged.toFile(romsCacheFile()) } catch (_ : Exception) {}
                    state = MainState.Loaded(merged)
                }
            } catch (e : Exception) {
                Log.w(TAG, "Auto refresh failed: ${e.message}")
            } finally {
                isAutoRefreshingRoms = false
            }
        }
    }
}
