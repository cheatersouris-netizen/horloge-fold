package com.cheaterxi.horlogefold

import android.content.Context
import android.os.BatteryManager
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceViewHolder

/** Carte d'aperçu en haut des réglages : l'horloge telle qu'elle s'affichera. */
class PreviewPreference(ctx: Context, attrs: AttributeSet?) : Preference(ctx, attrs) {
    init {
        layoutResource = R.layout.pref_preview
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val box = holder.findViewById(R.id.preview_box) as FrameLayout
        val l = box.getChildAt(0) as? ClockLayout ?: ClockLayout(context).also {
            box.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val p = PreferenceManager.getDefaultSharedPreferences(context)
        l.applyPrefs(p)
        l.folded = p.getString("fold_mode", "auto") != "never"
        holder.findViewById(R.id.preview_hinge)?.visibility = if (l.folded) View.VISIBLE else View.GONE
        val bm = context.getSystemService(BatteryManager::class.java)
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        l.tick(Alarm.next(context), bm?.isCharging ?: false, if (level in 0..100) level else -1)
    }

    fun refresh() = notifyChanged()
}
