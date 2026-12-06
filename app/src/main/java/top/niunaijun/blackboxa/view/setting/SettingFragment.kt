package top.niunaijun.blackboxa.view.setting

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.widget.EditText
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import top.niunaijun.blackbox.utils.CustomUuidHook
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.view.decryptor.DecryptorActivity
import top.niunaijun.blackboxa.view.gms.GmsManagerActivity

class SettingFragment : PreferenceFragmentCompat() {

    private var hostUidPref: Preference? = null
    private var hostSsaidPref: Preference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.setting, rootKey)

        val ctx = requireContext()
        CustomUuidHook.install(ctx)

        hostUidPref = findPreference("host_uid_info")
        hostSsaidPref = findPreference("host_ssaid_value")
        val resetSsaidPref = findPreference<Preference>("reset_host_ssaid")

        refreshIdentitySummaries()

        hostUidPref?.setOnPreferenceClickListener {
            val uidStr = CustomUuidHook.getHostUid().toString()
            copyToClipboard("Host UID", uidStr)
            Toast.makeText(ctx, "Copied Host UID: $uidStr", Toast.LENGTH_SHORT).show()
            true
        }

        hostSsaidPref?.setOnPreferenceClickListener {
            showEditSsaidDialog()
            true
        }

        resetSsaidPref?.setOnPreferenceClickListener {
            val restored = CustomUuidHook.resetToHostSsaid(ctx)
            refreshIdentitySummaries()
            if (restored != null) {
                Toast.makeText(ctx, "SSAID reset to Host Default: $restored", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(ctx, "Host SSAID not available", Toast.LENGTH_SHORT).show()
            }
            true
        }

        findPreference<Preference>("open_secure_decryptor")?.setOnPreferenceClickListener {
            startActivity(Intent(ctx, DecryptorActivity::class.java))
            true
        }

        findPreference<Preference>("gms_manager")?.setOnPreferenceClickListener {
            try {
                startActivity(Intent(ctx, GmsManagerActivity::class.java))
            } catch (e: Throwable) {
                Toast.makeText(ctx, "GMS Manager error: ${e.message}", Toast.LENGTH_LONG).show()
            }
            true
        }

        val rootHideSwitch = findPreference<SwitchPreferenceCompat>("root_hide")
        rootHideSwitch?.isChecked = AppManager.mBlackBoxLoader.hideRoot()
        rootHideSwitch?.setOnPreferenceChangeListener { _, newValue ->
            AppManager.mBlackBoxLoader.invalidHideRoot(newValue as Boolean)
            true
        }

        val daemonSwitch = findPreference<SwitchPreferenceCompat>("daemon_enable")
        daemonSwitch?.isChecked = AppManager.mBlackBoxLoader.daemonEnable()
        daemonSwitch?.setOnPreferenceChangeListener { _, newValue ->
            AppManager.mBlackBoxLoader.invalidDaemonEnable(newValue as Boolean)
            true
        }

        val vpnSwitch = findPreference<SwitchPreferenceCompat>("use_vpn_network")
        vpnSwitch?.setOnPreferenceChangeListener { _, _ ->
            true
        }

        val disableFlagSecureSwitch = findPreference<SwitchPreferenceCompat>("disable_flag_secure")
        disableFlagSecureSwitch?.setOnPreferenceChangeListener { _, _ ->
            true
        }
    }

    private fun refreshIdentitySummaries() {
        val ctx = context ?: return
        val hostUid = CustomUuidHook.getHostUid()
        val activeSsaid = CustomUuidHook.getActiveSsaid(ctx) ?: "Unavailable"
        val origSsaid = CustomUuidHook.getHostOriginalSsaid(ctx) ?: "Unknown"

        hostUidPref?.summary = "UID: $hostUid (Tap to copy)"
        hostSsaidPref?.summary = "Active: $activeSsaid\nHost Default: $origSsaid (Tap to update)"
    }

    private fun showEditSsaidDialog() {
        val ctx = requireContext()
        val currentSsaid = CustomUuidHook.getActiveSsaid(ctx) ?: ""

        val input = EditText(ctx).apply {
            setText(currentSsaid)
            hint = "Enter 16-char Hex SSAID"
            filters = arrayOf(InputFilter.LengthFilter(16))
            setSingleLine(true)
        }

        AlertDialog.Builder(ctx)
            .setTitle("Update SSAID for Cloned Apps")
            .setMessage("Enter a valid 16-character hexadecimal SSAID. All cloned apps will receive this updated SSAID.")
            .setView(input)
            .setPositiveButton("Update") { _, _ ->
                val candidate = input.text.toString().trim().lowercase()
                if (!CustomUuidHook.isValidSsaid(candidate)) {
                    Toast.makeText(ctx, "Invalid SSAID! Must be 16 hex characters (0-9, a-f).", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val saved = CustomUuidHook.setActiveSsaid(ctx, candidate)
                refreshIdentitySummaries()
                if (saved) {
                    Toast.makeText(
                        ctx,
                        "SSAID updated to $candidate. Restart running cloned apps if already open.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(ctx, "Failed to save SSAID", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Copy") { _, _ ->
                if (currentSsaid.isNotEmpty()) {
                    copyToClipboard("Active SSAID", currentSsaid)
                    Toast.makeText(ctx, "Copied: $currentSsaid", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
