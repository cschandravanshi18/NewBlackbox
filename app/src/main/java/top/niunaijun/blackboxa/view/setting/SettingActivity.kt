package top.niunaijun.blackboxa.view.setting

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import top.niunaijun.blackbox.fake.hook.VirtualKeyStoreHook
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivitySettingBinding
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.view.base.LoadingActivity

class SettingActivity : LoadingActivity() {

    private val viewBinding: ActivitySettingBinding by inflate()

    companion object {
        private const val MENU_ID_RSA_AES_KEY = 99001

        fun start(context: Context) {
            val intent = Intent(context, SettingActivity::class.java)
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)
        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.setting)

        supportFragmentManager
            .beginTransaction()
            .replace(R.id.fragment, SettingFragment())
            .commit()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menu?.let {
            it.add(Menu.NONE, MENU_ID_RSA_AES_KEY, Menu.NONE, "RSA/AES key")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_ID_RSA_AES_KEY) {
            showRsaAesKeyDialog()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun showRsaAesKeyDialog() {
        val summaryText = try {
            VirtualKeyStoreHook.getKeySummaryForUi(this, "Menu: RSA/AES key")
        } catch (e: Throwable) {
            "RSA/AES Key जानकारी लोड करने में त्रुटि: ${e.message ?: "Unknown error"}"
        }

        val scrollView = ScrollView(this).apply {
            setPadding(40, 28, 40, 20)
        }
        val textView = TextView(this).apply {
            text = summaryText
            setTextIsSelectable(true)
            textSize = 13f
            setTextColor(0xFF111111.toInt())
        }
        scrollView.addView(textView)

        AlertDialog.Builder(this)
            .setTitle("RSA/AES key")
            .setView(scrollView)
            .setPositiveButton("Copy") { _, _ ->
                copyToClipboard("RSA_AES_KEY", summaryText)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(this, "RSA/AES key कॉपी हो गई", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "कॉपी नहीं हो सका: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
