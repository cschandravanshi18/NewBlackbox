package top.niunaijun.blackboxa.view.list

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivityListBinding

class ListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private var userId: Int = 0
    private val allHostApps = mutableListOf<AppItem>()
    private val displayedApps = mutableListOf<AppItem>()
    private lateinit var adapter: HostAppsAdapter

    private data class AppItem(
        val label: String,
        val packageName: String,
        val sourceDir: String,
        val appInfo: ApplicationInfo
    )

    private val apkFilePicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                val resultIntent = Intent().apply {
                    putExtra("userID", userId)
                    putExtra("source", uri.toString())
                    data = uri
                }
                setResult(RESULT_OK, resultIntent)
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        userId = intent.getIntExtra("userID", 0)

        setSupportActionBar(binding.toolbarLayout.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.installed_app)

        adapter = HostAppsAdapter(displayedApps) { item ->
            selectHostApp(item)
        }
        binding.recyclerView.layoutManager = GridLayoutManager(this, 4)
        binding.recyclerView.adapter = adapter

        setupSearchView()
        loadHostInstalledAppsAsync()
    }

    private fun setupSearchView() {
        try {
            binding.searchView.setOnQueryTextListener(object : com.ferfalk.simplesearchview.SimpleSearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String): Boolean {
                    filterApps(query)
                    return true
                }

                override fun onQueryTextChange(newText: String): Boolean {
                    filterApps(newText)
                    return true
                }

                override fun onQueryTextCleared(): Boolean {
                    filterApps("")
                    return true
                }
            })
        } catch (_: Throwable) {
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        displayedApps.clear()
        if (q.isEmpty()) {
            displayedApps.addAll(allHostApps)
        } else {
            allHostApps.forEach { item ->
                if (item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q)) {
                    displayedApps.add(item)
                }
            }
        }
        adapter.notifyDataSetChanged()
        updateEmptyState()
    }

    private fun loadHostInstalledAppsAsync() {
        try {
            binding.stateView.showLoading()
        } catch (_: Throwable) {
        }

        Thread {
            try {
                val pm = packageManager
                val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.GET_META_DATA
                } else {
                    @Suppress("DEPRECATION")
                    PackageManager.GET_UNINSTALLED_PACKAGES or PackageManager.GET_META_DATA
                }

                val rawList = pm.getInstalledApplications(flags)
                val items = rawList.filter { info ->
                    info.packageName != packageName &&
                        !info.packageName.startsWith("com.android.providers.") &&
                        !info.packageName.startsWith("com.android.internal.") &&
                        !info.sourceDir.isNullOrEmpty()
                }.map { info ->
                    val label = try {
                        info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: info.packageName
                    } catch (_: Throwable) {
                        info.packageName
                    }
                    AppItem(
                        label = label,
                        packageName = info.packageName,
                        sourceDir = info.sourceDir,
                        appInfo = info
                    )
                }.sortedBy { it.label.lowercase() }

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    allHostApps.clear()
                    allHostApps.addAll(items)
                    displayedApps.clear()
                    displayedApps.addAll(items)
                    adapter.notifyDataSetChanged()
                    updateEmptyState()
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    Toast.makeText(this, "Failed to load installed apps: ${e.message}", Toast.LENGTH_LONG).show()
                    updateEmptyState()
                }
            }
        }.start()
    }

    private fun updateEmptyState() {
        try {
            if (displayedApps.isEmpty()) {
                binding.stateView.showEmpty()
            } else {
                binding.stateView.showContent()
            }
        } catch (_: Throwable) {
        }
    }

    private fun selectHostApp(item: AppItem) {
        val resultIntent = Intent().apply {
            putExtra("userID", userId)
            putExtra("source", item.sourceDir)
            putExtra("packageName", item.packageName)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        try {
            menuInflater.inflate(R.menu.menu_list, menu)
        } catch (_: Throwable) {
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                return true
            }
            R.id.list_choose -> {
                try {
                    apkFilePicker.launch("application/vnd.android.package-archive")
                } catch (_: Throwable) {
                    apkFilePicker.launch("*/*")
                }
                return true
            }
            R.id.list_search -> {
                try {
                    binding.searchView.showSearch()
                } catch (_: Throwable) {
                }
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private class HostAppsAdapter(
        private val items: List<AppItem>,
        private val onClick: (AppItem) -> Unit
    ) : RecyclerView.Adapter<HostAppsAdapter.HostAppVH>() {

        class HostAppVH(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.icon)
            val name: TextView = view.findViewById(R.id.name)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HostAppVH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return HostAppVH(v)
        }

        override fun onBindViewHolder(holder: HostAppVH, position: Int) {
            val item = items[position]
            val pm = holder.itemView.context.packageManager
            try {
                holder.icon.setImageDrawable(item.appInfo.loadIcon(pm))
            } catch (_: Throwable) {
            }
            holder.name.text = item.label
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
