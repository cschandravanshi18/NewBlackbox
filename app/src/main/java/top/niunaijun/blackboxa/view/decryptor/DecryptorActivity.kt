package top.niunaijun.blackboxa.view.decryptor

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.niunaijun.blackboxa.view.decryptor.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DecryptorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    DecryptorScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecryptorScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()

    var xmlContent by remember { mutableStateOf("") }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("No file selected") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Decrypted Items, 1: Manual Decrypt, 2: Keystore & AES, 3: Raw Logs

    // Manual decrypt inputs
    var manualAesKeyInput by remember { mutableStateOf("") }
    var manualCipherDataInput by remember { mutableStateOf("") }
    var manualDecryptResult by remember { mutableStateOf("Enter AES Key and Cipher Data above to decrypt.") }

    // Manual encrypt inputs
    var manualEncryptKeyInput by remember { mutableStateOf("") }
    var manualPlainTextInput by remember { mutableStateOf("") }
    var manualEncryptResult by remember { mutableStateOf("Enter AES Key and PlainText above to encrypt.") }

    var resultState by remember {
        mutableStateOf(
            DecryptResult(
                aliases = emptyList(),
                targetAlias = null,
                aesKeyHex = null,
                aesKeyBase64 = null,
                unwrappedKey = null,
                items = emptyList(),
                rawLog = "Click 'Run Decryption' to inspect AndroidKeyStore and parse storage XML."
            )
        )
    }
    var isRunning by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            selectedFileName = uri.lastPathSegment ?: "FlutterSecureStorage.xml"
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    xmlContent = stream.bufferedReader().readText()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Error reading file: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val sampleXml = """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="VGhpcyBpcyB0aGUga2V5X3dpdGhfcmVzdWx0">MDEyMzQ1Njc4OWFiY2RlZmdoaWprbG1ub3BxcnN0dXY=</string>
    <string name="user_auth_token">MDEyMzQ1Njc4OWFiY2RlZmdoaWprbG1ub3BxcnN0dXYzNjc4OTBhYmM=</string>
    <string name="username">teacher_cg_vsk_demo</string>
    <string name="school_code">CG2026VSK</string>
</map>"""

    fun executeDecrypt() {
        isRunning = true
        coroutineScope.launch {
            val res = withContext(Dispatchers.IO) {
                DecryptorEngine.runDecryption(context, xmlContent.ifBlank { null }, selectedUri)
            }
            resultState = res
            if (!res.aesKeyHex.isNullOrBlank()) {
                manualAesKeyInput = res.aesKeyHex!!
            }
            isRunning = false
            Toast.makeText(context, "Decryption inspection completed!", Toast.LENGTH_SHORT).show()
        }
    }

    val filteredItems = resultState.items.filter {
        it.keyName.contains(searchQuery, ignoreCase = true) ||
                it.decryptedValue.contains(searchQuery, ignoreCase = true)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top App Bar
        TopAppBar(
            title = {
                Column {
                    Text("Secure Decryptor", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text("Keystore & FlutterSecureStorage Tool", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        xmlContent = sampleXml
                        selectedUri = null
                        selectedFileName = "Sample_FlutterSecureStorage.xml"
                        Toast.makeText(context, "Loaded sample XML", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("load_sample_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Load Sample XML")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        )

        // File Selection & Action Bar
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { filePickerLauncher.launch(arrayOf("*/*", "text/xml", "application/xml")) },
                        modifier = Modifier.weight(1f).testTag("select_file_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Select XML", maxLines = 1)
                    }

                    Button(
                        onClick = { executeDecrypt() },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f).testTag("run_decrypt_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Auto Decrypt", maxLines = 1)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "File: $selectedFileName",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = xmlContent,
                    onValueChange = { xmlContent = it },
                    label = { Text("Paste or Edit XML Content") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(90.dp)
                        .testTag("xml_input_field"),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                )
            }
        }

        // Tabs
        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Decrypted Items (${resultState.items.size})") },
                icon = { Icon(Icons.Default.Key, contentDescription = null) },
                modifier = Modifier.testTag("tab_decrypted")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Manual AES Decrypt") },
                icon = { Icon(Icons.Default.Build, contentDescription = null) },
                modifier = Modifier.testTag("tab_manual")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Keystore & AES") },
                icon = { Icon(Icons.Default.Security, contentDescription = null) },
                modifier = Modifier.testTag("tab_keystore")
            )
            Tab(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                text = { Text("Raw Logs") },
                icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                modifier = Modifier.testTag("tab_logs")
            )
            Tab(
                selected = selectedTab == 4,
                onClick = { selectedTab = 4 },
                text = { Text("Manual AES Encrypt") },
                icon = { Icon(Icons.Default.Lock, contentDescription = null) },
                modifier = Modifier.testTag("tab_encrypt")
            )
        }

        // Tab Content
        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
            when (selectedTab) {
                0 -> {
                    // Decrypted Items List with Search
                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search decrypted keys or values...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            modifier = Modifier.fillMaxWidth().testTag("search_input"),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        if (filteredItems.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "No decrypted items found. Run Auto Decrypt or load XML.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(filteredItems) { item ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (item.success)
                                                MaterialTheme.colorScheme.surfaceContainer
                                            else
                                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                                        )
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = item.keyName,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                IconButton(
                                                    onClick = {
                                                        clipboardManager.setText(AnnotatedString(item.decryptedValue))
                                                        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                                    }
                                                ) {
                                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy Value", modifier = Modifier.size(18.dp))
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(4.dp))

                                            Text(
                                                text = if (item.success) item.decryptedValue else "Error: ${item.errorMessage}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 13.sp,
                                                color = if (item.success) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    // Manual AES Decrypt Tool
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "मैनुअल AES Key से कोई भी डेटा डिक्रिप्ट करें",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.primary
                        )

                        OutlinedTextField(
                            value = manualAesKeyInput,
                            onValueChange = { manualAesKeyInput = it },
                            label = { Text("AES Key (Hex or Base64)") },
                            placeholder = { Text("Enter 32-char Hex or Base64 Key...") },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        )

                        OutlinedTextField(
                            value = manualCipherDataInput,
                            onValueChange = { manualCipherDataInput = it },
                            label = { Text("Base64 Encrypted Cipher Data") },
                            placeholder = { Text("Paste Base64 cipher text here...") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        )

                        Button(
                            onClick = {
                                if (manualAesKeyInput.isBlank() || manualCipherDataInput.isBlank()) {
                                    manualDecryptResult = "कृपया AES Key और Encrypted डेटा दोनों भरें।"
                                    return@Button
                                }
                                try {
                                    val aesKey = DecryptorEngine.parseKeyInput(manualAesKeyInput.trim())
                                    if (aesKey == null) {
                                        manualDecryptResult = "Invalid AES Key format."
                                        return@Button
                                    }
                                    val decrypted = DecryptorEngine.decryptDataWithKey(aesKey, manualCipherDataInput.trim())
                                    manualDecryptResult = if (decrypted != null) {
                                        "Decrypted Result:\n$decrypted"
                                    } else {
                                        "Decrypt Failed: Check IV / key / cipher data."
                                    }
                                } catch (e: Exception) {
                                    manualDecryptResult = "Error: ${e.message}"
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Decrypt With Manual AES Key")
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Result", fontWeight = FontWeight.Bold)
                                    IconButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(manualDecryptResult))
                                            Toast.makeText(context, "Copied result", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(18.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = manualDecryptResult,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
                2 -> {
                    // Keystore & AES Key Info
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("AndroidKeyStore Status", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Target Alias: ${resultState.targetAlias ?: "None detected"}", fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Total Aliases: ${resultState.aliases.size}", fontSize = 14.sp)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Aliases:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                resultState.aliases.forEach { alias ->
                                    Text("• $alias", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Extracted AES Key (HEX)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    if (!resultState.aesKeyHex.isNullOrBlank()) {
                                        IconButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(resultState.aesKeyHex!!))
                                                Toast.makeText(context, "Copied HEX Key", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy HEX", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = resultState.aesKeyHex ?: "Not extracted yet.",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Extracted AES Key (Base64)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    if (!resultState.aesKeyBase64.isNullOrBlank()) {
                                        IconButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(resultState.aesKeyBase64!!))
                                                Toast.makeText(context, "Copied Base64 Key", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Base64", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = resultState.aesKeyBase64 ?: "Not extracted yet.",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                3 -> {
                    // Raw Logs
                    Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Card(
                            modifier = Modifier.fillMaxSize(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Execution Logs", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    IconButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(resultState.rawLog))
                                            Toast.makeText(context, "Copied logs", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Logs", modifier = Modifier.size(18.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = resultState.rawLog,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
                4 -> {
                    // Manual AES Encrypt Tool
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "मैनुअल AES Key से प्लेनटेक्स्ट एन्क्रिप्ट करें",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.primary
                        )

                        OutlinedTextField(
                            value = manualEncryptKeyInput,
                            onValueChange = { manualEncryptKeyInput = it },
                            label = { Text("AES Key (Hex or Base64)") },
                            placeholder = { Text("Enter 32-char Hex or Base64 Key...") },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        )

                        OutlinedTextField(
                            value = manualPlainTextInput,
                            onValueChange = { manualPlainTextInput = it },
                            label = { Text("Plain Text to Encrypt") },
                            placeholder = { Text("Enter text to encrypt...") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp),
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        )

                        Button(
                            onClick = {
                                if (manualEncryptKeyInput.isBlank() || manualPlainTextInput.isBlank()) {
                                    manualEncryptResult = "कृपया AES Key और PlainText दोनों भरें।"
                                    return@Button
                                }
                                manualEncryptResult = DecryptorEngine.encryptManualAes(
                                    manualEncryptKeyInput.trim(),
                                    manualPlainTextInput
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Encrypt With Manual AES Key")
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Encrypted Result (Base64 IV+Cipher)", fontWeight = FontWeight.Bold)
                                    IconButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(manualEncryptResult))
                                            Toast.makeText(context, "Copied encrypted result", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(18.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = manualEncryptResult,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
