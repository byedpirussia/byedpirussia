package io.github.dovecoteescapee.byedpi.vless

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import io.github.dovecoteescapee.byedpi.databinding.ItemVlessServerBinding

class VlessServerAdapter(
    private var items: List<VlessConfig>,
    private var selectedId: String?,
    initialPings: Map<String, Long> = emptyMap(),
    private val onSelect: (VlessConfig) -> Unit,
    private val onEdit: (VlessConfig) -> Unit,
    private val onPingSingle: (VlessConfig) -> Unit,
    private val onDelete: (VlessConfig) -> Unit
) : RecyclerView.Adapter<VlessServerAdapter.ViewHolder>() {

    private val pingResults = mutableMapOf<String, Long>().apply { putAll(initialPings) }

    class ViewHolder(val binding: ItemVlessServerBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemVlessServerBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        if (item.isChain) {
            val chainLabel = if (item.chainMode == "warp_over_proxy") "WARP -> Прокси" else "Прокси -> WARP"
            holder.binding.tvProtoBadge.text = "🔗"
            holder.binding.tvServerName.text = item.name.ifBlank { "Цепочка: $chainLabel" }
            holder.binding.tvServerDetails.text = "Цепочка серверов ($chainLabel) • Выход: ${item.address}:${item.port}"
        } else {
            val protoTag = when (item.protocol.lowercase()) {
                "hysteria2" -> "HY2"
                "shadowsocks" -> "SS"
                "vmess" -> "VM"
                "trojan" -> "TR"
                else -> "VL"
            }
            holder.binding.tvProtoBadge.text = protoTag
            val securityInfo = if (item.security.isNotBlank() && item.security != "none") " | ${item.security}" else ""
            val transportInfo = if (item.transport.isNotBlank()) " | ${item.transport}" else ""
            holder.binding.tvServerName.text = item.name.ifBlank { "${item.address}:${item.port}" }
            holder.binding.tvServerDetails.text = "${item.protocol.uppercase()} • ${item.address}:${item.port}$securityInfo$transportInfo"
        }
        val isSelected = (item.id == selectedId)
        holder.binding.rbSelected.isChecked = isSelected
        val ctx = holder.itemView.context
        val tv = android.util.TypedValue()
        val bgAttr = if (isSelected) com.google.android.material.R.attr.colorSecondaryContainer else com.google.android.material.R.attr.colorSurfaceContainerLow
        val strokeAttr = if (isSelected) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOutlineVariant
        ctx.theme.resolveAttribute(bgAttr, tv, true)
        holder.binding.cardServer.setCardBackgroundColor(tv.data)
        ctx.theme.resolveAttribute(strokeAttr, tv, true)
        holder.binding.cardServer.strokeColor = tv.data
        holder.binding.cardServer.strokeWidth = ((if (isSelected) 1.5f else 0.75f) * ctx.resources.displayMetrics.density).toInt()
        io.github.dovecoteescapee.byedpi.utility.ExpressiveMotion.attachSpringPress(holder.binding.cardServer, 0.97f)

        if (item.desyncStrategyId.isNotBlank()) {
            holder.binding.tvStrategyBadge.visibility = android.view.View.VISIBLE
            val strat = io.github.dovecoteescapee.byedpi.strategy.StrategyCatalog.getStrategyById(item.desyncStrategyId)
            holder.binding.tvStrategyBadge.text = "🛡️ ${strat.name}"
        } else {
            holder.binding.tvStrategyBadge.visibility = android.view.View.GONE
        }

        val ping = pingResults[item.id]
        if (ping != null) {
            holder.binding.tvPing.visibility = android.view.View.VISIBLE
            if (ping >= 0) {
                holder.binding.tvPing.text = "⚡ $ping ms"
                val color = when {
                    ping < 150 -> android.graphics.Color.parseColor("#2ecc71")
                    ping < 350 -> android.graphics.Color.parseColor("#f39c12")
                    else -> android.graphics.Color.parseColor("#e74c3c")
                }
                holder.binding.tvPing.setTextColor(color)
            } else if (ping == -2L) {
                holder.binding.tvPing.text = "⏳ Проверка..."
                holder.binding.tvPing.setTextColor(android.graphics.Color.GRAY)
            } else {
                holder.binding.tvPing.text = "❌ Недоступен"
                holder.binding.tvPing.setTextColor(android.graphics.Color.parseColor("#e74c3c"))
            }
        } else {
            holder.binding.tvPing.visibility = android.view.View.GONE
        }

        holder.binding.cardServer.setOnClickListener {
            selectedId = item.id
            notifyDataSetChanged()
            onSelect(item)
        }

        holder.binding.btnPingSingle.setOnClickListener {
            onPingSingle(item)
        }

        holder.binding.btnEditServer.setOnClickListener {
            onEdit(item)
        }

        holder.binding.btnDelete.setOnClickListener {
            onDelete(item)
        }
    }

    fun markAllPending(ids: List<String>) {
        ids.forEach { pingResults[it] = -2L }
        notifyDataSetChanged()
    }

    fun setPing(id: String, ping: Long, sortNow: Boolean = true) {
        pingResults[id] = ping
        if (sortNow && ping > 0L) {
            items = items.sortedWith(compareBy<VlessConfig> {
                val p = pingResults[it.id]
                when {
                    p != null && p > 0L -> 0
                    p == -2L || p == null -> 1
                    else -> 2
                }
            }.thenBy {
                val p = pingResults[it.id]
                if (p != null && p > 0L) p else Long.MAX_VALUE
            })
            notifyDataSetChanged()
        } else {
            val index = items.indexOfFirst { it.id == id }
            if (index != -1) {
                notifyItemChanged(index)
            }
        }
    }

    fun getPing(id: String): Long? = pingResults[id]

    fun updateList(newItems: List<VlessConfig>, currentSelectedId: String?, newPings: Map<String, Long>? = null) {
        items = newItems
        selectedId = currentSelectedId
        if (newPings != null) {
            pingResults.clear()
            pingResults.putAll(newPings)
        }
        notifyDataSetChanged()
    }
}
