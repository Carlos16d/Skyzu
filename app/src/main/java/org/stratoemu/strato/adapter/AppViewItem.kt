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
import org.stratoemu.strato.databinding.AppItemGridBinding
import org.stratoemu.strato.databinding.AppItemGridCompactBinding
import org.stratoemu.strato.databinding.AppItemLinearBinding
import org.stratoemu.strato.databinding.AppItemSwitchDockBinding
import org.stratoemu.strato.utils.ConsoleSoundManager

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

        val clickView = binding.root.findViewById<View>(R.id.item_click_layout)
        val ringView = binding.root.findViewById<View>(R.id.selection_ring)
        val selected = isSelectedProvider?.invoke(item) == true

        ringView?.isVisible = selected
        val targetScale = if (selected) 1.05f else 1.0f
        clickView.animate().cancel()
        clickView.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(150)
            .setInterpolator(OvershootInterpolator(1.2f))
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
