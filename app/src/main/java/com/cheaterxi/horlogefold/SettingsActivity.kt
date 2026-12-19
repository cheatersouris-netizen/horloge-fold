package com.cheaterxi.horlogefold

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.preference.SwitchPreferenceCompat
import android.content.SharedPreferences
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.DynamicColors
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import java.io.File
import kotlin.math.max

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settings, SettingsFragment())
                .commit()
        }
    }
}

class SettingsFragment : PreferenceFragmentCompat(), SharedPreferences.OnSharedPreferenceChangeListener {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView.clipToPadding = false
        ViewCompat.setOnApplyWindowInsetsListener(listView) { v, insets ->
            v.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) = refreshPreviewCard()

    private fun refreshPreviewCard() {
        findPreference<PreviewPreference>("preview")?.refresh()
    }

    override fun onPause() {
        preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    private var target = "side.png"

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) saveImage(uri, target)
    }


    private fun listenerGranted() =
        NotificationManagerCompat.getEnabledListenerPackages(requireContext()).contains(requireContext().packageName)

    private fun openListenerSettings() {
        val cn = ComponentName(requireContext(), CallListener::class.java)
        try {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString())
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()
        findPreference<Preference>("call_access")?.summary =
            if (listenerGranted()) "Autorisé"
            else "Pas encore autorisé : touche pour l'activer"
        findPreference<Preference>("portrait_access")?.summary =
            if (Settings.System.canWrite(requireContext()))
                "Autorisé : le petit écran repasse en portrait quand tu refermes le téléphone"
            else "Pas encore autorisé : touche pour l'activer (sinon le petit écran peut rester en paysage)"
        findPreference<Preference>("rot_log_view")?.summary =
            preferenceManager.sharedPreferences?.getString("rot_log", "")?.ifBlank { null }
                ?: "Rien encore : ferme le téléphone avec l'horloge ouverte, puis reviens ici"
        preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
        refreshPreviewCard()
        val sw = findPreference<SwitchPreferenceCompat>("auto_fold") ?: return
        if (sw.isChecked) {
            FoldWatchService.start(requireContext())
            sw.summary = if (Settings.canDrawOverlays(requireContext()))
                "Actif. Si le téléphone est en veille ou verrouillé"
            else "Il manque l'autorisation « Afficher par-dessus les autres applis » : désactive puis réactive pour la donner"
        }
    }

    private fun enableAutoFold() {
        val ctx = requireContext()
        FoldWatchService.start(ctx)
        if (!Settings.canDrawOverlays(ctx)) {
            toast("Autorise « Horloge Fold » à s'afficher par-dessus les autres applis")
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
            )
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.prefs, rootKey)
        click("preview") {
            startActivity(Intent(requireContext(), ClockActivity::class.java))
            requireActivity().finish()
        }
        click("pick_side") { target = "side.png"; pick() }
        click("pick_bottom") { target = "bottom.png"; pick() }
        click("dream_settings") {
            try { startActivity(Intent(Settings.ACTION_DREAM_SETTINGS)) } catch (_: Exception) {
                toast("Ouvre Paramètres › Affichage › Économiseur d'écran")
            }
        }
        click("tile") { addTile() }
        click("call_access") { openListenerSettings() }
        click("rot_log_view") {
            preferenceManager.sharedPreferences?.edit()?.remove("rot_log")?.apply()
            logCleared()
        }
        click("portrait_access") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + requireContext().packageName))
            )
        }
        for (k in listOf("call_preview", "timer_preview", "alarm_screen", "notif_icons")) {
            findPreference<SwitchPreferenceCompat>(k)?.setOnPreferenceChangeListener { _, v ->
                if (v as Boolean) {
                    if (!listenerGranted()) openListenerSettings()
                    else NotificationListenerService.requestRebind(ComponentName(requireContext(), CallListener::class.java))
                }
                true
            }
        }
        findPreference<SwitchPreferenceCompat>("auto_fold")?.setOnPreferenceChangeListener { pref, v ->
            if (v as Boolean) {
                enableAutoFold()
            } else {
                FoldWatchService.stop(requireContext())
                pref.summary = "Si le téléphone est en veille ou verrouillé. Petit service en arrière-plan, très léger"
            }
            true
        }
        refreshPreview("pick_side", "side.png")
        refreshPreview("pick_bottom", "bottom.png")
    }

    /** Miniature de l'image choisie, affichée à gauche de « Choisir l'image ». */
    private fun refreshPreview(key: String, file: String) {
        val pref = findPreference<Preference>(key) ?: return
        val f = File(requireContext().filesDir, file)
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        if (bmp == null) {
            pref.setIcon(R.drawable.ic_image)
            pref.summary = "Aucune image choisie"
            return
        }
        val m = 160f / max(bmp.width, bmp.height)
        val thumb = Bitmap.createScaledBitmap(
            bmp, (bmp.width * m).toInt().coerceAtLeast(1), (bmp.height * m).toInt().coerceAtLeast(1), true
        )
        pref.icon = BitmapDrawable(resources, thumb)
        pref.summary = "Touche pour changer d'image"
    }

    private fun logCleared() {
        findPreference<Preference>("rot_log_view")?.summary = "Journal vidé"
    }

    private fun click(key: String, action: () -> Unit) {
        findPreference<Preference>(key)?.setOnPreferenceClickListener { action(); true }
    }

    private fun pick() = picker.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    )

    private fun saveImage(uri: Uri, name: String) {
        val ctx = requireContext()
        try {
            val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
                val m = max(info.size.width, info.size.height)
                if (m > 1200) {
                    val f = 1200f / m
                    dec.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
                }
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            File(ctx.filesDir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            toast("Image enregistrée")
            refreshPreview(if (name == "side.png") "pick_side" else "pick_bottom", name)
            refreshPreviewCard()
        } catch (e: Exception) {
            toast("Impossible de lire cette image")
        }
    }

    private fun addTile() {
        val ctx = requireContext()
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = ctx.getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(ctx, ClockTile::class.java),
                getString(R.string.tile_name),
                Icon.createWithResource(ctx, R.drawable.ic_tile),
                ctx.mainExecutor
            ) { }
        } else {
            toast("Ajoute la tuile « Horloge » en modifiant tes réglages rapides")
        }
    }

    private fun toast(m: String) = Toast.makeText(requireContext(), m, Toast.LENGTH_SHORT).show()
}
