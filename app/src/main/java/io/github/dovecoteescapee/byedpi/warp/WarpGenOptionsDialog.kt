package io.github.dovecoteescapee.byedpi.warp

import android.content.Context
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Диалог выбора параметров генерации Cloudflare WARP:
 * - Регион IP: Русский IP (стандартно) / Иностранный IP (бета — FRA #1 / FRA #2)
 * - Профиль обфускации AWG (полный 1.0+2.0+3.0+3.1 или классический 1.0+2.0)
 * - DNS-провайдер
 * - IPv6
 */
object WarpGenOptionsDialog {

    private data class DnsItem(val id: String, val label: String)

    private val DNS_ITEMS = listOf(
        DnsItem("cf", "1.1.1.1 (Cloudflare)"),
        DnsItem("google", "8.8.8.8 (Google)"),
        DnsItem("quad9", "Quad9 (9.9.9.9)"),
        DnsItem("geohide", "GeoHide DNS (обход геоблоков)"),
        DnsItem("malw", "MALW DNS"),
        DnsItem("comss", "Comss DNS")
    )

    fun show(
        context: Context,
        onConfirm: (WarpGenerator.GenOptions) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(8))
        }

        fun addSectionTitle(text: String) {
            root.addView(TextView(context).apply {
                this.text = text
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                alpha = 0.78f
                setPadding(0, dp(10), 0, dp(6))
            })
        }

        // 1. Выбор IP / локации
        addSectionTitle("Локация / IP")
        val rgRegion = RadioGroup(context).apply {
            orientation = RadioGroup.VERTICAL
        }
        val rbRu = RadioButton(context).apply {
            id = android.view.View.generateViewId()
            text = "Русский IP (стандартно)\nОбычный пул узлов Cloudflare"
            isChecked = true
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val rbForeign = RadioButton(context).apply {
            id = android.view.View.generateViewId()
            text = "Иностранный IP (бета)\nЕвропейские узлы FRA #1 / FRA #2"
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        rgRegion.addView(rbRu)
        rgRegion.addView(rbForeign)
        root.addView(rgRegion)

        // 2. Профиль AWG
        addSectionTitle("Профиль обфускации")
        val rgAwg = RadioGroup(context).apply {
            orientation = RadioGroup.VERTICAL
        }
        val rbAwgFull = RadioButton(context).apply {
            id = android.view.View.generateViewId()
            text = "Полный AWG 1.0 + 2.0 + 3.0 + 3.1"
            isChecked = true
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        val rbAwgClassic = RadioButton(context).apply {
            id = android.view.View.generateViewId()
            text = "Классический AWG 1.0 + 2.0"
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        rgAwg.addView(rbAwgFull)
        rgAwg.addView(rbAwgClassic)
        root.addView(rgAwg)

        // 3. DNS
        addSectionTitle("DNS-сервер")
        val spDns = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                DNS_ITEMS.map { it.label }
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(spDns)

        // 4. IPv6
        val swIpv6 = MaterialSwitch(context).apply {
            text = "Включить IPv6"
            isChecked = true
            setPadding(0, dp(14), 0, dp(4))
        }
        root.addView(swIpv6)

        val scroll = ScrollView(context).apply {
            addView(root)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Параметры генерации WARP")
            .setView(scroll)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сгенерировать") { _, _ ->
                val region = if (rbForeign.isChecked) {
                    WarpGenerator.IpRegionMode.FOREIGN_BETA
                } else {
                    WarpGenerator.IpRegionMode.RUSSIAN_STANDARD
                }
                val dnsId = DNS_ITEMS.getOrNull(spDns.selectedItemPosition)?.id ?: "cf"
                val options = WarpGenerator.GenOptions(
                    regionMode = region,
                    dnsId = dnsId,
                    fullAwgStack = rbAwgFull.isChecked,
                    ipv6 = swIpv6.isChecked
                )
                onConfirm(options)
            }
            .show()
    }
}
