package top.niunaijun.blackboxa.view.setting

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import top.niunaijun.blackbox.fake.hook.FlutterSecureStorageHook
import top.niunaijun.blackbox.fake.hook.VirtualKeyStoreHook
import top.niunaijun.blackboxa.R

class SettingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        VirtualKeyStoreHook.install(this)

        val layoutId = resources.getIdentifier("activity_setting", "layout", packageName)
        if (layoutId != 0) {
            setContentView(layoutId)
        }

        val summaryTextView = findViewById<TextView?>(
            resources.getIdentifier("tv_key_summary", "id", packageName)
        )
        val inputEditText = findViewById<EditText?>(
            resources.getIdentifier("et_encrypted_value", "id", packageName)
        )
        val resultTextView = findViewById<TextView?>(
            resources.getIdentifier("tv_decrypted_result", "id", packageName)
        )
        val decryptButton = findViewById<Button?>(
            resources.getIdentifier("btn_decrypt_aes", "id", packageName)
        )

        val keySummary = VirtualKeyStoreHook.getKeySummaryForUi(this)
        summaryTextView?.text = keySummary

        decryptButton?.setOnClickListener {
            val cipherInput = inputEditText?.text?.toString()?.trim().orEmpty()
            if (cipherInput.isEmpty()) {
                Toast.makeText(this, "कृपया Base64 वैल्यू डालें", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val plain = FlutterSecureStorageHook.decryptAesBase64(cipherInput)
            if (plain != null) {
                resultTextView?.text = plain
                Toast.makeText(this, "डिक्रिप्ट सफल", Toast.LENGTH_SHORT).show()
            } else {
                val msg = "डिक्रिप्ट विफल (16-बाइट IV + AES-128-CBC आवश्यक)"
                resultTextView?.text = msg
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
