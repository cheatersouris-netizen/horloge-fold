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
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsFragment())
                .commit()
        }
    }
}

class SettingsFragment : PreferenceFragmentCompat() {
    private var target = "side.png"

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) saveImage(uri, target)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.prefs, rootKey)
        click("launch") {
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
        refreshPreview("pick_side", "side.png")
        refreshPreview("pick_bottom", "bottom.png")
    }

    /** Miniature de l'image choisie, affichée à gauche de « Choisir l'image ». */
    private fun refreshPreview(key: String, file: String) {
        val pref = findPreference<Preference>(key) ?: return
        val f = File(requireContext().filesDir, file)
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        if (bmp == null) {
            pref.icon = null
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
