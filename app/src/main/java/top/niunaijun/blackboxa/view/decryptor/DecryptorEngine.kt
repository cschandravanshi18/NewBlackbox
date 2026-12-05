package top.niunaijun.blackboxa.view.decryptor

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import java.security.Key
import java.security.KeyStore
import java.security.PrivateKey
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory

data class DecryptedItem(
    val keyName: String,
    val decryptedValue: String,
    val success: Boolean,
    val errorMessage: String? = null
)

data class DecryptResult(
    val aliases: List<String>,
    val targetAlias: String?,
    val aesKeyHex: String?,
    val aesKeyBase64: String?,
    val unwrappedKey: Key?,
    val items: List<DecryptedItem>,
    val rawLog: String
)

object DecryptorEngine {

    fun runDecryption(context: Context, xmlContent: String?, xmlFileUri: Uri?): DecryptResult {
        val out = StringBuilder()
        val aliasesList = mutableListOf<String>()
        var targetAlias: String? = null
        var aesKeyHex: String? = null
        var aesKeyBase64: String? = null
        var unwrappedKey: Key? = null
        val decryptedItems = mutableListOf<DecryptedItem>()

        try {
            // 1. Check AndroidKeyStore
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            out.append("=== Keystore Aliases ===\n")
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val a = aliases.nextElement()
                aliasesList.add(a)
                out.append("Alias: ").append(a).append("\n")
                if (a.contains("VGhpcyBpcyB0aGUga2V5") || a.contains("FlutterSecureStorage")) {
                    targetAlias = a
                }
            }

            if (targetAlias == null && aliasesList.isNotEmpty()) {
                targetAlias = aliasesList.firstOrNull()
            }

            out.append("\nTarget Alias selected: ").append(targetAlias ?: "None found").append("\n")

            // 2. Resolve XML content
            val xmlDoc: Document? = try {
                if (!xmlContent.isNullOrBlank()) {
                    val dbFactory = DocumentBuilderFactory.newInstance()
                    val dBuilder = dbFactory.newDocumentBuilder()
                    dBuilder.parse(xmlContent.byteInputStream(Charsets.UTF_8))
                } else if (xmlFileUri != null) {
                    val inputStream = context.contentResolver.openInputStream(xmlFileUri)
                    if (inputStream != null) {
                        val dbFactory = DocumentBuilderFactory.newInstance()
                        val dBuilder = dbFactory.newDocumentBuilder()
                        dBuilder.parse(inputStream)
                    } else {
                        null
                    }
                } else {
                    val defaultFile = File("/data/data/in.gov.cg.vsk.teacher_attendance/shared_prefs/FlutterSecureStorage.xml")
                    if (defaultFile.exists()) {
                        out.append("\nReading from default path: ").append(defaultFile.absolutePath).append("\n")
                        val dbFactory = DocumentBuilderFactory.newInstance()
                        val dBuilder = dbFactory.newDocumentBuilder()
                        dBuilder.parse(defaultFile)
                    } else {
                        null
                    }
                }
            } catch (e: Exception) {
                out.append("\n[!] XML Parse Error: ").append(e.message).append("\n")
                null
            }

            if (xmlDoc == null) {
                out.append("\n[!] No valid XML source provided or file not found.\n")
                return DecryptResult(aliasesList, targetAlias, null, null, null, emptyList(), out.toString())
            }

            val list = xmlDoc.getElementsByTagName("string")
            out.append("Found ").append(list.length).append(" string nodes in XML.\n")

            var encAesB64: String? = null
            for (i in 0 until list.length) {
                val el = list.item(i) as? Element ?: continue
                val name = el.getAttribute("name")
                if (name.contains("VGhpcyBpcyB0aGUga2V5")) {
                    encAesB64 = el.getTextContent()
                }
            }

            if (encAesB64 == null && list.length > 0) {
                val el = list.item(0) as? Element
                encAesB64 = el?.getTextContent()
            }

            if (targetAlias != null && encAesB64 != null) {
                try {
                    val privKey = ks.getKey(targetAlias, null) as? PrivateKey
                    if (privKey != null) {
                        val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
                        rsa.init(Cipher.UNWRAP_MODE, privKey)
                        val wrappedBytes = Base64.decode(encAesB64, Base64.DEFAULT)
                        unwrappedKey = rsa.unwrap(wrappedBytes, "AES", Cipher.SECRET_KEY)
                        val rawAes = unwrappedKey?.encoded
                        
                        if (rawAes != null) {
                            val sbHex = StringBuilder()
                            for (b in rawAes) sbHex.append(String.format("%02x", b))
                            aesKeyHex = sbHex.toString()
                            aesKeyBase64 = Base64.encodeToString(rawAes, Base64.NO_WRAP)

                            out.append("\n=== Extracted AES Key ===\n")
                            out.append("HEX:    ").append(aesKeyHex).append("\n")
                            out.append("Base64: ").append(aesKeyBase64).append("\n")
                        } else {
                            out.append("\n[!] Keystore exported null raw AES bytes.\n")
                        }

                        out.append("\n=== XML Storage Data ===\n")
                        for (i in 0 until list.length) {
                            val el = list.item(i) as? Element ?: continue
                            val name = el.getAttribute("name")
                            if (name.contains("VGhpcyBpcyB0aGUga2V5")) continue
                            
                            val plain = decryptDataWithKey(unwrappedKey, el.textContent)
                            if (plain != null) {
                                decryptedItems.add(DecryptedItem(name, plain, true))
                                out.append("\nKey: ").append(name).append("\nVal: ").append(plain).append("\n")
                            } else {
                                decryptedItems.add(DecryptedItem(name, el.textContent, false, "Decrypt failed"))
                                out.append("\nKey: ").append(name).append(" (Decrypt failed)\n")
                            }
                        }
                    } else {
                        out.append("\n[!] Private key for alias '").append(targetAlias).append("' is null.\n")
                    }
                } catch (e: Exception) {
                    out.append("\n[!] RSA Unwrap Error: ").append(e.toString()).append("\n")
                }
            } else {
                out.append("\n[!] Target alias or encrypted AES key payload not found.\n")
            }

        } catch (e: Exception) {
            out.append("\nError: ").append(e.toString()).append("\n")
        }

        return DecryptResult(aliasesList, targetAlias, aesKeyHex, aesKeyBase64, unwrappedKey, decryptedItems, out.toString())
    }

    fun decryptDataWithKey(aesKey: Key?, base64CipherText: String): String? {
        if (aesKey == null) return null
        return try {
            val rawVal = Base64.decode(base64CipherText, Base64.DEFAULT)
            if (rawVal.size <= 16) return "[Invalid Data: <= 16 bytes]"
            val iv = Arrays.copyOfRange(rawVal, 0, 16)
            val cipherBytes = Arrays.copyOfRange(rawVal, 16, rawVal.size)
            val aes = Cipher.getInstance("AES/CBC/PKCS7Padding")
            aes.init(Cipher.DECRYPT_MODE, aesKey, IvParameterSpec(iv))
            String(aes.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    fun parseKeyInput(keyInput: String): Key? {
        return try {
            val keyBytes = if (keyInput.matches(Regex("^[0-9a-fA-F]{32}$")) || keyInput.matches(Regex("^[0-9a-fA-F]{64}$"))) {
                hexStringToByteArray(keyInput)
            } else {
                Base64.decode(keyInput, Base64.DEFAULT)
            }
            SecretKeySpec(keyBytes, "AES")
        } catch (e: Exception) {
            null
        }
    }

    private fun hexStringToByteArray(s: String): ByteArray {
        val len = s.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(s[i], 16) shl 4) + Character.digit(s[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }

    fun encryptManualAes(keyInput: String, plainText: String): String {
        return try {
            val keyBytes: ByteArray = if (keyInput.matches(Regex("^[0-9a-fA-F]{32}$")) || keyInput.matches(Regex("^[0-9a-fA-F]{64}$"))) {
                val len = keyInput.length
                val bytes = ByteArray(len / 2)
                for (i in 0 until len step 2) {
                    bytes[i / 2] = ((Character.digit(keyInput[i], 16) shl 4)
                            + Character.digit(keyInput[i + 1], 16)).toByte()
                }
                bytes
            } else {
                Base64.decode(keyInput, Base64.DEFAULT)
            }
            val keySpec = SecretKeySpec(keyBytes, "AES")

            val iv = ByteArray(16)
            java.security.SecureRandom().nextBytes(iv)

            val aes = Cipher.getInstance("AES/CBC/PKCS7Padding")
            aes.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv))
            val cipherBytes = aes.doFinal(plainText.toByteArray(Charsets.UTF_8))

            val combined = ByteArray(iv.size + cipherBytes.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)

            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Exception) {
            "Encrypt Error: " + e.message
        }
    }
}

