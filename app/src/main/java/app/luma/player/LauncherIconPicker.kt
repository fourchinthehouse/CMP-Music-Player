package app.luma.player

import android.annotation.TargetApi
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal class LauncherIconPicker(private val activity: MainActivity, private val theme: PlayerTheme) {
    private val icons = LauncherIcons(activity.applicationContext)
    private val radius = if (theme.style == "retro") 8 else 16
    private fun dp(value: Int) = activity.dp(value)
    private fun tint(color: Int, alpha: Int) = (color and 0xffffff) or (alpha shl 24)

    fun show(present: (AlertDialog) -> Unit) {
        var active = icons.active()
        var choice = active.firstOrNull() ?: LauncherIcon.CLASSIC
        var applying = false
        val content = column().apply { setPadding(dp(16), dp(4), dp(16), dp(12)) }
        val preview = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundRect(theme.background, dp(radius).toFloat())
        }
        val previewIcon = image(choice)
        preview.addView(previewIcon, LinearLayout.LayoutParams(dp(64), dp(64)))
        val details = column()
        val name = label(choice.title, TypeScale.TITLE, theme.text, true)
        val state = label("", TypeScale.SECONDARY, theme.muted)
        details.addView(name)
        details.addView(state, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        preview.addView(details, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        content.addView(preview)

        val visible = Rect()
        activity.window.decorView.getWindowVisibleDisplayFrame(visible)
        val available = if (visible.width() > 0) visible.width() else activity.resources.displayMetrics.widthPixels
        val width = minOf(dp(480), maxOf(1, available - dp(28)))
        val fontScale = activity.resources.configuration.fontScale
        val columns = when {
            width - dp(32) >= dp(258) && fontScale <= 1.3f -> 3
            width - dp(32) >= dp(170) && fontScale <= 1.75f -> 2
            else -> 1
        }
        val tiles = LauncherIcon.entries.associateWith { Tile(it) }
        LauncherIcon.entries.chunked(columns).forEach { choices ->
            val row = LinearLayout(activity).apply { setBaselineAligned(false) }
            repeat(columns) { index ->
                row.addView(choices.getOrNull(index)?.let(tiles::getValue) ?: View(activity),
                    LinearLayout.LayoutParams(0, -1, 1f).apply { if (index > 0) marginStart = dp(8) })
            }
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        val note = label(
            if (Build.VERSION.SDK_INT >= 33)
                "Системная иконка берёт цвета обоев, когда в настройках главного экрана включены тематические значки."
            else "На этой версии Android системная иконка отображается в своих цветах.",
            TypeScale.SECONDARY, theme.muted
        )
        content.addView(note, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(12)
            marginStart = dp(2)
            marginEnd = dp(2)
        })
        val error = label("Не удалось применить значок. Попробуй ещё раз.", TypeScale.BODY, theme.text).apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(error, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Иконки")
            .setView(ScrollView(activity).apply { addView(content); isVerticalScrollBarEnabled = false })
            .setNegativeButton("Закрыть", null)
            .setPositiveButton("Применить", null)
            .create()
        present(dialog)
        if (!dialog.isShowing) return
        dialog.window?.setLayout(width, -2)
        val apply = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun render() {
            val installed = active == listOf(choice)
            name.text = choice.title
            state.text = when {
                applying -> "Применяем…"
                installed -> "Текущая иконка"
                choice == LauncherIcon.SYSTEM && Build.VERSION.SDK_INT >= 33 -> "Пример с цветами системы"
                else -> "Предпросмотр"
            }
            dialog.setCancelable(!applying)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = !applying
            apply.isEnabled = !applying && !installed
            tiles.forEach { (icon, tile) -> tile.update(icon == choice, icon in active, applying) }
        }
        fun previewChoice() {
            val system = choice == LauncherIcon.SYSTEM && Build.VERSION.SDK_INT >= 33
            previewIcon.setImageDrawable(if (system) systemPreview() else activity.getDrawable(choice.drawable))
            previewIcon.contentDescription = if (system) "Пример с цветами системы" else null
            previewIcon.importantForAccessibility = if (system) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tiles.forEach { (icon, tile) ->
            tile.setOnClickListener {
                if (!applying && choice != icon) {
                    choice = icon
                    error.visibility = View.GONE
                    previewChoice()
                    if (PlayerMotion.allowed(activity)) PlayerMotion.reveal(previewIcon, dp(3).toFloat(), 220)
                    render()
                }
            }
        }
        apply.setOnClickListener {
            if (applying) return@setOnClickListener
            val requested = choice
            applying = true
            error.visibility = View.GONE
            render()
            Thread({
                val result = runCatching { icons.select(requested) }
                val resolved = result.getOrElse { runCatching { icons.active() }.getOrDefault(emptyList()) }
                activity.runOnUiThread {
                    if (activity.isDestroyed || !dialog.isShowing) return@runOnUiThread
                    active = resolved
                    applying = false
                    error.visibility = if (resolved == listOf(requested)) View.GONE else View.VISIBLE
                    render()
                    if (error.visibility == View.VISIBLE) error.post {
                        error.requestRectangleOnScreen(Rect(0, 0, error.width, error.height))
                    }
                    else apply.announceForAccessibility("Иконка «${requested.title}» применена")
                }
            }, "cmp-launcher-icon").start()
        }
        previewChoice()
        render()
    }

    private inner class Tile(icon: LauncherIcon) : FrameLayout(activity) {
        private val title = icon.title
        private val check = label("✓", TypeScale.SECONDARY, theme.background, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14f)
            background = roundRect(theme.accent, dp(10).toFloat())
        }
        private var installed = false

        init {
            isFocusable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            val content = column().apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(11), dp(4), dp(10))
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            content.addView(image(icon), LinearLayout.LayoutParams(dp(48), dp(48)))
            content.addView(label(title, TypeScale.CAPTION, theme.text, true).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
            addView(content, LayoutParams(-1, -2, Gravity.CENTER))
            check.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(check, LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(4)
                marginEnd = dp(4)
            })
            PlayerMotion.press(this)
        }

        fun update(selected: Boolean, active: Boolean, applying: Boolean) {
            isEnabled = !applying
            installed = active
            if (background != null && isSelected == selected) return
            isSelected = selected
            check.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            val shape = GradientDrawable().apply {
                cornerRadius = dp(radius).toFloat()
                setColor(if (selected) tint(theme.accent, 34) else theme.background)
                setStroke(dp(if (selected) 2 else 1), if (selected) theme.accent else tint(theme.muted, 52))
            }
            background = RippleDrawable(
                ColorStateList.valueOf(tint(theme.accent, 52)), shape, roundRect(Color.WHITE, dp(radius).toFloat())
            )
        }

        override fun getAccessibilityClassName(): CharSequence = "android.widget.RadioButton"

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.contentDescription = if (installed) "$title, установлена" else title
            info.isCheckable = true
            info.isChecked = isSelected
        }
    }

    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private fun image(icon: LauncherIcon) = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setImageResource(icon.drawable)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    @TargetApi(33)
    private fun systemPreview(): Drawable {
        val dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val background = activity.getColor(if (dark) android.R.color.system_accent1_800 else android.R.color.system_accent1_100)
        val foreground = activity.getColor(if (dark) android.R.color.system_accent1_100 else android.R.color.system_accent1_700)
        val mark = requireNotNull(activity.getDrawable(R.drawable.cmp_system_mark)).mutate().apply { setTint(foreground) }
        return AdaptiveIconDrawable(ColorDrawable(background), mark)
    }
}
