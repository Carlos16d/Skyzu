package org.stratoemu.strato.adapter

import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.viewbinding.ViewBinding
import org.stratoemu.strato.data.AppItem
import org.stratoemu.strato.databinding.AppItemAllSoftwareBinding
import org.stratoemu.strato.databinding.AppItemImportSlotBinding
import org.stratoemu.strato.databinding.AppItemSwitchDockBinding
import org.stratoemu.strato.utils.ConsoleSoundManager

sealed class LayoutType(val builder: (parent: ViewGroup) -> ViewBinding) {
    object List : LayoutType({ SwitchDockBinding(it) })
    object Grid : LayoutType({ SwitchDockBinding(it) })
    object GridCompact : LayoutType({ SwitchDockBinding(it) })
    object SwitchDock : LayoutType({ SwitchDockBinding(it) })

    companion object {
        fun values() = arrayListOf(SwitchDock)
    }
}

data class LayoutBindingFactory(private val layoutType: LayoutType) : ViewBindingFactory {
    override fun createBinding(parent: ViewGroup) = layoutType.builder(parent)
}

interface LayoutBinding<V : ViewBinding> : ViewBinding {
    val binding: V
    override fun getRoot() = binding.root
    val textTitle: TextView
    val textVersion: TextView
    val textAuthor: TextView
    val icon: ImageView
}

class SwitchDockBinding(parent: ViewGroup) : LayoutBinding<AppItemSwitchDockBinding> {
    override val binding = AppItemSwitchDockBinding.inflate(parent.inflater(), parent, false)
    override val textTitle = binding.textTitle
    override val textVersion = binding.textVersion
    override val textAuthor = binding.textAuthor
    override val icon = binding.icon
}

private typealias InteractionFunction = (appItem: AppItem) -> Unit

class AppViewItem(
    var layoutType: LayoutType,
    val item: AppItem,
    private val onClick: InteractionFunction,
    private val onLongClick: InteractionFunction,
    private val onSelected: InteractionFunction = {},
    private val isSelectedProvider: (AppItem) -> Boolean = { false }
) : GenericListItem<ViewBinding>() {

    private val hasIcon: Boolean = item.icon != null
    private val iconWidth: Int = item.icon?.width ?: 0
    private val iconHeight: Int = item.icon?.height ?: 0
    private val initialSelected: Boolean = isSelectedProvider(item)

    override fun getViewBindingFactory() = LayoutBindingFactory(layoutType)

    override fun bind(holder: GenericViewHolder<ViewBinding>, position: Int) {
        // GenericAdapter entrega um ViewBinding genérico; o factory desta classe
        // sempre cria SwitchDockBinding, que encapsula AppItemSwitchDockBinding.
        val dockBinding = holder.binding as? SwitchDockBinding ?: return
        val binding = dockBinding.binding
        val selected = isSelectedProvider(item)

        binding.textTitle.text = item.title
        binding.textTitle.isVisible = false
        binding.textFocusedLabel.text = item.title
        binding.textFocusedLabel.animate().cancel()
        if (selected) {
            if (binding.textFocusedLabel.visibility != View.VISIBLE) {
                binding.textFocusedLabel.alpha = 0f
                binding.textFocusedLabel.translationY = 4f * binding.root.resources.displayMetrics.density
                binding.textFocusedLabel.visibility = View.VISIBLE
            }
            binding.textFocusedLabel.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(150L)
                .start()
        } else {
            binding.textFocusedLabel.visibility = View.INVISIBLE
            binding.textFocusedLabel.alpha = 0f
        }
        binding.textVersion.text = item.version
        binding.textAuthor.text = item.author
        binding.icon.setImageBitmap(item.bitmapIcon)

        val ring = binding.selectionRing
        ring.isCircle = false
        ring.cornerRadiusDp = 12f
        ring.strokeWidthDp = 2.9f
        ring.showWhiteInnerRim = true
        ring.visibility = if (selected) View.VISIBLE else View.INVISIBLE

        val targetScale = if (selected) 1.045f else 1.0f
        binding.itemCardContainer.animate().cancel()
        binding.itemCardContainer.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(160L)
            .setInterpolator(OvershootInterpolator(1.3f))
            .start()

        binding.itemClickLayout.setOnClickListener {
            if (isSelectedProvider(item)) {
                ConsoleSoundManager.playLaunch()
                onClick(item)
            } else {
                ConsoleSoundManager.playMove()
                onSelected(item)
            }
        }
        binding.itemClickLayout.setOnLongClickListener {
            ConsoleSoundManager.playSelect()
            onSelected(item)
            onLongClick(item)
            true
        }
    }

    override fun key() = item.uri.toString().ifBlank { item.key() }

    override fun areItemsTheSame(other: GenericListItem<ViewBinding>) =
        other is AppViewItem && key() == other.key()

    override fun areContentsTheSame(other: GenericListItem<ViewBinding>) =
        other is AppViewItem &&
            item.title == other.item.title &&
            item.version == other.item.version &&
            item.titleId == other.item.titleId &&
            item.loaderResult == other.item.loaderResult &&
            hasIcon == other.hasIcon &&
            iconWidth == other.iconWidth &&
            iconHeight == other.iconHeight &&
            initialSelected == other.initialSelected
}

/** Card cinza "Importar" exibido logo após o último jogo no carrossel Switch 2. */
object ImportSlotFactory : ViewBindingFactory {
    override fun createBinding(parent: ViewGroup) =
        AppItemImportSlotBinding.inflate(parent.inflater(), parent, false)
}

class ImportSlotViewItem(
    private val isSelectedProvider: () -> Boolean,
    private val onClick: () -> Unit,
    private val onSelected: () -> Unit
) : GenericListItem<ViewBinding>() {

    private val initialSelected: Boolean = isSelectedProvider()

    override fun getViewBindingFactory() = ImportSlotFactory

    override fun bind(holder: GenericViewHolder<ViewBinding>, position: Int) {
        val b = holder.binding as? AppItemImportSlotBinding ?: return
        val selected = isSelectedProvider()
        b.importFocusedLabel.isVisible = selected
        b.importSelectionRing.cornerRadiusDp = 12f
        b.importSelectionRing.strokeWidthDp = 2.8f
        b.importSelectionRing.visibility = if (selected) View.VISIBLE else View.INVISIBLE

        val s = if (selected) 1.035f else 1.0f
        b.importCardContainer.animate().cancel()
        b.importCardContainer.animate().scaleX(s).scaleY(s).setDuration(150L).setInterpolator(OvershootInterpolator(1.25f)).start()

        b.importSlotRoot.setOnClickListener {
            if (isSelectedProvider()) {
                ConsoleSoundManager.playSelect()
                onClick()
            } else {
                ConsoleSoundManager.playMove()
                onSelected()
            }
        }
    }

    override fun key() = "__skyzu_import_slot__"
    override fun areItemsTheSame(other: GenericListItem<ViewBinding>) = other is ImportSlotViewItem
    override fun areContentsTheSame(other: GenericListItem<ViewBinding>) =
        other is ImportSlotViewItem && initialSelected == other.initialSelected
}

/** Botão circular "Todos os Softwares & Grupos" (4 quadrados) no fim do carrossel Switch 2. */
object AllSoftwareFactory : ViewBindingFactory {
    override fun createBinding(parent: ViewGroup) =
        AppItemAllSoftwareBinding.inflate(parent.inflater(), parent, false)
}

class AllSoftwareCircleViewItem(
    private val isSelectedProvider: () -> Boolean,
    private val onClick: () -> Unit,
    private val onSelected: () -> Unit
) : GenericListItem<ViewBinding>() {

    private val initialSelected: Boolean = isSelectedProvider()

    override fun getViewBindingFactory() = AllSoftwareFactory

    override fun bind(holder: GenericViewHolder<ViewBinding>, position: Int) {
        val b = holder.binding as? AppItemAllSoftwareBinding ?: return
        val selected = isSelectedProvider()
        b.allSwFocusedLabel.isVisible = selected
        b.allSwRing.isCircle = true
        b.allSwRing.strokeWidthDp = 2.8f
        b.allSwRing.showWhiteInnerRim = false
        b.allSwRing.visibility = if (selected) View.VISIBLE else View.INVISIBLE

        val s = if (selected) 1.06f else 1.0f
        b.allSwContainer.animate().cancel()
        b.allSwContainer.animate().scaleX(s).scaleY(s).setDuration(150L).setInterpolator(OvershootInterpolator(1.35f)).start()

        b.allSwRoot.setOnClickListener {
            if (isSelectedProvider()) {
                ConsoleSoundManager.playSelect()
                onClick()
            } else {
                ConsoleSoundManager.playMove()
                onSelected()
            }
        }
    }

    override fun key() = "__skyzu_all_software__"
    override fun areItemsTheSame(other: GenericListItem<ViewBinding>) = other is AllSoftwareCircleViewItem
    override fun areContentsTheSame(other: GenericListItem<ViewBinding>) =
        other is AllSoftwareCircleViewItem && initialSelected == other.initialSelected
}
