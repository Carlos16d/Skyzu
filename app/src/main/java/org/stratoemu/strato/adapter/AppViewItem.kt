/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato.adapter

import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.viewbinding.ViewBinding
import org.stratoemu.strato.R
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.databinding.AppItemSwitchDockBinding
import org.stratoemu.strato.ui.Switch2SelectionDrawable
import org.stratoemu.strato.utils.ConsoleSoundManager
import org.stratoemu.strato.utils.SuspendedGameStore

sealed class LayoutType(val builder : (parent : ViewGroup) -> ViewBinding) {
    object List : LayoutType({ SwitchDockBinding(it) })
    object Grid : LayoutType({ SwitchDockBinding(it) })
    object GridCompact : LayoutType({ SwitchDockBinding(it) })
    object SwitchDock : LayoutType({ SwitchDockBinding(it) })

    companion object {
        fun values() = arrayListOf(SwitchDock)
    }
}

data class LayoutBindingFactory(private val layoutType : LayoutType) : ViewBindingFactory {
    override fun createBinding(parent : ViewGroup) = layoutType.builder(parent)
}

interface LayoutBinding<V : ViewBinding> : ViewBinding {
    val binding : V
    override fun getRoot() = binding.root
    val textTitle : TextView
    val textVersion : TextView
    val textAuthor : TextView
    val icon : ImageView
}

class SwitchDockBinding(parent : ViewGroup) : LayoutBinding<AppItemSwitchDockBinding> {
    override val binding = AppItemSwitchDockBinding.inflate(parent.inflater(), parent, false)
    override val textTitle = binding.textTitle
    override val textVersion = binding.textVersion
    override val textAuthor = binding.textAuthor
    override val icon = binding.icon
}

private typealias InteractionFunction = (appItem : AppItem) -> Unit

class AppViewItem(
    var layoutType : LayoutType,
    val item : AppItem,
    private val onClick : InteractionFunction,
    private val onLongClick : InteractionFunction,
    private val onSelected : ((appItem : AppItem) -> Unit)? = null,
    private val isSelectedProvider : ((appItem : AppItem) -> Boolean)? = null
) : GenericListItem<LayoutBinding<*>>() {

    override fun getViewBindingFactory() = LayoutBindingFactory(layoutType)

    override fun bind(holder : GenericViewHolder<LayoutBinding<*>>, position : Int) {
        val binding = holder.binding
        binding.textTitle.text = item.title
        binding.textVersion.text = item.version ?: item.loaderResultString(binding.root.context)
        binding.textAuthor.text = item.author
        binding.icon.setImageBitmap(item.bitmapIcon)

        binding.root.findViewById<TextView>(R.id.playing_badge)?.isVisible = SuspendedGameStore.isPlaying(item)
        val clickView = binding.root.findViewById<View>(R.id.item_click_layout)
        val ringView = binding.root.findViewById<View>(R.id.selection_ring)
        val selected = isSelectedProvider?.invoke(item) == true

        ringView?.let { ring ->
            ring.isVisible = selected
            if (selected) {
                Switch2SelectionDrawable.attachTo(ring, cornerRadiusDp = 18f, strokeWidthDp = 4f)
            } else {
                Switch2SelectionDrawable.clearFrom(ring)
            }
        }
        val targetScale = if (selected) 1.07f else 1.0f
        clickView.animate().cancel()
        clickView.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(170)
            .setInterpolator(OvershootInterpolator(1.6f))
            .start()

        clickView.setOnClickListener {
            if (isSelectedProvider?.invoke(item) == true) {
                ConsoleSoundManager.playLaunch()
                onClick.invoke(item)
            } else {
                ConsoleSoundManager.playMove()
                onSelected?.invoke(item)
            }
        }
        clickView.setOnLongClickListener {
            ConsoleSoundManager.playSelect()
            onLongClick.invoke(item)
            true
        }
    }

    override fun key() = item.key()

    override fun areItemsTheSame(other : GenericListItem<LayoutBinding<*>>) = key() == other.key()

    override fun areContentsTheSame(other : GenericListItem<LayoutBinding<*>>) = other is AppViewItem && item == other.item
}
