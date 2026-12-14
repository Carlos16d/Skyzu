/*
 * SPDX-License-Identifier: MPL-2.0
 * Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)
 */

package org.stratoemu.strato.adapter

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.viewbinding.ViewBinding
import com.google.android.material.card.MaterialCardView
import org.stratoemu.strato.R
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.databinding.AppItemGridBinding
import org.stratoemu.strato.databinding.AppItemGridCompactBinding
import org.stratoemu.strato.databinding.AppItemLinearBinding
import org.stratoemu.strato.databinding.AppItemSwitchBannerBinding
import org.stratoemu.strato.databinding.AppItemSwitchDockBinding
import org.stratoemu.strato.utils.ConsoleSoundManager

sealed class LayoutType(val builder : (parent : ViewGroup) -> ViewBinding) {
    object List : LayoutType({ ListBinding(it) })
    object Grid : LayoutType({ GridBinding(it) })
    object GridCompact : LayoutType({ GridCompatBinding(it) })
    object SwitchDock : LayoutType({ SwitchDockBinding(it) })
    object SwitchBanner : LayoutType({ SwitchBannerBinding(it) })

    companion object {
        fun values() = arrayListOf(List, Grid, GridCompact, SwitchDock, SwitchBanner)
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

class ListBinding(parent : ViewGroup) : LayoutBinding<AppItemLinearBinding> {
    override val binding = AppItemLinearBinding.inflate(parent.inflater(), parent, false)
    override val textTitle = binding.textTitle
    override val textVersion = binding.textVersion
    override val textAuthor = binding.textAuthor
    override val icon = binding.icon
}

class GridBinding(parent : ViewGroup) : LayoutBinding<AppItemGridBinding> {
    override val binding = AppItemGridBinding.inflate(parent.inflater(), parent, false)
    override val textTitle = binding.textTitle
    override val textVersion = binding.textVersion
    override val textAuthor = binding.textAuthor
    override val icon = binding.icon
}

class GridCompatBinding(parent : ViewGroup) : LayoutBinding<AppItemGridCompactBinding> {
    override val binding = AppItemGridCompactBinding.inflate(parent.inflater(), parent, false)
    override val textTitle = binding.textTitle
    override val textVersion = binding.textVersion
    override val textAuthor = binding.textAuthor
    override val icon = binding.icon
}

class SwitchDockBinding(parent : ViewGroup) : LayoutBinding<AppItemSwitchDockBinding> {
    override val binding = AppItemSwitchDockBinding.inflate(parent.inflater(), parent, false)
    override val textTitle = binding.textTitle
    override val textVersion = binding.textVersion
    override val textAuthor = binding.textAuthor
    override val icon = binding.icon
}

class SwitchBannerBinding(parent : ViewGroup) : LayoutBinding<AppItemSwitchBannerBinding> {
    override val binding = AppItemSwitchBannerBinding.inflate(parent.inflater(), parent, false)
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
        binding.textTitle.isSelected = true
        binding.textVersion.isSelected = true
        binding.textAuthor.isSelected = true

        binding.icon.setImageBitmap(item.bitmapIcon)

        if (layoutType == LayoutType.List) {
            binding.icon.setOnClickListener { showIconDialog(it.context, item) }
        }

        val clickView = binding.root.findViewById<View>(R.id.item_click_layout)
        val cardView = binding.root.findViewById<MaterialCardView>(R.id.item_card)
        val isConsole = layoutType == LayoutType.SwitchDock || layoutType == LayoutType.SwitchBanner

        if (isConsole) {
            val selected = isSelectedProvider?.invoke(item) == true
            val strokePx = (3.5f * binding.root.resources.displayMetrics.density).toInt()
            cardView?.strokeWidth = if (selected) strokePx else 0
            clickView.scaleX = if (selected) 1.06f else 1.0f
            clickView.scaleY = if (selected) 1.06f else 1.0f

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
            clickView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && isSelectedProvider?.invoke(item) != true) {
                    ConsoleSoundManager.playMove()
                    onSelected?.invoke(item)
                }
            }
        } else {
            val handleClicks = { view : View ->
                view.setOnClickListener { onClick.invoke(item) }
                view.setOnLongClickListener { true.also { onLongClick.invoke(item) } }
            }
            handleClicks(clickView)
            cardView?.let { handleClicks(it) }
        }
    }

    private fun showIconDialog(context : Context, appItem : AppItem) {
        val builder = Dialog(context)
        builder.requestWindowFeature(Window.FEATURE_NO_TITLE)
        builder.window!!.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val imageView = ImageView(context)
        imageView.setImageBitmap(appItem.bitmapIcon)

        builder.addContentView(imageView, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        builder.show()
    }

    override fun key() = item.key()

    override fun areItemsTheSame(other : GenericListItem<LayoutBinding<*>>) = key() == other.key()

    override fun areContentsTheSame(other : GenericListItem<LayoutBinding<*>>) = other is AppViewItem && layoutType == other.layoutType && item == other.item
}
