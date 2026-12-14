package app.alamos.agent.platform.device.screen

import android.app.assist.AssistStructure
import android.app.assist.AssistStructure.ViewNode
import android.text.InputType
import android.view.View
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen

internal object AssistScreen {
    private val PASSWORD_TYPES = setOf(
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
    )

    fun of(structure: AssistStructure): Screen {
        val elements = mutableListOf<Element>()
        for (window in 0 until structure.windowNodeCount) {
            val pending = ArrayDeque(listOf(structure.getWindowNodeAt(window).rootViewNode))
            while (pending.isNotEmpty()) {
                val node = pending.removeFirst()
                if (node.visibility != View.VISIBLE) continue
                elements += element(elements.size + 1, node)
                for (child in 0 until node.childCount) pending.addLast(node.getChildAt(child))
            }
        }
        return Screen(structure.activityComponent?.packageName?.let(::PackageName), elements)
    }

    private fun element(handle: Int, node: ViewNode): Element {
        val password = (node.inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)) in PASSWORD_TYPES
        return Element(
            handle = handle,
            role = role(node),
            flags = buildSet {
                if (node.isClickable) add(Flag.TAP)
                if (node.isCheckable) add(if (node.isChecked) Flag.ON else Flag.OFF)
                if (node.isSelected) add(Flag.SELECTED)
                if (node.isFocused) add(Flag.FOCUSED)
                if (!node.isEnabled) add(Flag.DISABLED)
                if (password) add(Flag.PASSWORD)
            },
            text = if (password) null else node.text?.toString(),
            description = node.contentDescription?.toString(),
            hint = node.hint,
        )
    }

    private fun role(node: ViewNode): Role {
        val kind = node.className
        return when {
            node.inputType != InputType.TYPE_NULL -> Role.EDIT
            node.isCheckable -> Role.CHK
            kind in WidgetName.BUTTONS -> Role.BTN
            kind == WidgetName.IMAGE && node.text == null -> Role.IMG
            node.isClickable -> Role.ITEM
            else -> Role.TXT
        }
    }
}
