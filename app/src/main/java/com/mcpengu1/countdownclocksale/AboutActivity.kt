package com.mcpengu1.countdownclocksale

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import dev.oneuiproject.oneui.layout.AppInfoLayout
import com.mcpengu1.countdownclocksale.anim.prepareActivityTransformationTo
import com.mcpengu1.countdownclocksale.anim.setCustomBackAnimation
import com.mcpengu1.countdownclocksale.databinding.ActivityAboutBinding
import dev.oneuiproject.oneui.design.R as designR

/**
 * About screen (Sudoku / Common-Utils CommonUtilsAboutActivity): OneUI
 * AppInfoLayout with name, version and description. No Play Store build, so
 * no update check — the update row stays hidden.
 */
class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        prepareActivityTransformationTo()
        super.onCreate(savedInstanceState)
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setCustomBackAnimation(binding.root)

        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        binding.appInfoLayout.findViewById<TextView>(designR.id.app_info_version).text =
            getString(designR.string.oui_des_version_info, version)
        // No store build → no update check; NotUpdatable hides the
        // "latest version installed" line the layout shows by default.
        binding.appInfoLayout.updateStatus = AppInfoLayout.Status.NotUpdatable
        binding.appInfoLayout.addOptionalText(getString(R.string.app_description))
        binding.aboutButtonLicenses.setOnClickListener { showLicenses() }
    }

    private fun showLicenses() {
        AlertDialog.Builder(this)
            .setTitle(R.string.open_source_licenses)
            .setMessage(R.string.open_source_licenses_text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
