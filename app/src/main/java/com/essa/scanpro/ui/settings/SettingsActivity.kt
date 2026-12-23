package com.essa.scanpro.ui.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.essa.scanpro.BuildConfig
import com.essa.scanpro.R
import com.essa.scanpro.databinding.ActivitySettingsBinding
import com.essa.scanpro.update.UpdateUi

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var updateUi: UpdateUi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)

        when (prefs.getString("language", "ar")) {
            "en" -> binding.radioEnglish.isChecked = true
            "system" -> binding.radioSystem.isChecked = true
            else -> binding.radioArabic.isChecked = true
        }
        when (prefs.getInt("quality", 85)) {
            70 -> binding.radioLow.isChecked = true
            95 -> binding.radioHigh.isChecked = true
            else -> binding.radioMedium.isChecked = true
        }

        binding.radioLanguage.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.radioEnglish -> {
                    prefs.edit().putString("language", "en").apply()
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
                }
                R.id.radioSystem -> {
                    prefs.edit().putString("language", "system").apply()
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
                }
                R.id.radioArabic -> {
                    prefs.edit().putString("language", "ar").apply()
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar"))
                }
            }
        }

        binding.radioQuality.setOnCheckedChangeListener { _, checkedId ->
            val quality = when (checkedId) {
                R.id.radioLow -> 70
                R.id.radioHigh -> 95
                else -> 85
            }
            prefs.edit().putInt("quality", quality).apply()
        }

        binding.txtVersion.text = "${getString(R.string.version)} ${BuildConfig.VERSION_NAME}"

        updateUi = UpdateUi(this)
        binding.btnCheckUpdate.setOnClickListener { updateUi.checkAndOffer(manual = true) }
    }

    override fun onDestroy() {
        updateUi.dismiss()
        super.onDestroy()
    }
}
