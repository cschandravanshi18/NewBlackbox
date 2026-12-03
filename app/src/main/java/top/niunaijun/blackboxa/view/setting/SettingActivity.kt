package top.niunaijun.blackboxa.view.setting

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import top.niunaijun.blackbox.fake.hook.VirtualKeyStoreHook
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivitySettingBinding
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.view.base.BaseActivity

class SettingActivity : BaseActivity() {

    private val viewBinding: ActivitySettingBinding by inflate()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)
        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.setting, true)
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment, SettingFragment())
            .commit()

        addKeyInspectorButton()
    }

    private fun addKeyInspectorButton() {
        val rootView = viewBinding.root as? ViewGroup ?: return
        val btn = Button(this).apply {
            text = "RSA / AES Key & AES Decryptor"
            setOnClickListener { showKeyAndDecryptDialog() }
        }
        rootView.addView(btn)
    }

    private fun showKeyAndDecryptDialog() {
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 24)
        }

        val infoView = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            text = VirtualKeyStoreHook.getKeySummaryForUi(this@SettingActivity)
        }

        val cipherInput = EditText(this).apply {
            hint = "यहाँ AES Base64 (IV + Ciphertext) पेस्ट करें"
        }

        val resultView = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
            setPadding(0, 16, 0, 0)
        }

        val decryptBtn = Button(this).apply {
            text = "Decrypt AES Value"
            setOnClickListener {
                val out = VirtualKeyStoreHook.decryptAesBase64(
                    this@SettingActivity,
                    cipherInput.text.toString()
                )
                resultView.text = "Decrypted:\n$out"
            }
        }

        container.addView(infoView)
        container.addView(cipherInput)
        container.addView(decryptBtn)
        container.addView(resultView)
        scroll.addView(container)

        AlertDialog.Builder(this)
            .setTitle("VSK RSA / AES Key & Decrypt")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .show()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, SettingActivity::class.java)
            intent.action = Intent.ACTION_RUN
            context.startActivity(intent)
        }
    }
}
