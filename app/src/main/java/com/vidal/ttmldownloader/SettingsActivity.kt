package com.vidal.ttmldownloader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** Tela Settings: contato (e-mail e link), opções e "About". Tudo é salvo na hora. */
class SettingsActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = Ui(this, Palette(this))
        val p = ui.p
        window.statusBarColor = p.bg
        window.navigationBarColor = p.bg

        val content = ui.vertical().apply { setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(28)) }

        content.addView(ui.sectionHeader("Contact"))
        content.addView(ui.card().apply {
            addView(ui.text(
                "lrc.red asks apps to identify who downloads lyrics. Your email and link are only sent with each request to lrc.red.",
                14f, p.onSurfaceVariant,
            ).apply { setPadding(0, 0, 0, ui.dp(14)) })
            addView(ui.labeledField(R.drawable.ic_mail, "Email", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, prefs.getString("email", ""), "your_email@proton.me") {
                prefs.edit().putString("email", it).apply()
            })
            addView(ui.labeledField(R.drawable.ic_link, "Your link (website, GitHub…)", InputType.TYPE_TEXT_VARIATION_URI, prefs.getString("link", ""), "github.com/your_user") {
                prefs.edit().putString("link", it).apply()
            })
        })

        content.addView(ui.sectionHeader("Options"))
        content.addView(ui.card().apply {
            setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(4))
            // Fica cinza quando "Download and replace" está ligado (que baixa de novo mesmo assim)
            val skipRow = ui.switchRow("Skip songs that already have TTML", prefs.getBoolean("skip", true)) {
                prefs.edit().putBoolean("skip", it).apply()
            }
            ui.setRowEnabled(skipRow, !prefs.getBoolean("force", false))
            addView(skipRow)
            addView(View(context).apply { setBackgroundColor(p.outline) }, ui.lp(h = 1).apply { setMargins(ui.dp(4), 0, ui.dp(4), 0) })
            addView(ui.switchRow("Use LRCLIB as fallback", prefs.getBoolean("lrclib", true)) {
                prefs.edit().putBoolean("lrclib", it).apply()
            })
            addView(View(context).apply { setBackgroundColor(p.outline) }, ui.lp(h = 1).apply { setMargins(ui.dp(4), 0, ui.dp(4), 0) })
            addView(ui.switchRow(
                "Save lyrics in Apple Music format",
                // "Symfonium" em negrito
                android.text.SpannableStringBuilder("Some music players don't support standard TTML, like ").apply {
                    val start = length
                    append("Symfonium")
                    setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(". Turn this on if your synced lyrics show up at the wrong time.")
                },
                prefs.getBoolean("apple", false),
            ) {
                prefs.edit().putBoolean("apple", it).apply()
            })
            addView(View(context).apply { setBackgroundColor(p.outline) }, ui.lp(h = 1).apply { setMargins(ui.dp(4), 0, ui.dp(4), 0) })
            addView(ui.switchRow(
                "Download and replace",
                "Replace existing lyrics instead of skipping them.",
                prefs.getBoolean("force", false),
            ) {
                prefs.edit().putBoolean("force", it).apply()
                ui.setRowEnabled(skipRow, !it)
            })
        })

        content.addView(ui.sectionHeader("About"))
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
        content.addView(ui.card().apply {
            addView(ui.horizontal().apply {
                addView(ImageView(context).apply {
                    setImageDrawable(getDrawable(R.drawable.ic_logo))
                    layoutParams = LinearLayout.LayoutParams(ui.dp(40), ui.dp(40))
                })
                addView(ui.hgap(14))
                addView(ui.vertical().apply {
                    addView(ui.text("${getString(R.string.app_name)} $version", 15.5f, p.onSurface, ui.medium))
                    addView(ui.text(credits(p.primary), 13.5f, p.onSurfaceVariant).apply {
                        movementMethod = LinkMovementMethod.getInstance()
                        highlightColor = 0
                    })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        })

        setContentView(ui.vertical().apply {
            setBackgroundColor(p.bg)
            addView(ui.topBar(R.drawable.ic_back, "Back", "Settings") { finish() })
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            }, ui.lp(h = 0, weight = 1f))
        })
    }

    /** "Lyrics from lrc.red and LRCLIB" e "Made by vidalwannabe on GitHub", com os nomes tocáveis. */
    private fun credits(color: Int): CharSequence = SpannableStringBuilder().apply {
        fun link(label: String, url: String) {
            val start = length
            append(label)
            setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                override fun updateDrawState(ds: TextPaint) { ds.color = color; ds.isUnderlineText = false; ds.isFakeBoldText = true }
            }, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        append("Lyrics from ")
        link("lrc.red", "https://lrc.red")
        append(" and ")
        link("LRCLIB", "https://lrclib.net")
        append("\nMade by ")
        link("vidalwannabe", "https://github.com/vidalwannabe")
        append(" on GitHub")
    }
}
