package com.ashyaddon.gui

import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.input.KeyEvent
import kotlin.math.abs

/** The one text box being typed in: a text setting, a number or a colour's hex. */
class TextEdit {

    class Field(
        val owner: Any, var text: String, val maxLength: Int, val allowed: (Char) -> Boolean = { true },
        val onChange: (String) -> Unit = {}, val onDone: (String) -> Unit = {}, val onCancel: () -> Unit = {}
    )

    private data class Snapshot(val text: String, val caret: Int, val anchor: Int)

    private enum class Edit { OTHER, TYPING, DELETING }

    private var field: Field? = null
    private var caret = 0
    private var anchor = 0
    private var scroll = 0f
    private var shownAt = 0L
    private var lastEdit = Edit.OTHER
    private val undo = ArrayDeque<Snapshot>()
    private val redo = ArrayDeque<Snapshot>()

    // where the box was last drawn, for clicks on it
    private var x = 0f
    private var y = 0f
    private var w = 0f
    private var h = 0f
    private var size = 0f
    private var selecting = false

    val focused get() = field != null

    fun editing(owner: Any) = field?.owner === owner

    fun focus(target: Field, selectAll: Boolean = false) {
        blur()
        field = target
        caret = target.text.length
        anchor = if (selectAll) 0 else caret
        scroll = 0f
        w = 0f
        undo.clear()
        redo.clear()
        lastEdit = Edit.OTHER
        showCaret()
    }

    fun blur() {
        val done = field ?: return
        field = null
        selecting = false
        done.onDone(done.text)
    }

    fun cancel() {
        val cancelled = field ?: return
        field = null
        selecting = false
        cancelled.onCancel()
    }

    private fun showCaret() {
        shownAt = System.currentTimeMillis()
    }

    private fun set(target: Field, text: String, at: Int) {
        target.text = text
        caret = at
        anchor = at
        showCaret()
        target.onChange(text)
    }

    fun insert(typed: String) {
        val target = field ?: return
        val clean = typed.filter { it >= ' ' && it != '\u007f' && target.allowed(it) }
        val start = minOf(caret, anchor)
        val end = maxOf(caret, anchor)
        if (clean.isEmpty() || target.text.length - (end - start) + clean.length > target.maxLength) return
        remember(target, if (clean.length == 1 && start == end && clean != " ") Edit.TYPING else Edit.OTHER)
        set(target, target.text.replaceRange(start, end, clean), start + clean.length)
    }

    private fun delete(target: Field, direction: Int, word: Boolean) {
        val selected = caret != anchor
        val to = if (selected) anchor else if (word) wordEdge(target.text, caret, direction) else step(target.text, caret, direction)
        if (to == caret) return
        remember(target, if (selected || word) Edit.OTHER else Edit.DELETING)
        val start = minOf(caret, to)
        set(target, target.text.removeRange(start, maxOf(caret, to)), start)
    }

    private fun move(to: Int, keepAnchor: Boolean) {
        caret = to
        if (!keepAnchor) anchor = to
        lastEdit = Edit.OTHER
        showCaret()
    }

    // a run of typing or deleting undoes as one step
    private fun remember(target: Field, edit: Edit) {
        val continues = edit != Edit.OTHER && edit == lastEdit
        lastEdit = edit
        if (continues) return
        undo.addLast(Snapshot(target.text, caret, anchor))
        redo.clear()
    }

    private fun travel(target: Field, from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>) {
        val back = from.removeLastOrNull() ?: return
        to.addLast(Snapshot(target.text, caret, anchor))
        set(target, back.text, back.caret)
        anchor = back.anchor
        lastEdit = Edit.OTHER
    }

    private fun copy(target: Field) {
        if (caret != anchor) mc.keyboardHandler.clipboard = target.text.substring(minOf(caret, anchor), maxOf(caret, anchor))
    }

    fun keyPressed(event: KeyEvent): Boolean {
        val target = field ?: return false
        val control = event.hasControlDown()
        val shift = event.hasShiftDown()
        when {
            event.isSelectAll -> {
                anchor = 0
                caret = target.text.length
            }
            event.isCopy -> copy(target)
            event.isPaste -> insert(mc.keyboardHandler.clipboard)
            event.isCut -> if (caret != anchor) {
                copy(target)
                delete(target, 1, false)
            }
            control && event.key == InputConstants.KEY_Z && !shift -> travel(target, undo, redo)
            control && (event.key == InputConstants.KEY_Y || event.key == InputConstants.KEY_Z) -> travel(target, redo, undo)
            else -> when (event.key) {
                InputConstants.KEY_ESCAPE -> cancel()
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> blur()
                InputConstants.KEY_BACKSPACE -> delete(target, -1, control)
                InputConstants.KEY_DELETE -> delete(target, 1, control)
                InputConstants.KEY_LEFT -> move(if (control) wordEdge(target.text, caret, -1) else step(target.text, caret, -1), shift)
                InputConstants.KEY_RIGHT -> move(if (control) wordEdge(target.text, caret, 1) else step(target.text, caret, 1), shift)
                InputConstants.KEY_HOME -> move(0, shift)
                InputConstants.KEY_END -> move(target.text.length, shift)
            }
        }
        return true
    }

    // steps over both halves of an emoji
    private fun step(text: String, from: Int, direction: Int) = when {
        direction < 0 && from == 0 || direction > 0 && from == text.length -> from
        else -> text.offsetByCodePoints(from, direction)
    }

    private fun wordEdge(text: String, from: Int, direction: Int): Int {
        fun letter(at: Int) = text[if (direction < 0) at - 1 else at].isLetterOrDigit()
        val end = if (direction < 0) 0 else text.length
        var at = from
        while (at != end && !letter(at)) at += direction
        while (at != end && letter(at)) at += direction
        return at
    }

    fun render(theme: AshTheme, x: Float, y: Float, w: Float, h: Float, size: Float) {
        val text = field?.text ?: return
        this.x = x
        this.y = y
        this.w = w
        this.h = h
        this.size = size
        val caretX = Draw.width(text.take(caret), size)
        if (caretX - scroll > w - size * 0.4f) scroll = caretX - w + size * 0.4f
        if (caretX < scroll) scroll = caretX
        scroll = scroll.coerceIn(0f, (Draw.width(text, size) - w + size * 0.4f).coerceAtLeast(0f))

        Draw.clip(x, y, w, h) {
            val anchorX = Draw.width(text.take(anchor), size)
            Draw.rect(x + minOf(caretX, anchorX) - scroll, y + h * 0.14f, abs(caretX - anchorX), h * 0.72f, theme.accent(0.3f))
            Draw.text(text, x - scroll, Draw.centredY(y, h, size), size, theme.textLabel)
            if (caretShown(shownAt)) Draw.rect(x + caretX - scroll, y + h * 0.16f, (size * 0.08f).coerceAtLeast(1f), h * 0.68f, theme.textBright)
        }
    }

    /** Puts the caret under the mouse; false when the click missed the box. */
    fun press(mouseX: Float, mouseY: Float, doubled: Boolean): Boolean {
        val target = field ?: return false
        if (!Paint.inside(mouseX, mouseY, x, y, w, h)) return false
        move(indexAt(target.text, mouseX), false)
        selecting = !doubled
        if (doubled) {
            anchor = wordEdge(target.text, caret, -1)
            caret = wordEdge(target.text, anchor, 1)
        }
        return true
    }

    fun drag(mouseX: Float): Boolean {
        val target = field
        if (target == null || !selecting) return false
        move(indexAt(target.text, mouseX), true)
        return true
    }

    fun release() {
        selecting = false
    }

    private fun indexAt(text: String, mouseX: Float): Int {
        val wanted = mouseX - x + scroll
        return (0..text.length).minBy { abs(Draw.width(text.take(it), size) - wanted) }
    }

    companion object {
        /** Carets blink from when they last moved. */
        fun caretShown(since: Long) = (System.currentTimeMillis() - since) % 1060L < 560L
    }
}
